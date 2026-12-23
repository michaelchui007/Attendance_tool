#!/usr/bin/env bash
# 在 CentOS 7.9 容器内构建并验证 Linux x86_64 冻结计算引擎。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="$(python3 "${ROOT}/scripts/resolve_app_version.py")"
PLATFORM="${PLATFORM:-linux/amd64}"
BASE_IMAGE="${BASE_IMAGE:-centos:7.9.2009}"
TAG="attendance-tool-centos79:${VERSION}"

if [[ "${PREPARE_WHEELS:-1}" == "1" ]]; then
  "${ROOT}/scripts/prepare_centos79_wheels.sh"
fi

docker build \
  --platform "${PLATFORM}" \
  --build-arg "BASE_IMAGE=${BASE_IMAGE}" \
  --build-arg "APP_VERSION=${VERSION}" \
  --target smoke \
  --tag "${TAG}-smoke" \
  --file "${ROOT}/packaging/centos79/Dockerfile" \
  "${ROOT}"

docker build \
  --platform "${PLATFORM}" \
  --build-arg "BASE_IMAGE=${BASE_IMAGE}" \
  --build-arg "APP_VERSION=${VERSION}" \
  --target artifact \
  --tag "${TAG}" \
  --file "${ROOT}/packaging/centos79/Dockerfile" \
  "${ROOT}"

mkdir -p "${ROOT}/release"
CONTAINER="$(docker create --platform "${PLATFORM}" "${TAG}" /bin/true)"
trap 'docker rm -f "${CONTAINER}" >/dev/null 2>&1 || true' EXIT
docker cp "${CONTAINER}:/AttendanceTool_${VERSION}_centos79_x86_64_cli.tar.gz" "${ROOT}/release/"
printf '%s\n' "${ROOT}/release/AttendanceTool_${VERSION}_centos79_x86_64_cli.tar.gz"
