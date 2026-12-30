from pathlib import Path
import shutil

import pytest

from scripts import resolve_app_version

ROOT = Path(__file__).resolve().parents[1]


def test_project_versions_are_consistent():
    versions = resolve_app_version.read_versions(ROOT)

    if (ROOT / "apps/android/app/build.gradle.kts").is_file():
        assert "apps/android/app/build.gradle.kts" in versions
    unique_versions = set(versions.values())
    assert len(unique_versions) == 1
    assert resolve_app_version.resolve_version(ROOT) == unique_versions.pop()


def test_version_resolver_rejects_mismatched_versions(monkeypatch):
    monkeypatch.setattr(
        resolve_app_version,
        "read_versions",
        lambda _root: {"package.json": "0.2.0", "Cargo.toml": "0.2.1"},
    )

    with pytest.raises(ValueError, match="版本号不一致"):
        resolve_app_version.resolve_version(ROOT)


def test_version_resolver_allows_centos_workspace_without_android(tmp_path):
    for relative in [
        "apps/desktop/package.json",
        "apps/desktop/src-tauri/tauri.conf.json",
        "apps/desktop/src-tauri/Cargo.toml",
        "pyproject.toml",
        "attendance_engine/__init__.py",
    ]:
        destination = tmp_path / relative
        destination.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(ROOT / relative, destination)

    versions = resolve_app_version.read_versions(tmp_path)

    assert "apps/android/app/build.gradle.kts" not in versions
    assert resolve_app_version.resolve_version(tmp_path) == "0.5.2"
