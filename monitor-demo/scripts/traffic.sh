#!/bin/bash

BASE_URL="${BASE_URL:-http://localhost:8080}"
BUSY_SECONDS="${BUSY_SECONDS:-60}"
QUIET_SECONDS="${QUIET_SECONDS:-60}"
RATE="${RATE:-50}"
QUIET_RATE="${QUIET_RATE:-1}"
CYCLES="${CYCLES:-10}"

log() {
  echo "[$(date +%H:%M:%S)] $*"
}

send_orders() {
  local rate=$1
  local seconds=$2
  for ((s = 0; s < seconds; s++)); do
    for ((r = 0; r < rate; r++)); do
      curl --max-time 5 -s -o /dev/null -X POST "$BASE_URL/orders" \
        -H "Content-Type: application/json" \
        -d '{"product":"latte","amount":5}' &
    done
    sleep 1
  done
  wait
}

trap 'log "Stopped."; kill $(jobs -p) 2>/dev/null; exit 0' INT TERM

status=$(curl --max-time 5 -s -o /dev/null -w "%{http_code}" "$BASE_URL/test/leak")
if [ "$status" != "200" ]; then
  echo "Leak endpoint not available (HTTP $status)."
  echo "Start the app with: ./mvnw spring-boot:run -Dspring-boot.run.profiles=leak-test"
  exit 1
fi

log "Releasing leftover leaks: $(curl --max-time 5 -s -X DELETE "$BASE_URL/test/leak")"
log "Starting: $CYCLES cycles of ${BUSY_SECONDS}s busy ($RATE/s) + ${QUIET_SECONDS}s quiet ($QUIET_RATE/s)"

for ((cycle = 1; cycle <= CYCLES; cycle++)); do
  (log "Cycle $cycle: leak -> $(curl --max-time 5 -s -X POST "$BASE_URL/test/leak")") &

  log "Cycle $cycle: busy"
  send_orders "$RATE" "$BUSY_SECONDS"

  log "Cycle $cycle: quiet"
  send_orders "$QUIET_RATE" "$QUIET_SECONDS"
done

log "Done. Leaked connections: $(curl --max-time 5 -s "$BASE_URL/test/leak")"
log "Release them with: curl --max-time 5 -X DELETE $BASE_URL/test/leak"
