package ru.rudoy.loadprofile.generator;

import java.util.List;

/**
 * План теста: цель, параметры нагрузки, фидеры и последовательности операций с весами.
 * Веса определяют расписание сессий: какой поток какую последовательность выполняет.
 */
public record JmeterPlan(String host, int port, LoadShape load,
                         List<Feeder> feeders, List<Sequence> sequences) {

    /**
     * Переменная плана, по которой поток узнаёт свою последовательность.
     * Зарезервирована: фидер или экстракция с таким именем меняли бы выбор по ходу сессии.
     */
    public static final String SESSION_TYPE_VARIABLE = "sessionType";

    public JmeterPlan {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("host must not be blank");
        }
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port must be between 1 and 65535: " + port);
        }
        if (load == null) {
            throw new IllegalArgumentException("load must not be null");
        }
        feeders = List.copyOf(feeders);
        sequences = List.copyOf(sequences);
        if (sequences.isEmpty()) {
            throw new IllegalArgumentException("plan needs at least one sequence");
        }
        // поток выбирает последовательность по имени, поэтому имена уникальны
        // и не выглядят как номер по порядку или метка простоя
        var names = new java.util.HashSet<String>();
        for (Sequence sequence : sequences) {
            if (!names.add(sequence.name())) {
                throw new IllegalArgumentException("sequence names must be unique: " + sequence.name());
            }
            if (sequence.name().equals(SessionSchedule.IDLE) || sequence.name().matches("\\d+")) {
                throw new IllegalArgumentException(
                        "sequence name must not be a number or the idle mark: " + sequence.name());
            }
            for (HttpRequest step : sequence.steps()) {
                for (HttpRequest.Extraction extraction : step.extractions()) {
                    if (extraction.variable().equals(SESSION_TYPE_VARIABLE)) {
                        throw new IllegalArgumentException(
                                "variable is reserved by the plan: " + extraction.variable());
                    }
                }
            }
        }
        for (Feeder feeder : feeders) {
            if (feeder.name().equals(SESSION_TYPE_VARIABLE)) {
                throw new IllegalArgumentException("variable is reserved by the plan: " + feeder.name());
            }
        }
    }

    /** Последовательность для каждого потока, по строке на поток (файл {@code sessionType.csv}). */
    public List<String> sessionTypes() {
        return SessionSchedule.of(sequences, load.threads()).types();
    }

    /** Фидер: значения одного параметра, построчно в CSV-файле с именем переменной. */
    public record Feeder(String name, List<String> values) {

        public Feeder {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("feeder name must not be blank");
            }
            values = List.copyOf(values);
            if (values.isEmpty()) {
                throw new IllegalArgumentException("feeder needs at least one value: " + name);
            }
            for (String value : values) {
                if (value.isBlank() || value.contains(",") || value.contains("\n")) {
                    throw new IllegalArgumentException(
                            "feeder value must not be blank or contain comma/newline: " + value);
                }
            }
        }
    }

    /** Последовательность операций: вес — доля сессий такого типа. */
    public record Sequence(String name, double weight, List<HttpRequest> steps) {

        public Sequence {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("sequence name must not be blank");
            }
            if (weight <= 0 || weight > 1) {
                throw new IllegalArgumentException("weight must be in (0, 1]: " + weight);
            }
            steps = List.copyOf(steps);
            if (steps.isEmpty()) {
                throw new IllegalArgumentException("sequence needs at least one step");
            }
        }
    }

    /**
     * Запрос плана. Путь и значения параметров могут содержать ссылки
     * {@code ${имя}} на переменные экстракций и фидеров.
     */
    public record HttpRequest(String method, String path, List<Query> query,
                              List<Extraction> extractions) {

        public HttpRequest {
            if (method == null || method.isBlank()) {
                throw new IllegalArgumentException("method must not be blank");
            }
            if (path == null || !path.startsWith("/")) {
                throw new IllegalArgumentException("path must start with '/': " + path);
            }
            query = List.copyOf(query);
            extractions = List.copyOf(extractions);
        }

        /** Параметр строки запроса. */
        public record Query(String name, String value) {

            public Query {
                if (name == null || name.isBlank()) {
                    throw new IllegalArgumentException("query name must not be blank");
                }
                if (value == null || value.isBlank()) {
                    throw new IllegalArgumentException("query value must not be blank: " + name);
                }
            }
        }

        /** Извлечение значения из JSON-ответа этого запроса в переменную. */
        public record Extraction(String variable, String jsonPath) {

            public Extraction {
                if (variable == null || variable.isBlank()) {
                    throw new IllegalArgumentException("variable must not be blank");
                }
                if (jsonPath == null || !jsonPath.startsWith("$")) {
                    throw new IllegalArgumentException("jsonPath must start with '$': " + jsonPath);
                }
            }
        }
    }
}
