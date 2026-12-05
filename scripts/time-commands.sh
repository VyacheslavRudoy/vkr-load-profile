#!/usr/bin/env bash
# Замеряет время команд профилировщика на трассировках прогона генератора:
# build-profile, generate и compare. Каждая команда — отдельный процесс,
# поэтому в её время входит запуск виртуальной машины.
#
#   RATE=96 scripts/time-commands.sh
set -euo pipefail

cd "$(dirname "$0")/.."

RATE="${RATE:-96}"
DURATION="${DURATION:-300}"
SEED="${SEED:-31}"
SETTLE=30
OUTDIR="${OUTDIR:-results/perf-${RATE}spm}"
DB_URL="${DB_URL:-jdbc:postgresql://localhost:15432/profile}"
DB_USER="${DB_USER:-postgres}"
DB_PASSWORD="${DB_PASSWORD:-postgres}"
DB=(--db-url "$DB_URL" --db-user "$DB_USER" --db-password "$DB_PASSWORD")

find_java() {
  local candidate
  for candidate in "${JAVA_HOME:-}" "$HOME/.jdks/temurin-21.0.12.1"; do
    if [[ -n $candidate && -x $candidate/bin/java ]] \
        && "$candidate/bin/java" -version 2>&1 | grep -q 'version "2[1-9]'; then
      echo "$candidate"
      return
    fi
  done
  echo "Нужен JDK 21" >&2
  exit 1
}
JAVA="$(find_java)/bin/java"

PROFILER=profiler/target/profiler.jar
GENERATOR=demo-stand/traffic-generator/target/traffic-generator.jar
[[ -f $PROFILER && -f $GENERATOR ]] || { echo "Сначала сборка: ./mvnw verify" >&2; exit 1; }

iso() { date -u +%Y-%m-%dT%H:%M:%SZ; }

# $1 — метка команды, остальное — сама команда; время пишется в timing.csv
timed() {
  local label=$1
  shift
  local begin
  begin=$(date +%s%N)
  "$@" > /dev/null
  local ms=$(( ($(date +%s%N) - begin) / 1000000 ))
  awk -v label="$label" -v ms="$ms" 'BEGIN { printf "%s,%.1f\n", label, ms / 1000 }' | tee -a "$OUTDIR/timing.csv"
}

profile_id() { # $1 — вывод команды
  echo "$1" | grep -ao 'id=[0-9]*' | head -1 | cut -d= -f2
}

mkdir -p "$OUTDIR"
docker compose up --build --detach --wait
trap 'docker compose down' EXIT

FROM=$(iso)
"$JAVA" -jar "$GENERATOR" --sessions-per-minute "$RATE" --duration-seconds "$DURATION" --seed "$SEED" > /dev/null
TO=$(iso)
sleep "$SETTLE"

A_OUT=$("$JAVA" -jar "$PROFILER" build-profile \
  --from "$FROM" --to "$TO" --name "perf-${RATE}-a" "${DB[@]}")
ID_A=$(profile_id "$A_OUT")
[[ -n "$ID_A" ]] || { echo "Профиль не сохранился — проверьте Jaeger" >&2; exit 1; }

REF_OUT=$("$JAVA" -jar "$PROFILER" load-profile --file docs/experiment/reference-profile.json "${DB[@]}")
ID_REF=$(profile_id "$REF_OUT")

timed build-profile "$JAVA" -jar "$PROFILER" build-profile \
  --from "$FROM" --to "$TO" --name "perf-${RATE}-b" "${DB[@]}"
timed generate "$JAVA" -jar "$PROFILER" generate --profile-id "$ID_A" \
  --host localhost --port 18080 --out "$OUTDIR/plan-b" "${DB[@]}"
timed compare "$JAVA" -jar "$PROFILER" compare --first "$ID_REF" --second "$ID_A" "${DB[@]}"

echo "== Готово: $OUTDIR/timing.csv"
