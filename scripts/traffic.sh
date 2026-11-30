#!/bin/bash
#
# Sped-up leak test traffic for Sentinel.
#
# Each cycle has a busy phase and a quiet phase. One connection is leaked at the
# start of every cycle, so each cycle's low point should be one higher than the last.
#
# The app must run with the leak-test profile:
#   ./mvnw spring-boot:run -Dspring-boot.run.profiles=leak-test
#
# Every setting can be overridden, for example:
#   RATE=100 CYCLES=5 ./scripts/traffic.sh

BASE_URL="${BASE_URL:-http://localhost:8080}"
BUSY_SECONDS="${BUSY_SECONDS:-60}"    # length of the busy phase
QUIET_SECONDS="${QUIET_SECONDS:-60}"  # length of the quiet phase
RATE="${RATE:-50}"                    # orders per second while busy
QUIET_RATE="${QUIET_RATE:-1}"         # orders per second while quiet
CYCLES="${CYCLES:-10}"                # 10 cycles = 20 minutes, past the expected failure

log() {
  echo "[$(date +%H:%M:%S)] $*"
}

# Sends orders at a steady rate for a number of seconds.
send_orders() {
  local rate=$1
  local seconds=$2
  for ((s = 0; s < seconds; s++)); do
    for ((r = 0; r < rate; r++)); do
      curl -s -o /dev/null -X POST "$BASE_URL/orders" \
        -H "Content-Type: application/json" \
        -d '{"product":"latte","amount":5}' &
    done
    sleep 1
  done
  wait
}

# Stops all background requests if the script is interrupted with Ctrl+C.
trap 'log "Stopped."; kill $(jobs -p) 2>/dev/null; exit 0' INT TERM

# Check the leak endpoint is available before starting.
status=$(curl -s -o /dev/null -w "%{http_code}" "$BASE_URL/test/leak")
if [ "$status" != "200" ]; then
  echo "Leak endpoint not available (HTTP $status)."
  echo "Start the app with: ./mvnw spring-boot:run -Dspring-boot.run.profiles=leak-test"
  exit 1
fi

# Start from a clean pool.
log "Releasing leftover leaks: $(curl -s -X DELETE "$BASE_URL/test/leak")"
log "Starting: $CYCLES cycles of ${BUSY_SECONDS}s busy ($RATE/s) + ${QUIET_SECONDS}s quiet ($QUIET_RATE/s)"

for ((cycle = 1; cycle <= CYCLES; cycle++)); do
  # Leak in the background: once the pool is full, this call can wait up to 30 seconds.
  (log "Cycle $cycle: leak -> $(curl -s -X POST "$BASE_URL/test/leak")") &

  log "Cycle $cycle: busy"
  send_orders "$RATE" "$BUSY_SECONDS"

  log "Cycle $cycle: quiet"
  send_orders "$QUIET_RATE" "$QUIET_SECONDS"
done

log "Done. Leaked connections: $(curl -s "$BASE_URL/test/leak")"
log "Release them with: curl -X DELETE $BASE_URL/test/leak"
