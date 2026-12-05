package ru.rudoy.loadprofile.generator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Расписание сессий плана: какая последовательность достаётся каждому потоку.
 * <p>
 * Число потоков равно числу сессий окна, поэтому последовательность с весом w
 * должна достаться примерно w·N потокам. Точные числа сессий даёт правило
 * наибольших остатков; доля, не покрытая отобранными последовательностями,
 * остаётся за потоками без сессии. Одинаковые цепочки не идут сплошной серией:
 * очередной поток получает ту из них, у которой очередь подошла раньше.
 * <p>
 * Веса в самом плане JMeter не выражаются: контроллер пропускной способности
 * судит о каждой последовательности отдельно, и поток может прогнать обе
 * цепочки или не тронуть ни одной. Поэтому состав назначается заранее,
 * а план только читает назначение (файл {@code sessionType.csv}).
 */
public record SessionSchedule(List<String> types) {

    /** Метка потока без сессии: на неё не отвечает ни одна последовательность плана. */
    public static final String IDLE = "-";

    private static final double EPSILON = 1e-9;

    public SessionSchedule {
        types = List.copyOf(types);
    }

    public static SessionSchedule of(List<JmeterPlan.Sequence> sequences, int threads) {
        if (threads < 1) {
            throw new IllegalArgumentException("threads must be positive: " + threads);
        }
        int last = sequences.size();
        double[] quotas = new double[last + 1];
        double covered = 0;
        for (int i = 0; i < last; i++) {
            quotas[i] = sequences.get(i).weight() * threads;
            covered += sequences.get(i).weight();
        }
        quotas[last] = Math.max(0, 1 - covered) * threads;
        int[] counts = largestRemainder(quotas, threads);

        List<String> types = new ArrayList<>(threads);
        int[] done = new int[last + 1];
        for (int thread = 0; thread < threads; thread++) {
            int next = -1;
            double earliest = Double.MAX_VALUE;
            for (int i = 0; i <= last; i++) {
                if (done[i] >= counts[i]) {
                    continue;
                }
                double due = (done[i] + 0.5) / counts[i];
                if (due < earliest) {
                    earliest = due;
                    next = i;
                }
            }
            done[next]++;
            types.add(next == last ? IDLE : sequences.get(next).name());
        }
        return new SessionSchedule(types);
    }

    /** Целые числа, ближайшие к квотам; отклонение каждой квоты меньше единицы. */
    private static int[] largestRemainder(double[] quotas, int total) {
        int[] counts = new int[quotas.length];
        int assigned = 0;
        for (int i = 0; i < quotas.length; i++) {
            counts[i] = (int) Math.floor(quotas[i] + EPSILON);
            assigned += counts[i];
        }
        Integer[] byRemainder = new Integer[quotas.length];
        for (int i = 0; i < quotas.length; i++) {
            byRemainder[i] = i;
        }
        // при равных остатках раньше меньший номер: результат не зависит от порядка сортировки
        Arrays.sort(byRemainder, Comparator
                .comparingDouble((Integer i) -> -(quotas[i] - Math.floor(quotas[i] + EPSILON)))
                .thenComparingInt(i -> i));
        for (int k = 0; assigned < total; k++, assigned++) {
            counts[byRemainder[k]]++;
        }
        return counts;
    }
}
