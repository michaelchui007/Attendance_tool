#!/usr/bin/env bash
# 下载供 CentOS 构建阶段离线安装的 x86_64 / CPython 3.11 依赖。
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEST="${ROOT}/packaging/centos79/wheelhouse"
rm -rf "${DEST}"
python3 -m pip download \
  --dest "${DEST}" \
  --platform manylinux2014_x86_64 \
  --python-version 311 \
  --implementation cp \
  --abi cp311 \
  --only-binary=:all: \
  'openpyxl>=3.1,<4' \
  'chinese-calendar>=1.11,<2' \
  'pyinstaller>=6.21,<7' \
  'pytest>=9,<10' \
  'setuptools>=75' \
  wheel
