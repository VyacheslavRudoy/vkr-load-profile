package ru.rudoy.loadprofile.ingest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JaegerApiReaderTest {

    private static final Path SAMPLE = Path.of("src/test/resources/otlp-sample.json");

    private JaegerStub jaeger;
    private JaegerApiReader reader;

    @BeforeEach
    void startJaeger() throws IOException {
        jaeger = new JaegerStub();
        // Базовый адрес с завершающим слэшем заодно проверяет его обрезку
        reader = new JaegerApiReader(jaeger.baseUrl());
    }

    @AfterEach
    void stopJaeger() {
        jaeger.close();
    }

    @Test
    void asksTheV3ApiForTheTimeWindow() {
        reader.fetch(window());

        assertThat(jaeger.lastRequestUri().getPath()).isEqualTo("/api/v3/traces");
        assertThat(jaeger.lastRequestUri().getQuery())
                .contains("query.startTimeMin=2026-09-28T10:00:00Z")
                .contains("query.startTimeMax=2026-09-28T11:00:00Z");
    }

    @Test
    void parsesSpansFromTheResponse() throws IOException {
        jaeger.respondWith(200, Files.readString(SAMPLE));

        List<Span> spans = reader.fetch(window());

        assertThat(spans).hasSize(4);
        assertThat(spans.get(0).serviceName()).isEqualTo("order-service");
        assertThat(spans.get(2).parentSpanId()).isEqualTo("c8510e9d3e47a107");
    }

    @Test
    void unwrapsTheResultEnvelope() throws IOException {
        jaeger.respondWith(200, "{\"result\":" + Files.readString(SAMPLE) + "}");

        List<Span> spans = reader.fetch(window());

        assertThat(spans).hasSize(4);
    }

    @Test
    void rejectsErrorResponse() {
        jaeger.respondWith(503, "service unavailable");

        assertThatThrownBy(() -> reader.fetch(window()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("503");
    }

    @Test
    void emptyWindowIsNoTracesNotAnError() {
        jaeger.respondWith(404, "{\"error\":{\"httpCode\":404,\"message\":\"No traces found\"}}");

        assertThat(reader.fetch(window())).isEmpty();
    }

    @Test
    void followsPagesUntilNoToken() throws IOException {
        String sample = Files.readString(SAMPLE);
        jaeger.respondSequentiallyWith(200,
                "{\"result\":{\"resourceSpans\":[], \"nextPageToken\": \"page-2\"}}",
                "{\"result\":{\"resourceSpans\":[], \"nextPageToken\": \"page-3\"}}",
                "{\"result\":{\"resourceSpans\":[], \"nextPageToken\": \"\"}}");

        reader.fetch(window());

        assertThat(jaeger.requestUris()).hasSize(3);
        assertThat(jaeger.requestUris().get(0).getQuery()).doesNotContain("pageToken");
        assertThat(jaeger.requestUris().get(1).getQuery()).contains("pageToken=page-2");
        assertThat(jaeger.requestUris().get(2).getQuery()).contains("pageToken=page-3");
    }

    @Test
    void splitsWindowWhenPageIsFull() {
        // целое окно усечено до 100 трасс; половины вместе дают 130 трасс,
        // 20 из них попали в обе половины из-за перекрытия границ
        jaeger.respondByRequest(uri -> {
            String query = uri.getQuery();
            if (query.contains("startTimeMax=2026-09-28T11:00:00Z")
                    && query.contains("startTimeMin=2026-09-28T10:00:00Z")) {
                return traces(0, 100);
            }
            return query.contains("startTimeMin=2026-09-28T10:00:00Z") ? traces(0, 80) : traces(60, 130);
        });

        assertThat(reader.fetch(window())).hasSize(130);
        assertThat(jaeger.requestUris()).extracting(URI::getQuery).containsExactly(
                "query.startTimeMin=2026-09-28T10:00:00Z&query.startTimeMax=2026-09-28T11:00:00Z",
                "query.startTimeMin=2026-09-28T10:00:00Z&query.startTimeMax=2026-09-28T10:30:00.001Z",
                "query.startTimeMin=2026-09-28T10:29:59.999Z&query.startTimeMax=2026-09-28T11:00:00Z");
    }

    @Test
    void shortPageIsNotSplit() {
        jaeger.respondWith(200, traces(0, 60));

        assertThat(reader.fetch(window())).hasSize(60);
        assertThat(jaeger.requestUris()).hasSize(1);
    }

    @Test
    void splitsUntilPagesStopBeingFull() {
        // заполнены целое окно и обе половины, четверти помещаются целиком
        jaeger.respondByRequest(uri -> {
            String query = uri.getQuery();
            boolean whole = query.contains("startTimeMax=2026-09-28T11:00:00Z")
                    && query.contains("startTimeMin=2026-09-28T10:00:00Z");
            boolean left = query.contains("startTimeMax=2026-09-28T10:30:00.001Z")
                    && query.contains("startTimeMin=2026-09-28T10:00:00Z");
            boolean right = query.contains("startTimeMin=2026-09-28T10:29:59.999Z")
                    && query.contains("startTimeMax=2026-09-28T11:00:00Z");
            return whole || left || right ? traces(0, 100) : traces(0, 40);
        });

        assertThat(reader.fetch(window())).hasSize(40);
        assertThat(jaeger.requestUris()).hasSize(7);
    }

    @Test
    void doesNotSplitMinimalWindow() {
        TimeWindow tiny = new TimeWindow(
                Instant.parse("2026-09-28T10:00:00Z"), Instant.parse("2026-09-28T10:00:00.050Z"));
        jaeger.respondWith(200, traces(0, 100));

        assertThat(reader.fetch(tiny)).hasSize(100);
        assertThat(jaeger.requestUris()).hasSize(1);
    }

    /** Трассы по одному спану; номер трассы зашит в идентификаторы. */
    private static String traces(int from, int to) {
        StringBuilder spans = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (i > from) {
                spans.append(',');
            }
            long start = 1_790_589_600_000_000_000L + i * 1_000_000L;
            spans.append("{\"traceId\":\"%032x\",\"spanId\":\"%016x\",".formatted(i, i));
            spans.append("\"name\":\"GET /api/products\",\"kind\":2,"
                    + "\"startTimeUnixNano\":\"%d\",\"endTimeUnixNano\":\"%d\",\"attributes\":[]}"
                    .formatted(start, start + 1_000_000L));
        }
        return "{\"result\":{\"resourceSpans\":[{\"resource\":{\"attributes\":["
                + "{\"key\":\"service.name\",\"value\":{\"stringValue\":\"catalog-service\"}}]},"
                + "\"scopeSpans\":[{\"spans\":[" + spans + "]}]}]}}";
    }

    private static TimeWindow window() {
        return new TimeWindow(
                Instant.parse("2026-09-28T10:00:00Z"), Instant.parse("2026-09-28T11:00:00Z"));
    }
}
