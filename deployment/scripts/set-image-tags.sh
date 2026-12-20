#!/usr/bin/env bash
# Point Helm charts at the images built from a commit. Argo CD rolls them out once this is on main
# and the app is refreshed.
#
# Usage: ./set-image-tags.sh <full commit sha> <service>...
# Example: ./set-image-tags.sh "$(git rev-parse HEAD)" rider-service dispatch-engine

set -euo pipefail

CHARTS_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../helm-charts" && pwd)"

if [[ $# -lt 2 || ! "$1" =~ ^[0-9a-f]{40}$ ]]; then
  echo "Usage: $(basename "$0") <full commit sha> <service>..." >&2
  exit 1
fi
sha="$1"
shift

for service in "$@"; do
  values="${CHARTS_DIR}/${service}/values.yaml"
  # Charts are named after their image tags: <service>-<commit sha>
  if ! grep -qE "^  tag: ${service}-" "$values"; then
    echo "Error: no '${service}-...' image tag in ${values}" >&2
    exit 1
  fi
  tmp="$(mktemp)"
  sed -E "s/^(  tag: ${service}-).*/\1${sha}/" "$values" > "$tmp"
  cat "$tmp" > "$values"
  rm -f "$tmp"
  echo "${service}: ${sha}"
done
