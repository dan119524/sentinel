#!/bin/bash

BASE_URL="${BASE_URL:-http://localhost:8080}"
RATE="${RATE:-2}"
WARMUP_SECONDS="${WARMUP_SECONDS:-360}"
CYCLE_SECONDS="${CYCLE_SECONDS:-120}"
CYCLES="${CYCLES:-12}"

log() {
  echo "[$(date +%H:%M:%S)] $*"
}

INTERVAL=$(awk "BEGIN { print 1 / $RATE }")

send_orders() {
  local seconds=$1
  for ((n = 0; n < seconds * RATE; n++)); do
    curl --max-time 60 -s -o /dev/null -X POST "$BASE_URL/orders" \
      -H "Content-Type: application/json" \
      -d '{"product":"latte","amount":5}' &
    sleep "$INTERVAL"
  done
}

trap 'log "Stopped."; kill $(jobs -p) 2>/dev/null; exit 0' INT TERM

status=$(curl --max-time 5 -s -o /dev/null -w "%{http_code}" "$BASE_URL/test/slow")
if [ "$status" != "200" ]; then
  echo "Slow-query endpoint not available (HTTP $status)."
  echo "Start the app with: ./mvnw spring-boot:run -Dspring-boot.run.profiles=slow-test"
  exit 1
fi

log "Resetting the query delay: $(curl --max-time 5 -s -X DELETE "$BASE_URL/test/slow")"
log "Warm-up: ${WARMUP_SECONDS}s at $RATE orders/s with no delay"
send_orders "$WARMUP_SECONDS"

log "Starting: $CYCLES cycles of ${CYCLE_SECONDS}s at $RATE orders/s, slower every cycle"
for ((cycle = 1; cycle <= CYCLES; cycle++)); do
  log "Cycle $cycle: delay -> $(curl --max-time 5 -s -X POST "$BASE_URL/test/slow")"
  send_orders "$CYCLE_SECONDS"
done

wait
log "Done. Delay: $(curl --max-time 5 -s "$BASE_URL/test/slow")"
log "Reset it with: curl --max-time 5 -X DELETE $BASE_URL/test/slow"
