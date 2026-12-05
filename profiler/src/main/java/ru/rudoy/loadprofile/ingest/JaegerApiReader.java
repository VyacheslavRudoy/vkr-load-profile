package ru.rudoy.loadprofile.ingest;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Выгружает спаны из Jaeger за указанное временное окно.
 * <p>
 * Jaeger 2.x отдаёт трассы по HTTP в OTLP JSON; адрес запроса —
 * {@code /api/v3/traces}, начало и конец окна задаются параметрами
 * {@code query.startTimeMin} и {@code query.startTimeMax}. Ответ приходит
 * в конверте {@code result} — класс
 * снимает его и отдаёт содержимое готовому {@link OtlpJsonReader}.
 * <p>
 * Выдача ограничена по числу трасс. Проверенная версия (2.21.0) возвращает не
 * более {@value #FULL_PAGE_TRACES} трасс за запрос и не помечает следующую
 * страницу, поэтому полная страница читается как признак усечения: окно делится
 * пополам, и половины выгружаются отдельно, пока страницы не перестанут
 * заполняться. Границы половин перекрываются, повторно пришедшие спаны
 * отбрасываются. Если сервер страницы всё же помечает ({@code nextPageToken}),
 * страницы читаются до конца.
 */
public final class JaegerApiReader implements TraceSource {

    /** Столько трасс Jaeger 2.21.0 отдаёт за запрос; страница такого размера считается усечённой. */
    static final int FULL_PAGE_TRACES = 100;

    /** Окно короче этого не делится: усечение внутри него уже не устранить. */
    private static final Duration MIN_WINDOW = Duration.ofMillis(100);

    /** Перекрытие соседних половин: трасса, попавшая точно на границу, не теряется. */
    private static final Duration OVERLAP = Duration.ofMillis(1);

    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();
    private final URI baseUri;
    private final OtlpJsonReader otlpJson = new OtlpJsonReader();

    public JaegerApiReader(String baseUrl) {
        String trimmed = baseUrl.endsWith("/")
                ? baseUrl.substring(0, baseUrl.length() - 1)
                : baseUrl;
        this.baseUri = URI.create(trimmed);
    }

    @Override
    public List<Span> fetch(TimeWindow window) {
        List<Span> spans = new ArrayList<>();
        int traces = 0;
        String pageToken = null;
        while (true) {
            // Двоеточия в метках времени разрешены в строке запроса, кодировать их не нужно
            String url = baseUri + "/api/v3/traces"
                    + "?query.startTimeMin=" + window.from()
                    + "&query.startTimeMax=" + window.to();
            if (pageToken != null) {
                url += "&pageToken=" + URLEncoder.encode(pageToken, StandardCharsets.UTF_8);
            }
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();
            HttpResponse<String> response = send(request);
            // 404 «No traces found» — легитимный пустой результат, не ошибка
            if (response.statusCode() == 404) {
                return spans;
            }
            if (response.statusCode() != 200) {
                throw new IllegalStateException("Jaeger returned HTTP " + response.statusCode()
                        + ": " + excerpt(response.body()));
            }
            JsonNode payload = otlpPayload(response.body());
            List<Span> page = otlpJson.readSpans(payload.toString());
            spans.addAll(page);
            traces += (int) page.stream().map(Span::traceId).distinct().count();
            pageToken = payload.has("nextPageToken") && !payload.path("nextPageToken").asText().isEmpty()
                    ? payload.path("nextPageToken").asText()
                    : null;
            if (pageToken == null) {
                break;
            }
        }
        Duration length = Duration.between(window.from(), window.to());
        if (traces == FULL_PAGE_TRACES && length.compareTo(MIN_WINDOW) > 0) {
            Instant middle = window.from().plus(length.dividedBy(2));
            return merge(fetch(new TimeWindow(window.from(), middle.plus(OVERLAP))),
                    fetch(new TimeWindow(middle.minus(OVERLAP), window.to())));
        }
        return spans;
    }

    /** Оставляет по одному спану с данным идентификатором из двух половин. */
    private static List<Span> merge(List<Span> first, List<Span> second) {
        Map<String, Span> unique = new LinkedHashMap<>();
        for (Span span : first) {
            unique.putIfAbsent(span.traceId() + "/" + span.spanId(), span);
        }
        for (Span span : second) {
            unique.putIfAbsent(span.traceId() + "/" + span.spanId(), span);
        }
        return List.copyOf(unique.values());
    }

    /**
     * Снимает конверт {@code {"result": {...}}}, в который Jaeger заворачивает
     * ответ. Ответ без конверта — как от заглушек — принимается как есть.
     */
    private JsonNode otlpPayload(String body) {
        try {
            JsonNode root = json.readTree(body);
            return root.has("result") ? root.get("result") : root;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Jaeger answer is not valid JSON", e);
        }
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UncheckedIOException("cannot reach Jaeger at " + baseUri, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while fetching traces from Jaeger", e);
        }
    }

    private static String excerpt(String body) {
        return body.length() <= 200 ? body : body.substring(0, 200) + "...";
    }
}
