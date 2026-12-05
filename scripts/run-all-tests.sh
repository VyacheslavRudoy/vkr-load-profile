#!/usr/bin/env bash
# Запускает все прогоны последовательно: эксперимент с тремя зёрнами
# генератора, нагрузочные прогоны, получасовой прогон и замер времени команд.
# Каждый прогон ждёт завершения предыдущего, стенд перезапускается между ними;
# результаты разных прогонов лежат раздельно.
set -uo pipefail
cd "$(dirname "$0")/.."

# $1 — каталог результатов, остальное — команда. Код выхода — в exit.txt:
# неудача одного прогона не останавливает остальные.
run() {
  local out=$1
  shift
  mkdir -p "$out"
  if "$@" > "$out/test.log" 2>&1; then
    echo "exit=0" > "$out/exit.txt"
  else
    echo "exit=$?" > "$out/exit.txt"
    echo "Прогон $out завершился с ошибкой — см. $out/test.log" >&2
  fi
}

for seed in 31 47 83; do
  echo "== Эксперимент: 12 сессий/мин, зерно $seed"
  run "results/seed-$seed" env "SEED=$seed" RATE=12 DURATION=300 \
    "OUTDIR=results/seed-$seed" scripts/run-experiment.sh
done

for rate in 24 48 96 192 384; do
  echo "== Нагрузка: $rate сессий/мин"
  run "results/load-${rate}spm" env "RATE=$rate" DURATION=300 scripts/run-load-test.sh
done

echo "== Получасовой прогон: 48 сессий/мин"
run results/soak-48spm env RATE=48 DURATION=1800 \
  OUTDIR=results/soak-48spm scripts/run-load-test.sh

echo "== Время команд: 96 сессий/мин"
run results/perf-96spm env RATE=96 DURATION=300 scripts/time-commands.sh

echo "== ВСЕ ПРОГОНЫ ЗАВЕРШЕНЫ"
