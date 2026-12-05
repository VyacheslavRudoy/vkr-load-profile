package ru.rudoy.loadprofile.generator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class SessionScheduleTest {

    @Test
    void countsFollowWeights() {
        // веса профиля из 28 сессий: 13, 8, 6 и 1 сессия такого типа
        List<String> types = SessionSchedule.of(List.of(
                sequence("Полная покупка", 13.0 / 28),
                sequence("Быстрый просмотр", 8.0 / 28),
                sequence("Просмотр с товаром", 6.0 / 28),
                sequence("Хвост заказа", 1.0 / 28)), 28).types();

        assertThat(types).hasSize(28);
        assertThat(types).filteredOn("Полная покупка"::equals).hasSize(13);
        assertThat(types).filteredOn("Быстрый просмотр"::equals).hasSize(8);
        assertThat(types).filteredOn("Просмотр с товаром"::equals).hasSize(6);
        assertThat(types).filteredOn("Хвост заказа"::equals).hasSize(1);
    }

    @Test
    void countDiffersFromQuotaByLessThanOne() {
        // квоты 3,6, 3,4 и 3,0: дополнительная сессия уходит наибольшему остатку
        List<String> types = SessionSchedule.of(List.of(
                sequence("А", 0.36), sequence("Б", 0.34), sequence("В", 0.30)), 10).types();

        assertThat(types).filteredOn("А"::equals).hasSize(4);
        assertThat(types).filteredOn("Б"::equals).hasSize(3);
        assertThat(types).filteredOn("В"::equals).hasSize(3);
    }

    @Test
    void uncoveredShareLeavesThreadsWithoutSession() {
        // веса покрывают 0,8: два потока из десяти остаются без сессии
        List<String> types = SessionSchedule.of(List.of(
                sequence("А", 0.5), sequence("Б", 0.3)), 10).types();

        assertThat(types).hasSize(10);
        assertThat(types).filteredOn(SessionSchedule.IDLE::equals).hasSize(2);
        assertThat(types).filteredOn("А"::equals).hasSize(5);
        assertThat(types).filteredOn("Б"::equals).hasSize(3);
    }

    @Test
    void occurrencesAreInterleaved() {
        // при равных весах выдачи чередуются строго
        List<String> equal = SessionSchedule.of(List.of(
                sequence("А", 0.5), sequence("Б", 0.5)), 10).types();
        assertThat(equal).containsExactly("А", "Б", "А", "Б", "А", "Б", "А", "Б", "А", "Б");

        // редкая последовательность достаётся середине расписания, а не первому потоку
        List<String> rare = SessionSchedule.of(List.of(
                sequence("А", 13.0 / 14), sequence("Б", 1.0 / 14)), 14).types();
        assertThat(rare.indexOf("Б")).isBetween(4, 9);

        // потоки без сессии распределены по расписанию, а не собраны в конце
        List<String> idle = SessionSchedule.of(List.of(sequence("А", 0.8)), 10).types();
        assertThat(idle.indexOf(SessionSchedule.IDLE)).isLessThan(7);
    }

    @Test
    void singleSequenceGoesToEveryThread() {
        assertThat(SessionSchedule.of(List.of(sequence("А", 1.0)), 4).types())
                .containsExactly("А", "А", "А", "А");
    }

    @Test
    void rejectsNonPositiveThreads() {
        assertThatThrownBy(() -> SessionSchedule.of(List.of(sequence("А", 1.0)), 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static JmeterPlan.Sequence sequence(String name, double weight) {
        return new JmeterPlan.Sequence(name, weight, List.of(
                new JmeterPlan.HttpRequest("GET", "/api/products", List.of(), List.of())));
    }
}
