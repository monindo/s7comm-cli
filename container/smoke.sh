#!/bin/sh
# Tests a container image of the s7 command. Usage: container/smoke.sh IMAGE [X.Y.Z]
# It needs docker only. It publishes no port, and removes the containers, the network and the volumes that it makes.
# DOCKER_DEFAULT_PLATFORM=linux/amd64 (or linux/arm64) selects the platform of the image.
# Exit status: 0 if the image is good, 1 if a check fails, 2 if the command line is wrong.
set -eu

if [ $# -lt 1 ] || [ $# -gt 2 ] || [ -z "$1" ]; then
    echo "usage: container/smoke.sh IMAGE [X.Y.Z]" >&2
    exit 2
fi
image=$1
version=${2:-}
files=$(cd "$(dirname "$0")/smoke" && pwd)
name=s7-smoke-$$
# Seconds: an emulated platform is slow.
limit=180

cleanup() {
    docker rm -f "$name-serve" "$name-client" "$name-tool" >/dev/null 2>&1 || true
    docker network rm "$name" >/dev/null 2>&1 || true
    docker volume rm -f "$name-config" "$name-state" >/dev/null 2>&1 || true
}
trap cleanup EXIT
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM

fail() {
    echo "FAILED: $*" >&2
    if docker inspect "$name-serve" >/dev/null 2>&1; then
        echo "--- log of serve" >&2
        docker logs "$name-serve" >&2 2>&1 || true
    fi
    exit 1
}

# docker run with the hardening options.
hardened() {
    docker run --read-only --tmpfs /tmp --cap-drop ALL --security-opt no-new-privileges "$@"
}

# The s7 command in a second container, on the private network. Its audit trail goes to /tmp: without a place for
# it, a write stops before it is sent.
client() {
    hardened --rm --name "$name-client" --network "$name" -e S7_STATE_DIR=/tmp/state "$image" "$@"
}

# Puts a file of smoke/ in the configuration volume. Only this container is root.
configure() {
    docker run --rm -i --name "$name-tool" --network none --user 0:0 --entrypoint sh -v "$name-config:/etc/s7" \
        "$image" -c 'cat > /etc/s7/serve.json && chmod 0644 /etc/s7/serve.json' < "$files/$1"
}

label() {
    docker image inspect --format "{{ index .Config.Labels \"org.opencontainers.image.$1\" }}" "$image"
}

expect_label() {
    value=$(label "$1")
    [ "$value" = "$2" ] || fail "the label $1 is '$value', not '$2'"
}

# Reads an address until it has the value, up to the limit.
wait_value() {
    end=$(($(date +%s) + limit))
    while :; do
        last=$(client read "$name-serve" "$1" -o json 2>&1) && has_value "$last" "$2" && return 0
        [ "$(docker inspect --format '{{.State.Running}}' "$name-serve")" = true ] || fail "serve stopped"
        [ "$(date +%s)" -lt "$end" ] || fail "$1 is not $2 after $limit s. Last answer: $last"
        sleep 1
    done
}

has_value() {
    printf '%s\n' "$1" | grep -Eq "\"value\": *\\[? *$2 *(\\]|,|}|\$)"
}

echo "1. version and exit codes"
got=$(hardened --rm --name "$name-tool" "$image" version -o json) || fail "version does not run"
if [ -n "$version" ]; then
    printf '%s\n' "$got" | grep -Fq "\"cli\": \"$version\"" || fail "the version is not $version: $got"
fi
code=0
hardened --rm --name "$name-tool" "$image" --no-such-option >/dev/null 2>&1 || code=$?
[ "$code" -eq 2 ] || fail "a usage error exits with $code, not 2"

echo "2. user and labels"
user=$(docker image inspect --format '{{.Config.User}}' "$image")
[ "$user" = 10001:10001 ] || fail "the user of the image is '$user', not 10001:10001"
ids=$(hardened --rm --name "$name-tool" --entrypoint sh "$image" -c 'echo "$(id -u):$(id -g)"')
[ "$ids" = 10001:10001 ] || fail "the program runs as $ids, not 10001:10001"
expect_label title s7comm-cli
expect_label vendor Monindo
expect_label licenses AGPL-3.0-only
expect_label source https://github.com/monindo/s7comm-cli
expect_label base.name docker.io/library/eclipse-temurin:21-jre-noble
for l in description version revision created; do
    [ -n "$(label "$l")" ] || fail "the label $l is missing"
done
[ -z "$version" ] || expect_label version "$version"

echo "3. serve --check"
docker network create --internal "$name" >/dev/null
docker volume create "$name-config" >/dev/null
docker volume create "$name-state" >/dev/null
configure serve.json || fail "the configuration cannot be written"
hardened --rm --name "$name-tool" --network none -v "$name-config:/etc/s7:ro" "$image" \
    serve /etc/s7/serve.json --check >/dev/null || fail "serve --check refuses smoke/serve.json"

echo "4. serve, and a read from a second container"
hardened -d --name "$name-serve" --network "$name" -v "$name-config:/etc/s7:ro" -v "$name-state:/var/lib/s7" \
    "$image" >/dev/null || fail "serve does not start"
wait_value DB1.DBD0:DINT 41
wait_value DB1.DBD4:DINT 7

echo "5. a write is refused"
code=0
got=$(client write "$name-serve" DB1.DBD4:DINT 8 --yes 2>&1) || code=$?
# 4: the server answered with an error. Another code can mean that nothing was sent.
[ "$code" -eq 4 ] || fail "a write exits with $code, not 4: $got"
wait_value DB1.DBD4:DINT 7

echo "6. SIGHUP and SIGTERM"
configure reload.json || fail "the configuration cannot be written"
docker kill -s HUP "$name-serve" >/dev/null || fail "SIGHUP cannot be sent"
wait_value DB1.DBD0:DINT 42
docker stop -t 60 "$name-serve" >/dev/null
code=$(docker inspect --format '{{.State.ExitCode}}' "$name-serve")
[ "$code" -eq 143 ] || fail "serve ends with $code after SIGTERM, not 143"

echo "$image: good"
