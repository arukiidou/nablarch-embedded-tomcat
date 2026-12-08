#!/usr/bin/env bash
# distroless イメージを作り、起動・応答・SIGTERM によるグレースフルシャットダウンを確かめる。
# 前提: Docker が動いていること（compose モードは Docker Compose v2 も）。jib モードは JDK 21 と Maven も必要。
#
# 使い方（このディレクトリで実行）:
#   ./verify-docker.sh jib         Jib（mvn package jib:dockerBuild）で作ったイメージを docker run で確かめる
#   ./verify-docker.sh dockerfile  Dockerfile で作ったイメージを docker run で確かめる
#   ./verify-docker.sh compose     compose.yml（Dockerfile 版）で確かめる
set -euo pipefail

cd "$(dirname "$0")"
MODE=${1:-jib}
NAME=nablarch-embedded-tomcat-example
PORT=${HOST_PORT:-18080}
export HOST_PORT=$PORT

logs() { docker logs "$NAME" 2>&1; }
fail() { echo "NG: $*" >&2; logs >&2 || true; exit 1; }

echo "== 1. イメージを作って起動する（モード: $MODE）"
docker rm -f "$NAME" >/dev/null 2>&1 || true
case "$MODE" in
    jib)
        mvn -q -B -f ../../pom.xml install -DskipTests
        mvn -q -B package jib:dockerBuild
        IMAGE=nablarch-embedded-tomcat-example
        ;;
    dockerfile)
        IMAGE=nablarch-embedded-tomcat-example:dockerfile
        docker build -f Dockerfile -t "$IMAGE" ../..
        ;;
    compose)
        IMAGE=nablarch-embedded-tomcat-example:dockerfile
        docker compose build
        ;;
    *)
        echo "usage: $0 [jib|dockerfile|compose]" >&2
        exit 2
        ;;
esac
docker image inspect "$IMAGE" --format 'User={{.Config.User}} Entrypoint={{json .Config.Entrypoint}}'

# ルートファイルシステムは読み取り専用、/tmp だけ書き込み可。ユーザーは distroless の nonroot（65532）
if [ "$MODE" = compose ]; then
    docker compose up -d
else
    docker run -d --name "$NAME" -p "$PORT:8080" --read-only --tmpfs /tmp \
        -e SHUTDOWN_TIMEOUT_SECONDS=20 "$IMAGE" >/dev/null
fi
for _ in $(seq 1 60); do
    curl -fs -o /dev/null "http://localhost:$PORT/hello" && break
    sleep 0.5
done
echo "実行ユーザー: $(docker inspect "$NAME" --format '{{.Config.User}}')"

echo "== 2. 応答"
body=$(curl -fs "http://localhost:$PORT/hello") || fail "/hello に応答しない"
[ "$body" = "nablarch:GET /hello" ] || fail "想定外の応答: $body"
echo "OK: $body"

echo "== 2b. Bean Validation（POST /users）"
code=$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' \
  -d '{"name":"taro","email":"taro@example.com"}' "http://localhost:$PORT/users")
[ "$code" = "200" ] || fail "正しい入力で 200 にならない: $code"
err=$(curl -s -w ' %{http_code}' -X POST -H 'Content-Type: application/json' \
  -d '{"name":"12345678901","email":"bad"}' "http://localhost:$PORT/users")
case "$err" in
  *'"field":"email"'*'"field":"name"'*' 400') echo "OK: 不正な入力は 400: $err" ;;
  *) fail "不正な入力で想定のエラーにならない: $err" ;;
esac

echo "== 3. 処理中のリクエスト（/slow は1.5秒かかる）がある状態で SIGTERM を送る"
tmp=$(mktemp -d)
curl -s -o "$tmp/slow.body" -w '%{http_code}' "http://localhost:$PORT/slow" > "$tmp/slow.status" &
slow_pid=$!
sleep 0.5
if [ "$MODE" = compose ]; then
    docker compose stop >/dev/null &      # stop_grace_period: 30s
else
    docker stop -t 30 "$NAME" >/dev/null &
fi
stop_pid=$!
sleep 0.3
if curl -s -m 2 -o /dev/null "http://localhost:$PORT/new"; then
    echo "注意: 停止中の新しい接続が受け付けられた（Docker のポート転送の挙動による場合がある）"
else
    echo "OK: 停止中の新しい接続は失敗した"
fi
wait "$slow_pid" || true
wait "$stop_pid"

echo "== 4. 結果"
[ "$(cat "$tmp/slow.status")" = "200" ] || fail "処理中だった /slow が 200 で返らなかった: $(cat "$tmp/slow.status")"
echo "OK: 処理中だった /slow は最後まで処理された: $(cat "$tmp/slow.body")"
exit_code=$(docker inspect "$NAME" --format '{{.State.ExitCode}}')
echo "終了コード: $exit_code（SIGTERM で JVM が終了すると通常 143。SIGKILL まで待たされた場合は 137）"
[ "$exit_code" != "137" ] || fail "SIGKILL で止まった（グレースフルシャットダウンが終わらなかった）"
logs | grep -E "Commencing graceful shutdown|Graceful shutdown complete" \
    || fail "グレースフルシャットダウンのログが見つからない"

if [ "$MODE" = compose ]; then
    docker compose down >/dev/null
else
    docker rm "$NAME" >/dev/null
fi
rm -rf "$tmp"
echo "== すべて OK（$MODE）"
