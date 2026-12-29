#!/bin/bash
set -uo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../../.." && pwd)"
STATE="${TMPDIR:-/tmp}/sentinel-verify"
PROMETHEUS="http://localhost:9090"
APP="http://localhost:8080"
JAVA="${JAVA_HOME:+$JAVA_HOME/bin/}java"
TRAFFIC_PID=""

mkdir -p "$STATE"

say() { echo "[$(date +%H:%M:%S)] $*"; }
pass() { say "PASS  $*"; }
fail() {
  say "FAIL  $*"
  say "Logs: $STATE"
  exit 1
}

usage() {
  cat <<'TEXT'
Usage: verify.sh <command>

  check   Build and test both apps, start them, create an order, confirm
          Sentinel is reading the metrics, then stop them (a few minutes)
  leak    Leak connections and confirm Sentinel warns LEAK, scored CORRECT
          (about 25 minutes)
  slow    Slow the queries and confirm Sentinel warns SLOW_QUERIES, scored
          CORRECT (about 35 minutes)
  status  Show what is running
  stop    Stop the two apps this script started
TEXT
}

port_open() { (exec 3<>"/dev/tcp/127.0.0.1/$1") 2>/dev/null; }

wait_for() {
  local seconds=$1 what=$2
  shift 2
  local end=$((SECONDS + seconds))
  until "$@"; do
    [ "$SECONDS" -ge "$end" ] && fail "$what (waited ${seconds}s)"
    sleep 2
  done
  pass "$what"
}

app_pid() {
  local pid
  pid=$(cat "$STATE/$1.pid" 2>/dev/null) || return 1
  ps -p "$pid" -o command= 2>/dev/null | grep -q "$1-.*\.jar" || return 1
  echo "$pid"
}

stop_app() {
  local pid
  pid=$(app_pid "$1") || return 0
  kill "$pid" 2>/dev/null
  for _ in 1 2 3 4 5 6 7 8 9 10; do
    app_pid "$1" >/dev/null || break
    sleep 1
  done
  app_pid "$1" >/dev/null && kill -9 "$pid" 2>/dev/null
  rm -f "$STATE/$1.pid"
  say "Stopped $1"
}

cleanup() {
  [ -n "$TRAFFIC_PID" ] && kill "$TRAFFIC_PID" 2>/dev/null
  stop_app monitor-demo
  stop_app sentinel
}

orders_sql() {
  (cd "$ROOT/monitor-demo" && docker compose exec -T postgres psql -U demo -d orders -tAc "$1")
}

sentinel_sql() {
  (cd "$ROOT/sentinel" && docker compose exec -T sentinel-db psql -U sentinel -d sentinel -tAc "$1")
}

orders_db_ready() { orders_sql "select 1" >/dev/null 2>&1; }
sentinel_db_ready() { sentinel_sql "select 1" >/dev/null 2>&1; }
prometheus_ready() { curl -sf --max-time 5 "$PROMETHEUS/-/ready" >/dev/null; }
app_healthy() { curl -sf --max-time 5 "http://localhost:8082/actuator/health" | grep -q '"UP"'; }

app_is_scraped() {
  curl -sfG --max-time 5 "$PROMETHEUS/api/v1/query" \
    --data-urlencode 'query=up{job="monitor-demo"}' | grep -q ',"1"\]'
}

sentinel_reads_pool() {
  grep -qE '(Low points|Average busy) \(last' "$STATE/sentinel.log"
}

start_docker() {
  docker info >/dev/null 2>&1 || fail "Docker is not running. Open Docker Desktop and try again"
  for port in 8080 8081 8082; do
    port_open "$port" && fail "Port $port is in use. Stop your running app first"
  done
  for app in monitor-demo sentinel; do
    (cd "$ROOT/$app" && docker compose up -d) >"$STATE/docker-$app.log" 2>&1 ||
      fail "docker compose up failed for $app"
  done
  wait_for 60 "Orders database is up" orders_db_ready
  wait_for 60 "Sentinel database is up" sentinel_db_ready
  wait_for 60 "Prometheus is up" prometheus_ready
}

build() {
  for app in monitor-demo sentinel; do
    say "Building $app: ./mvnw $*"
    (cd "$ROOT/$app" && ./mvnw -B "$@") >"$STATE/build-$app.log" 2>&1 || {
      grep -E 'ERROR|FAIL' "$STATE/build-$app.log" | head -20
      fail "$app build"
    }
    pass "$app build $(grep -E 'Tests run:.*Fail' "$STATE/build-$app.log" | tail -1 | sed 's/^\[[A-Z]*\] *//')"
  done
}

start_app() {
  local app=$1
  shift
  (cd "$ROOT/$app" && exec nohup "$JAVA" -jar target/"$app"-*.jar "$@") >"$STATE/$app.log" 2>&1 &
  echo $! >"$STATE/$app.pid"
}

no_errors() {
  local errors
  errors=$(grep -h ' ERROR ' "$STATE/monitor-demo.log" "$STATE/sentinel.log")
  if [ -n "$errors" ]; then
    echo "$errors" | head -10
    fail "No errors in the app logs"
  fi
  pass "No errors in the app logs"
}

smoke() {
  start_app monitor-demo "$@"
  wait_for 90 "monitor-demo is healthy" app_healthy
  start_app sentinel
  wait_for 90 "Sentinel is listening on 8081" port_open 8081

  local product id saved
  product="verify-$(date +%s)"
  id=$(curl -sf --max-time 10 -X POST "$APP/orders" -H "Content-Type: application/json" \
    -d "{\"product\":\"$product\",\"amount\":5}" | sed -n 's/.*"id":\([0-9]*\).*/\1/p')
  [ -n "$id" ] || fail "POST /orders returned no id"
  saved=$(orders_sql "select product from orders where id = $id")
  [ "$saved" = "$product" ] || fail "Order $id is not in PostgreSQL (found '$saved')"
  pass "Order $id was saved in PostgreSQL as $saved"

  wait_for 60 "Prometheus can read monitor-demo" app_is_scraped
  wait_for 120 "Sentinel is reading the connection pool" sentinel_reads_pool
  say "      $(grep -E '(Low points|Average busy) \(last' "$STATE/sentinel.log" | tail -1 | sed 's/.* : //')"
}

nothing_unscored() {
  [ "$(sentinel_sql "select count(*) from predictions where outcome is null")" = "0" ]
}

live_test() {
  local profile=$1 script=$2 cycles=$3 minutes=$4 expected=$5
  start_docker
  build -DskipTests package
  trap cleanup EXIT
  trap 'exit 130' INT TERM
  smoke "--spring.profiles.active=$profile"
  wait_for 90 "No older warning is waiting for a score" nothing_unscored

  local since row problem outcome predicted actual warned=""
  since=$(date -u +%Y-%m-%dT%H:%M:%SZ)
  CYCLES=$cycles "$ROOT/monitor-demo/scripts/$script" >"$STATE/traffic.log" 2>&1 &
  TRAFFIC_PID=$!
  say "Traffic started. Waiting up to $minutes minutes for a warning and its score"

  local end=$((SECONDS + minutes * 60))
  while [ "$SECONDS" -lt "$end" ]; do
    sleep 10
    row=$(sentinel_sql "select coalesce(problem,'NONE'), coalesce(outcome,''),
      round(extract(epoch from predicted_failure_at - made_at) / 60, 1),
      round(extract(epoch from actual_failure_at - made_at) / 60, 1)
      from predictions where made_at >= '$since' order by made_at limit 1")
    if [ -n "$row" ]; then
      IFS='|' read -r problem outcome predicted actual <<<"$row"
      if [ -z "$warned" ]; then
        warned=yes
        say "Sentinel warned: $problem, failure in $predicted min"
        [ "$problem" = "$expected" ] || fail "Expected $expected, got $problem"
        pass "Diagnosis is $expected"
      fi
      if [ -n "$outcome" ]; then
        say "Predicted $predicted min, failed after ${actual:-no failure} min, scored $outcome"
        [ "$outcome" = "CORRECT" ] || fail "Expected CORRECT, got $outcome"
        pass "The warning was scored CORRECT"
        return
      fi
    elif ! kill -0 "$TRAFFIC_PID" 2>/dev/null; then
      tail -3 "$STATE/traffic.log"
      fail "Traffic ended and Sentinel never warned"
    fi
  done
  fail "No scored warning within $minutes minutes"
}

case "${1:-}" in
  check)
    start_docker
    build verify
    trap cleanup EXIT
    trap 'exit 130' INT TERM
    smoke
    no_errors
    say "ALL CHECKS PASSED"
    ;;
  leak)
    live_test leak-test traffic.sh 13 32 LEAK
    say "LEAK TEST PASSED"
    ;;
  slow)
    live_test slow-test slow-traffic.sh 13 42 SLOW_QUERIES
    say "SLOW-QUERY TEST PASSED"
    ;;
  status)
    for app in monitor-demo sentinel; do
      if pid=$(app_pid "$app"); then say "$app: running (pid $pid)"; else say "$app: not started by this script"; fi
    done
    for port in 5432 5433 8080 8081 8082 9090; do
      if port_open "$port"; then say "port $port: open"; else say "port $port: closed"; fi
    done
    ;;
  stop) cleanup ;;
  *)
    usage
    exit 2
    ;;
esac
