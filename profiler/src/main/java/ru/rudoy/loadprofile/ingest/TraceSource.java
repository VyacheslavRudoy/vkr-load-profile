package ru.rudoy.loadprofile.ingest;

import java.util.List;

/**
 * Источник трассировок: выгружает спаны за окно времени. Построение профиля
 * опирается на этот интерфейс, поэтому хранилище трассировок заменяется без
 * изменений в остальных модулях.
 */
public interface TraceSource {

    /** Спаны трасс, попавших в окно. Пустое окно — пустой список. */
    List<Span> fetch(TimeWindow window);
}
