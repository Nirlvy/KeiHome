#!/usr/bin/env bash
# Retry only the Maven dependency rate limit seen on GitHub-hosted runners.
# Do not retry or suppress ordinary compilation, lint, or test failures.
set -uo pipefail
log=$(mktemp) || exit 1
trap 'rm -f "$log"' EXIT

for attempt in 1 2 3; do
  ./gradlew "$@" 2>&1 | tee "$log"
  status=${PIPESTATUS[0]}
  if (( status == 0 )); then
    exit 0
  fi
  if (( attempt == 3 )) || ! grep -q 'Received status code 429 from server: Too Many Requests' "$log"; then
    exit "$status"
  fi
  echo "Dependency download was rate limited; retrying Gradle (attempt $((attempt + 1))/3)."
  sleep "$((attempt * 30))"
done
