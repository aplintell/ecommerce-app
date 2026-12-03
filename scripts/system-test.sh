#!/bin/sh
# System test: builds the jar, starts the app, Kafka and Mailpit with docker compose, runs
# LoginFlowSystemTest against them over real HTTP, and always removes the stack again.
# The exit code is the result. Needs JDK 21 (JAVA_HOME), Docker, and free ports 8080, 8025, 1025 and 9092.
#
# Usage: sh scripts/system-test.sh
set -eu

cd "$(dirname "$0")/.."

APP_URL=http://localhost:8080
MAILPIT_URL=http://localhost:8025
START_TIMEOUT_SECONDS=120
REPORT=target/surefire-reports/TEST-com.example.ecommerce.system.LoginFlowSystemTest.xml

fail() {
    echo "system-test: $1" >&2
    exit 1
}

cleanup() {
    status=$?
    echo "system-test: removing the stack"
    docker compose down -v || echo "system-test: docker compose down failed" >&2
    exit "$status"
}

sh ./mvnw -B -q clean package -DskipTests

trap cleanup EXIT
trap 'exit 130' INT TERM

docker compose up -d --build

echo "system-test: waiting for $APP_URL/products"
deadline=$(($(date +%s) + START_TIMEOUT_SECONDS))
until [ "$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 "$APP_URL/products" || true)" = 200 ]; do
    if [ "$(date +%s)" -ge "$deadline" ]; then
        docker compose logs app
        fail "the app did not answer within $START_TIMEOUT_SECONDS seconds"
    fi
    sleep 2
done

docker compose ps
running=$(docker compose ps --status running --services)
for service in app kafka mailpit; do
    echo "$running" | grep -qx "$service" || fail "service $service is not running"
done

curl -fsS -X DELETE "$MAILPIT_URL/api/v1/messages" >/dev/null

if ! sh ./mvnw -B test -Dtest=LoginFlowSystemTest -Dsurefire.failIfNoSpecifiedTests=false -DsystemTest=true; then
    docker compose logs app
    fail "LoginFlowSystemTest failed"
fi

# Maven also succeeds if no test ran or the test was skipped; do not report that as a pass.
[ -f "$REPORT" ] || fail "LoginFlowSystemTest did not run"
header=$(grep -m1 '<testsuite ' "$REPORT")
echo "$header" | grep -q ' tests="[1-9]' || fail "LoginFlowSystemTest ran no tests"
echo "$header" | grep -q ' skipped="0"' || fail "LoginFlowSystemTest was skipped"

# AC 14 against the real stack: no password, email address or login link in the app log.
app_log=$(docker compose logs app)
echo "$app_log" | grep -q 'Sending login confirmation email for user' || fail "the app log is missing the consumer line"
if echo "$app_log" | grep -qiE 'demo-password-1|demo@example\.com|login/confirm\?token='; then
    fail "the app log contains a password, an email address or a login link"
fi

echo "system-test: PASSED"
