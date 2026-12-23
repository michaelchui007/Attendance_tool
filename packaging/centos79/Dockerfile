# CentOS 7.9 已停止维护；固定归档源，构建面向 glibc 2.17 的计算引擎。
ARG BASE_IMAGE=centos:7.9.2009
FROM ${BASE_IMAGE} AS build
ARG PYTHON_VERSION=3.11.11
ARG OPENSSL_VERSION=1.1.1w
ARG APP_VERSION=0.4.1
SHELL ["/bin/bash", "-lc"]
RUN sed -i \
      -e 's|^mirrorlist=|#mirrorlist=|g' \
      -e 's|^#baseurl=http://mirror.centos.org/centos/$releasever|baseurl=https://vault.centos.org/7.9.2009|g' \
      /etc/yum.repos.d/CentOS-Base.repo \
    && yum -q clean all \
    && yum -q -y install \
       gcc make curl curl-devel openssl-devel zlib-devel bzip2-devel \
       readline-devel sqlite-devel xz-devel libffi-devel tar gzip which perl \
    && yum -q clean all
WORKDIR /usr/local/src
COPY packaging/centos79/wheelhouse /wheelhouse
RUN curl --fail --location --retry 3 \
      "https://www.python.org/ftp/python/${PYTHON_VERSION}/Python-${PYTHON_VERSION}.tgz" \
      --output Python.tgz \
    && tar -xzf Python.tgz \
    && curl --fail --location --retry 3 \
      "https://github.com/openssl/openssl/releases/download/OpenSSL_1_1_1w/openssl-${OPENSSL_VERSION}.tar.gz" \
      --output OpenSSL.tgz \
    && tar -xzf OpenSSL.tgz \
    && cd "openssl-${OPENSSL_VERSION}" \
    && ./config --prefix=/opt/openssl --openssldir=/opt/openssl/ssl shared zlib \
    && make -j2 \
    && make install_sw \
    && cd "/usr/local/src/Python-${PYTHON_VERSION}" \
    && ./configure --prefix=/opt/python --enable-shared \
       --with-openssl=/opt/openssl --with-openssl-rpath=auto \
       LDFLAGS='-Wl,-rpath,/opt/python/lib' \
    && make -j2 \
    && make install \
    && /opt/python/bin/python3 -c 'import ssl; print(ssl.OPENSSL_VERSION)' \
    && /opt/python/bin/python3 -m pip install --no-index --find-links=/wheelhouse setuptools wheel
WORKDIR /workspace
COPY pyproject.toml README.md ./
COPY attendance_engine ./attendance_engine
COPY scripts/sidecar_entry.py ./scripts/sidecar_entry.py
COPY scripts/resolve_app_version.py ./scripts/resolve_app_version.py
COPY apps/desktop/package.json ./apps/desktop/package.json
COPY apps/desktop/src-tauri/Cargo.toml ./apps/desktop/src-tauri/Cargo.toml
COPY apps/desktop/src-tauri/Cargo.lock ./apps/desktop/src-tauri/Cargo.lock
COPY apps/desktop/src-tauri/tauri.conf.json ./apps/desktop/src-tauri/tauri.conf.json
COPY tests ./tests
RUN /opt/python/bin/python3 -m pip install --no-index --find-links=/wheelhouse --no-build-isolation -e '.[dev]' \
    && /opt/python/bin/python3 -m pytest \
    && /opt/python/bin/python3 -m PyInstaller \
       --noconfirm --clean --onedir --name attendance-engine \
       --paths /workspace --distpath /dist --workpath /tmp/pyinstaller \
       --specpath /tmp scripts/sidecar_entry.py \
    && /opt/python/bin/python3 - <<'PY'
from datetime import date
from pathlib import Path
from openpyxl import Workbook, load_workbook
path = Path('/tmp/匿名考勤.xlsx')
wb = Workbook()
summary = wb.active
summary.title = '概况统计与打卡明细'
detail = wb.create_sheet('打卡详情')
detail['A2'] = '统计时间:12-08 ～ 12-08 制表时间:2026-12-23'
for row, (kind, stamp) in enumerate((('上班', '09:30'), ('下班', '18:00')), 5):
    values = ['2026/12/08', '测试员工', 'tester', None, None, None,
              kind, None, stamp, '正常', '测试地点']
    for column, value in enumerate(values, 1):
        detail.cell(row, column, value)
summary.append([])
summary.append(['2026/12/08', '测试员工', 'tester'] + [None] * 10 + ['--'])
wb.save(path)
wb.close()
other = load_workbook(path)
for sheet in other.worksheets:
    for row in sheet.iter_rows():
        if isinstance(row[0].value, str) and row[0].value.startswith('2026/'):
            row[1].value = '测试员工乙'
            row[2].value = 'tester-b'
other.save('/tmp/employee-b.xlsx')
other.close()
PY
RUN /opt/python/bin/python3 - <<'PY'
from attendance_engine.cli import _employee_groups
paths = ['/tmp/匿名考勤.xlsx', '/tmp/employee-b.xlsx']
groups = _employee_groups(paths)
assert set(groups) == {('测试员工', 'tester'), ('测试员工乙', 'tester-b')}, groups
PY

FROM ${BASE_IMAGE} AS smoke
SHELL ["/bin/bash", "-lc"]
COPY --from=build /dist/attendance-engine /opt/attendance-engine
COPY --from=build /tmp/匿名考勤.xlsx /tmp/匿名考勤.xlsx
COPY --from=build /tmp/匿名考勤.xlsx /tmp/employee-a.xlsx
COPY --from=build /tmp/employee-b.xlsx /tmp/employee-b.xlsx
# 系统没有 Python 和自建 OpenSSL 时先运行，防止测试被开发环境掩盖。
RUN ! ldd /opt/attendance-engine/attendance-engine | grep 'not found' \
    && /opt/attendance-engine/attendance-engine --help \
    && /opt/attendance-engine/attendance-engine calculate \
       --input /tmp/匿名考勤.xlsx --export-root /tmp/导出 \
       --json-output /tmp/结果.json --lunch-start 12:00 --lunch-end 13:00 \
    && /opt/attendance-engine/attendance-engine calculate \
       --input /tmp/employee-a.xlsx /tmp/employee-b.xlsx --export-root /tmp/团队导出 \
       --json-output /tmp/团队.json --lunch-start 12:00 --lunch-end 13:00
COPY --from=build /opt/python /opt/python
RUN /opt/python/bin/python3 - <<'PY'
import json
from pathlib import Path
from openpyxl import load_workbook
payload = json.loads(Path('/tmp/结果.json').read_text(encoding='utf-8'))
day = payload['days'][0]
assert payload['success'] is True
assert day['actualEffectiveMinutes'] == 450, day
assert day['netExtraMinutes'] == -30, day
output = Path(payload['outputPath'])
assert output.is_file(), output
team = json.loads(Path('/tmp/团队.json').read_text(encoding='utf-8'))
assert team.get('multiEmployee') is True and team['employeeCount'] == 2, team
assert Path(team['outputPath']).is_file(), team['outputPath']
wb = load_workbook(output, read_only=True, data_only=True)
assert wb['每日明细']['L2'].value == 7.5
assert wb['每日明细']['O2'].value == -0.5
wb.close()
print('CentOS 7.9 x86_64 冻结引擎、中文路径、计算与导出验证通过')
PY

FROM ${BASE_IMAGE} AS package
ARG APP_VERSION=0.4.1
COPY --from=build /dist/attendance-engine /opt/attendance-engine
COPY packaging/centos79/README.txt /tmp/README.txt
RUN mkdir -p "/package/AttendanceTool_${APP_VERSION}_centos79_x86_64_cli" \
    && cp -a /opt/attendance-engine/. "/package/AttendanceTool_${APP_VERSION}_centos79_x86_64_cli/" \
    && cp /tmp/README.txt "/package/AttendanceTool_${APP_VERSION}_centos79_x86_64_cli/README.txt" \
    && cd /package \
    && tar -czf "/AttendanceTool_${APP_VERSION}_centos79_x86_64_cli.tar.gz" \
       "AttendanceTool_${APP_VERSION}_centos79_x86_64_cli"
FROM scratch AS artifact
ARG APP_VERSION=0.4.1
COPY --from=package "/AttendanceTool_${APP_VERSION}_centos79_x86_64_cli.tar.gz" /
