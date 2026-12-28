"""在 macOS 上验证安装包：应用包结构、冻结引擎真实链路、启动与退出清理。"""
from __future__ import annotations

import argparse
import json
import os
import plistlib
import queue
import shutil
import subprocess
import sys
import threading
import time
from datetime import date
from pathlib import Path

from openpyxl import Workbook, load_workbook

sys.path.insert(0, str(Path(__file__).resolve().parent))
from resolve_app_version import resolve_version  # noqa: E402

ENGINE_RELATIVE = Path("Contents/Resources/resources/attendance-engine/attendance-engine")
EXECUTABLE_RELATIVE = Path("Contents/MacOS/attendance-desktop")
SETTINGS = {"standardMinutes": 480, "workdayStart": "09:00", "workdayEnd": "18:30",
            "lunchStart": "12:00", "lunchEnd": "13:30", "dateRules": []}


def make_report(path: Path, month: int, employee: str = "测试员工", account: str = "test-account") -> None:
    """创建匿名月报，保留企业微信实际列位置。"""
    workbook = Workbook()
    summary = workbook.active
    summary.title = "概况统计与打卡明细"
    detail = workbook.create_sheet("打卡详情")
    detail["A2"] = f"统计时间:{month:02d}-01 ～ {month:02d}-28 制表时间:2026-{month:02d}-28 18:30(UTC+8)"
    row = 5
    for day in range(1, 29):
        current = date(2026, month, day)
        summary.cell(day + 4, 1, current.strftime("%Y/%m/%d"))
        summary.cell(day + 4, 2, employee)
        summary.cell(day + 4, 3, account)
        if current.weekday() >= 5:
            continue
        for kind, stamp in [("上班", "09:00"), ("下班", "18:30")]:
            values = [current.strftime("%Y/%m/%d"), employee, account, None, None, None,
                      kind, None, stamp, "正常", "测试办公地点", None, None, None, "--"]
            for column, value in enumerate(values, 1):
                detail.cell(row, column, value)
            row += 1
    path.parent.mkdir(parents=True, exist_ok=True)
    workbook.save(path)
    workbook.close()


class Engine:
    """用真实 UTF-8 标准管道驱动应用包内的冻结引擎。"""

    def __init__(self, executable: Path, output: Path):
        self.started = time.perf_counter()
        env = dict(os.environ)
        env.pop("PYTHONUTF8", None)
        env.pop("PYTHONIOENCODING", None)
        env["ATTENDANCE_HOLIDAY_CACHE_DIR"] = str(output / "日历缓存")
        self.process = subprocess.Popen([str(executable), "serve"], stdin=subprocess.PIPE,
                                        stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=env)
        self.messages: queue.Queue = queue.Queue()
        self.errors: list[str] = []
        threading.Thread(target=self._read, daemon=True).start()
        threading.Thread(target=self._errors, daemon=True).start()
        ready = self.messages.get(timeout=60)
        assert ready["event"] == "ready", ready
        self.cold_start = time.perf_counter() - self.started

    def _read(self) -> None:
        """持续读取响应。"""
        for line in self.process.stdout:
            try:
                self.messages.put(json.loads(line.decode("utf-8")))
            except Exception as error:  # noqa: BLE001 - 记录原始行便于诊断
                self.messages.put({"success": False, "error": str(error)})

    def _errors(self) -> None:
        """排空错误管道，避免输出阻塞。"""
        for line in self.process.stderr:
            self.errors.append(line.decode("utf-8", errors="replace"))

    def request(self, payload: dict) -> tuple[dict, list[dict]]:
        """发送包含原生中文的 JSON，验证标准输入无需环境变量也正确解码。"""
        self.process.stdin.write((json.dumps(payload, ensure_ascii=False) + "\n").encode("utf-8"))
        self.process.stdin.flush()
        events: list[dict] = []
        while True:
            value = self.messages.get(timeout=120)
            if value.get("event") == "progress":
                events.append(value)
                continue
            assert value.get("success"), (value, self.errors[-10:])
            assert value.get("requestId") == payload["requestId"]
            return value, events

    def close(self) -> None:
        """关闭标准输入并等待进程正常结束。"""
        self.process.stdin.close()
        self.process.wait(timeout=15)
        assert self.process.returncode == 0


def check_bundle(app: Path, root: Path) -> dict:
    """校验应用包结构、版本、图标与签名。"""
    info = plistlib.loads((app / "Contents/Info.plist").read_bytes())
    version = resolve_version(Path(__file__).resolve().parent.parent)
    assert info["CFBundleShortVersionString"] == version, info["CFBundleShortVersionString"]
    icon_name = info.get("CFBundleIconFile", "")
    assert icon_name and (app / "Contents/Resources" / icon_name).is_file(), icon_name
    executable = app / EXECUTABLE_RELATIVE
    engine = app / ENGINE_RELATIVE
    assert executable.is_file() and os.access(executable, os.X_OK), executable
    assert engine.is_file() and os.access(engine, os.X_OK), engine
    verified = subprocess.run(["codesign", "--verify", "--deep", "--strict", "--verbose=2", str(app)],
                              capture_output=True, text=True)
    assert verified.returncode == 0, verified.stderr
    (root / "bundle.json").write_text(json.dumps({
        "version": version, "icon": icon_name, "identifier": info["CFBundleIdentifier"],
        "codesign": "ad-hoc verified",
    }, ensure_ascii=False), encoding="utf-8")
    return {"version": version, "icon": icon_name}


def verify_engine(engine_path: Path, root: Path) -> dict:
    """中文路径下的单人、多人与团队导出完整链路。"""
    single = [root / "中文路径 (测试)" / f"考勤_{month:02d}月.xlsx" for month in (1, 2)]
    for month, path in enumerate(single, 1):
        make_report(path, month)
    second = root / "中文路径 (测试)" / "考勤_03月_同事.xlsx"
    make_report(second, 3, employee="测试同事", account="colleague")

    engine = Engine(engine_path, root)
    try:
        report, _ = engine.request({
            "requestId": 1, "command": "calculate", "inputPaths": [str(path) for path in single],
            "outputRoot": str(root / "中文导出目录"), "settings": SETTINGS,
        })
        assert report["employee"]["name"] == "测试员工"
        assert len(report["sources"]) == 2
        output = Path(report["outputPath"])
        assert output.is_file() and "测试员工" in output.name
        workbook = load_workbook(output, read_only=True, data_only=True)
        assert workbook["月度汇总"]["B2"].value == "测试员工"
        workbook.close()

        batch, _ = engine.request({
            "requestId": 2, "command": "calculate",
            "inputPaths": [str(path) for path in [*single, second]],
            "outputRoot": str(root / "中文导出目录"), "settings": SETTINGS,
        })
        assert batch["multiEmployee"] is True and batch["employeeCount"] == 2
        team_output = Path(batch["outputPath"])
        assert team_output.is_file()
        workbook = load_workbook(team_output, read_only=True, data_only=True)
        assert {"团队汇总", "每日汇总", "餐补明细"} <= set(workbook.sheetnames)
        workbook.close()
    finally:
        engine.close()
    return {"singleSources": 2, "teamEmployees": 2, "coldStartSeconds": engine.cold_start}


def _process_ids(pattern: str) -> list[int]:
    """按命令行片段查找进程号。"""
    result = subprocess.run(["pgrep", "-f", pattern], capture_output=True, text=True)
    return [int(value) for value in result.stdout.split()]


def _window_titles(pid: int) -> list[str]:
    """读取进程窗口标题；无辅助功能权限时返回空列表。"""
    script = ('tell application "System Events" to tell (first process whose unix id is %d) '
              'to get name of windows' % pid)
    result = subprocess.run(["osascript", "-e", script], capture_output=True, text=True)
    if result.returncode != 0:
        return []
    return [value.strip() for value in result.stdout.split(",") if value.strip()]


def verify_application(app: Path, root: Path) -> dict:
    """启动安装后的应用，确认窗口与引擎子进程，退出后清理干净。"""
    executable = str(app / EXECUTABLE_RELATIVE)
    # 退出动作按 bundle id 执行，必须确认没有任何实例在运行，避免关闭用户窗口。
    existing = [pid for pid in _process_ids("attendance-desktop") if pid != os.getpid()]
    assert not existing, f"已有考勤统计实例在运行（{existing}），为避免关闭用户窗口已跳过启动验证"
    subprocess.run(["open", "-a", str(app)], check=True, capture_output=True)
    deadline = time.monotonic() + 60
    pids: list[int] = []
    while time.monotonic() < deadline:
        pids = [pid for pid in _process_ids(executable) if pid != os.getpid()]
        if pids:
            break
        time.sleep(0.5)
    assert pids, "安装后主程序未启动"
    main_pid = pids[0]

    engine_pids: list[int] = []
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        engine_pids = [pid for pid in _process_ids(str(app / ENGINE_RELATIVE)) if pid != main_pid]
        if engine_pids:
            break
        time.sleep(0.5)
    assert engine_pids, "应用未启动考勤计算引擎子进程"

    titles: list[str] = []
    deadline = time.monotonic() + 30
    while time.monotonic() < deadline and not titles:
        titles = _window_titles(main_pid)
        if not titles:
            time.sleep(1)
    window_check = "skipped" if not titles else "verified"

    quit_result = subprocess.run(["osascript", "-e", 'tell application id "com.attendance.tool" to quit'],
                                 capture_output=True, text=True)
    if quit_result.returncode != 0:
        os.kill(main_pid, 15)
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline and _process_ids(executable):
        time.sleep(0.5)
    assert not _process_ids(executable), "退出后主程序仍在运行"
    deadline = time.monotonic() + 20
    while time.monotonic() < deadline and _process_ids(str(app / ENGINE_RELATIVE)):
        time.sleep(0.5)
    assert not _process_ids(str(app / ENGINE_RELATIVE)), "退出后引擎子进程仍在运行"
    return {"mainPid": main_pid, "enginePids": engine_pids, "windowTitles": titles, "windowCheck": window_check}


def main() -> int:
    parser = argparse.ArgumentParser(description="验证 macOS 安装包")
    parser.add_argument("--app", required=True, type=Path, help="考勤统计.app 路径")
    parser.add_argument("--output", required=True, type=Path, help="验证产物输出目录")
    parser.add_argument("--skip-launch", action="store_true", help="只验证应用包与引擎，不启动图形界面")
    args = parser.parse_args()
    app = args.app.resolve()
    root = args.output.resolve()
    if root.exists():
        shutil.rmtree(root)
    root.mkdir(parents=True)

    checks: list[str] = []
    report: dict = {"app": str(app)}
    report["bundle"] = check_bundle(app, root)
    checks.append("应用包版本、图标、签名与内置引擎校验通过")
    report["engine"] = verify_engine(app / ENGINE_RELATIVE, root)
    checks.append("冻结引擎中文路径单人、多人与团队导出通过")
    if not args.skip_launch:
        report["application"] = verify_application(app, root)
        checks.append("安装后应用启动、引擎子进程与退出清理通过")
    report["checks"] = checks
    (root / "macos-validation.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
