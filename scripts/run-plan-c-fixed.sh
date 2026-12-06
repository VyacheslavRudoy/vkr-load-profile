#!/usr/bin/env bash
# Прогон C' — ручной план C с двумя исправленными настройками JMeter (один таймер
# вместо пяти в общей области действия и новый идентификатор сессии на каждой
# итерации). Показывает, объясняется ли отставание ручного плана только этими
# настройками. Порядок тот же, что у прогона C в run-experiment.sh: чистое состояние
# сервисов, 300 с нагрузки, пауза на доотправку span'ов, профиль по окну прогона,
# сравнение с эталоном. Повторы идут подряд, между ними сервисы перезапускаются.
# Результаты — в $OUTDIR/repeat-N:
#   REPEATS=3 DURATION=300 OUTDIR=results/plan-c-fixed scripts/run-plan-c-fixed.sh
set -euo pipefail

cd "$(dirname "$0")/.."

REPEATS="${REPEATS:-3}"
DURATION="${DURATION:-300}"
SETTLE=30
OUTDIR="${OUTDIR:-results/plan-c-fixed}"
DB_URL="${DB_URL:-jdbc:postgresql://localhost:15432/profile}"
DB_USER="${DB_USER:-postgres}"
DB_PASSWORD="${DB_PASSWORD:-postgres}"
PLAN_DIR=docs/experiment/plan-c-fixed

# системный JAVA_HOME бывает JDK 11: выбираем первый кандидат с версией 21+
find_java() {
  local candidate
  for candidate in "${JAVA_HOME:-}" "$HOME/.jdks/temurin-21.0.12.1"; do
    if [[ -n $candidate && -x $candidate/bin/java ]] \
        && "$candidate/bin/java" -version 2>&1 | grep -q 'version "2[1-9]'; then
      echo "$candidate"
      return
    fi
  done
  echo "Нужен JDK 21: задайте JAVA_HOME или положите его в ~/.jdks" >&2
  exit 1
}
export JAVA_HOME=$(find_java)
JAVA="$JAVA_HOME/bin/java"

if [[ -x tools/apache-jmeter-5.6.3/bin/jmeter.sh ]]; then
  JMETER=$(pwd)/tools/apache-jmeter-5.6.3/bin/jmeter.sh
elif [[ -n "${JMETER_HOME:-}" && -x "$JMETER_HOME/bin/jmeter.sh" ]]; then
  JMETER="$JMETER_HOME/bin/jmeter.sh"
elif [[ -x /d/Jmeter/apache-jmeter-5.6.2/bin/jmeter.sh ]]; then
  JMETER=/d/Jmeter/apache-jmeter-5.6.2/bin/jmeter.sh
else
  echo "JMeter не найден: положите 5.6.x в tools/ или задайте JMETER_HOME" >&2
  exit 1
fi

PROFILER=profiler/target/profiler.jar
if [[ ! -f $PROFILER ]]; then
  echo "Сначала сборка: ./mvnw verify" >&2
  exit 1
fi

# Границы окна — моменты старта и окончания нагрузки: пауза на доотправку
# span'ов в окно не входит, иначе она занижает интенсивность профиля.
iso() { date -u +%Y-%m-%dT%H:%M:%SZ; }

build_profile() { # $1 имя, $2 from, $3 to
  local out
  out=$("$JAVA" -jar "$PROFILER" build-profile \
    --from "$2" --to "$3" --name "$1" \
    --db-url "$DB_URL" --db-user "$DB_USER" --db-password "$DB_PASSWORD")
  echo "$out"
  # вывод команды в консольной кодировке; ищем только ASCII-часть id=N
  echo "$out" | grep -ao 'id=[0-9]*' | head -1 | cut -d= -f2
}

mkdir -p results "$OUTDIR"
docker compose up --build --detach --wait
trap 'docker compose down' EXIT

# эталон нужен для сравнения после каждого повтора
REF_OUT=$("$JAVA" -jar "$PROFILER" load-profile --file docs/experiment/reference-profile.json \
  --db-url "$DB_URL" --db-user "$DB_USER" --db-password "$DB_PASSWORD")
ID_REF=$(echo "$REF_OUT" | grep -ao 'id=[0-9]*' | head -1 | cut -d= -f2)
if [[ -z $ID_REF ]]; then echo "Эталонный профиль не сохранился" >&2; exit 1; fi

for i in $(seq 1 "$REPEATS"); do
  OUT="$OUTDIR/repeat-$i"
  mkdir -p "$OUT/plan"
  echo "== Прогон C': повтор $i из $REPEATS, $DURATION с"
  docker compose restart gateway catalog-service order-service >/dev/null
  docker compose up --detach --wait >/dev/null
  cp "$PLAN_DIR"/* "$OUT/plan/"
  C_FROM=$(iso)
  (cd "$OUT/plan" && "$JMETER" -f -n -t plan-c-fixed.jmx -l run.jtl -Jduration="$DURATION" >/dev/null)
  C_TO=$(iso)
  echo "$C_FROM $C_TO" > "$OUT/window.txt"
  sleep "$SETTLE"
  ID_C=$(build_profile "run-c-fixed-$i" "$C_FROM" "$C_TO" | tee "$OUT/build-profile.txt" | tail -1)
  if [[ -z $ID_C ]]; then echo "Профиль C' повтор $i не сохранился — проверьте Jaeger" >&2; exit 1; fi
  echo "Профиль C': id=$ID_C"
  "$JAVA" -jar "$PROFILER" compare --first "$ID_REF" --second "$ID_C" \
    --db-url "$DB_URL" --db-user "$DB_USER" --db-password "$DB_PASSWORD" > "$OUT/compare-c-fixed.txt"
done

echo "== Готово: $OUTDIR/repeat-*/compare-c-fixed.txt"
