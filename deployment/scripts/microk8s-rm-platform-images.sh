#!/usr/bin/env sh
# Remove cached MicroK8s (containerd) images for all app services under services/.
# Matches Helm values: docker.io/dockerprogram/mini-ride-share-platform:<name>-<commit sha>
#
# Usage: ./microk8s-rm-platform-images.sh
# Requires: microk8s (and permission to run `microk8s ctr`; use sudo if your cluster does).

set -eu

# --- edit if your registry/repo/tag scheme changes ---
IMAGE_REPO="${IMAGE_REPO:-docker.io/dockerprogram/mini-ride-share-platform}"

# Directory names under services/ (must match Helm image tags: <name>-<commit sha>)
SERVICES="admin-service auth-service charging-service dispatch-engine driver-service fake-gateway location-tracker payment-service rider-service"

for name in $SERVICES; do
  echo "=== ${name} ==="
  microk8s ctr images ls -q | grep -F "${IMAGE_REPO}:${name}-" | while read -r image; do
    microk8s ctr images rm "$image" || echo "rm failed: ${image}"
  done
done

echo "Done."
