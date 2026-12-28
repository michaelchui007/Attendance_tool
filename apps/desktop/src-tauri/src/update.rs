//! GitHub Release 检查、校验下载与桌面安装。
use semver::Version;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::path::{Path, PathBuf};
use std::process::Command;
use std::time::{Duration, SystemTime, UNIX_EPOCH};
use tauri::{AppHandle, Emitter, Manager};

const REPOSITORY: &str = "michaelchui007/Attendance_tool";
const LATEST_API: &str = "https://api.github.com/repos/michaelchui007/Attendance_tool/releases/latest";
const RELEASE_PAGE: &str = "https://github.com/michaelchui007/Attendance_tool/releases/latest";
const MAX_NOTES_CHARS: usize = 12_000;

#[derive(Debug, Deserialize)]
struct GithubRelease {
    tag_name: String,
    #[serde(default)]
    body: String,
    draft: bool,
    prerelease: bool,
    assets: Vec<GithubAsset>,
}

#[derive(Debug, Deserialize)]
struct GithubAsset {
    name: String,
    browser_download_url: String,
    #[serde(default)]
    digest: Option<String>,
    #[serde(default)]
    size: u64,
}

#[derive(Debug, Clone, Serialize)]
#[serde(tag = "status", rename_all = "camelCase", rename_all_fields = "camelCase")]
pub enum UpdateCheckResult {
    UpToDate { current_version: String, latest_version: String },
    Available {
        current_version: String,
        latest_version: String,
        release_url: String,
        release_notes: String,
        asset_name: String,
        asset_size: u64,
    },
}

#[derive(Debug)]
struct SelectedRelease {
    version: Version,
    release_url: String,
    notes: String,
    asset: GithubAsset,
}

fn current_version() -> Result<Version, String> {
    Version::parse(env!("CARGO_PKG_VERSION")).map_err(|error| format!("当前版本号无效：{error}"))
}

fn release_version(tag: &str) -> Result<Version, String> {
    Version::parse(tag.trim().trim_start_matches(['v', 'V']))
        .map_err(|error| format!("Release 版本号无效：{error}"))
}

fn expected_asset_name(version: &Version, platform: &str) -> Result<String, String> {
    match platform {
        "windows" => Ok(format!("AttendanceTool_{version}_windows_x64_setup.exe")),
        "macos" => Ok(format!("AttendanceTool_{version}_macos_arm64_unsigned.dmg")),
        _ => Err("当前系统不支持桌面自动更新，请使用 Release 下载页。".into()),
    }
}

fn select_release(release: GithubRelease, current: &Version, platform: &str) -> Result<Option<SelectedRelease>, String> {
    if release.draft || release.prerelease { return Ok(None); }
    let version = release_version(&release.tag_name)?;
    if !version.pre.is_empty() || &version <= current { return Ok(None); }
    let asset_name = expected_asset_name(&version, platform)?;
    let expected_url = format!("https://github.com/{REPOSITORY}/releases/download/{}/{}", release.tag_name, asset_name);
    let asset = release.assets.into_iter()
        .find(|asset| asset.name == asset_name && asset.browser_download_url == expected_url)
        .ok_or_else(|| format!("新版 v{version} 缺少适用于当前系统的安装包。"))?;
    let release_url = format!("https://github.com/{REPOSITORY}/releases/tag/{}", release.tag_name);
    let notes = release.body.chars().take(MAX_NOTES_CHARS).collect();
    Ok(Some(SelectedRelease { version, release_url, notes, asset }))
}

fn api_url() -> String {
    std::env::var("ATTENDANCE_UPDATE_API_URL").unwrap_or_else(|_| LATEST_API.into())
}

fn http_client(timeout: Duration) -> Result<reqwest::Client, String> {
    reqwest::Client::builder()
        .user_agent(format!("AttendanceTool/{}", env!("CARGO_PKG_VERSION")))
        .timeout(timeout)
        .https_only(api_url().starts_with("https://"))
        .build()
        .map_err(|error| format!("无法初始化更新检查：{error}"))
}

async fn fetch_release(client: &reqwest::Client) -> Result<GithubRelease, String> {
    client.get(api_url()).send().await
        .map_err(|error| format!("无法连接 GitHub 检查更新：{error}"))?
        .error_for_status().map_err(|error| format!("GitHub 更新接口返回错误：{error}"))?
        .json::<GithubRelease>().await
        .map_err(|error| format!("无法解析 GitHub 更新信息：{error}"))
}

async fn newer_release(client: &reqwest::Client) -> Result<Option<SelectedRelease>, String> {
    let platform = if cfg!(target_os = "windows") { "windows" } else if cfg!(target_os = "macos") { "macos" } else { "other" };
    select_release(fetch_release(client).await?, &current_version()?, platform)
}

#[tauri::command]
pub async fn check_for_update() -> Result<UpdateCheckResult, String> {
    let client = http_client(Duration::from_secs(20))?;
    let current = current_version()?;
    match newer_release(&client).await? {
        Some(release) => Ok(UpdateCheckResult::Available {
            current_version: current.to_string(),
            latest_version: release.version.to_string(),
            release_url: release.release_url,
            release_notes: release.notes,
            asset_name: release.asset.name,
            asset_size: release.asset.size,
        }),
        None => Ok(UpdateCheckResult::UpToDate {
            current_version: current.to_string(),
            latest_version: current.to_string(),
        }),
    }
}

fn checksum_for_asset(checksums: &str, asset_name: &str) -> Result<String, String> {
    for line in checksums.lines() {
        let mut fields = line.split_whitespace();
        let Some(digest) = fields.next() else { continue };
        let Some(name) = fields.next() else { continue };
        if name == asset_name && digest.len() == 64 && digest.bytes().all(|byte| byte.is_ascii_hexdigit()) {
            return Ok(digest.to_ascii_lowercase());
        }
    }
    Err("发布页的 SHA256SUMS.txt 中没有当前安装包的校验值。".into())
}

fn verify_asset_bytes(bytes: &[u8], release: &SelectedRelease, checksums: &str) -> Result<String, String> {
    if release.asset.size > 0 && release.asset.size != bytes.len() as u64 {
        return Err("下载文件大小与 Release 记录不一致，请重新下载。".into());
    }
    let expected = checksum_for_asset(checksums, &release.asset.name)?;
    let actual = format!("{:x}", Sha256::digest(bytes));
    if actual != expected { return Err("安装包 SHA-256 校验失败，已阻止安装。".into()); }
    if let Some(api_digest) = release.asset.digest.as_deref().and_then(|value| value.strip_prefix("sha256:")) {
        if !api_digest.eq_ignore_ascii_case(&actual) { return Err("安装包与 GitHub 资产摘要不一致，已阻止安装。".into()); }
    }
    Ok(actual)
}

async fn download_verified_update(app: &AppHandle, expected_version: &str) -> Result<(PathBuf, SelectedRelease), String> {
    let client = http_client(Duration::from_secs(120))?;
    let release = newer_release(&client).await?.ok_or("当前已经是最新版本，无需更新。")?;
    if release.version.to_string() != expected_version {
        return Err("GitHub Release 已发生变化，请重新检查更新后再安装。".into());
    }
    let _ = app.emit("update-progress", serde_json::json!({"stage": "downloading", "message": "正在下载并校验安装包…"}));
    let checksums_url = format!("https://github.com/{REPOSITORY}/releases/download/v{}/SHA256SUMS.txt", release.version);
    let checksums = client.get(checksums_url).send().await
        .map_err(|error| format!("下载校验文件失败：{error}"))?
        .error_for_status().map_err(|error| format!("校验文件下载失败：{error}"))?
        .text().await.map_err(|error| format!("无法读取校验文件：{error}"))?;
    let bytes = client.get(&release.asset.browser_download_url).send().await
        .map_err(|error| format!("下载安装包失败：{error}"))?
        .error_for_status().map_err(|error| format!("安装包下载失败：{error}"))?
        .bytes().await.map_err(|error| format!("安装包内容读取失败：{error}"))?;
    verify_asset_bytes(&bytes, &release, &checksums)?;
    let unique = SystemTime::now().duration_since(UNIX_EPOCH).map_err(|_| "系统时间无效")?.as_nanos();
    let directory = app.path().app_cache_dir().map_err(|error| format!("无法定位更新缓存目录：{error}"))?
        .join("updates").join(format!("v{}-{}", release.version, unique));
    std::fs::create_dir_all(&directory).map_err(|error| format!("无法创建更新缓存目录：{error}"))?;
    let partial = directory.join(release.asset.name.clone() + ".download");
    let destination = directory.join(&release.asset.name);
    std::fs::write(&partial, &bytes).map_err(|error| format!("无法保存安装包：{error}"))?;
    std::fs::rename(&partial, &destination).map_err(|error| format!("无法完成安装包保存：{error}"))?;
    Ok((destination, release))
}

#[cfg(target_os = "windows")]
fn launch_installer(app: AppHandle, installer: &Path, _release: &SelectedRelease) -> Result<(), String> {
    Command::new(installer).spawn().map_err(|error| format!("无法启动 Windows 安装程序：{error}"))?;
    app.exit(0);
    Ok(())
}

#[cfg(target_os = "macos")]
fn current_app_bundle() -> Result<PathBuf, String> {
    let executable = std::env::current_exe().map_err(|error| format!("无法定位当前应用：{error}"))?;
    let bundle = executable.ancestors().nth(3).ok_or("无法定位当前 macOS 应用包。")?;
    if bundle.extension().and_then(|value| value.to_str()) != Some("app") || !bundle.is_dir() {
        return Err("当前不是安装后的 macOS 应用，请使用 Release 下载页更新。".into());
    }
    Ok(bundle.to_path_buf())
}

#[cfg(target_os = "macos")]
fn launch_installer(app: AppHandle, installer: &Path, release: &SelectedRelease) -> Result<(), String> {
    let bundle = current_app_bundle()?;
    let parent = bundle.parent().ok_or("无法定位应用安装目录。")?;
    let update_dir = installer.parent().ok_or("无法定位更新文件目录。")?;
    let mount_dir = update_dir.join("mounted-image");
    let script_path = update_dir.join("install-update.sh");
    let log_path = update_dir.join("install-update.log");
    let operation_id = update_dir.file_name().and_then(|value| value.to_str()).ok_or("无法生成更新操作编号。")?;
    let new_bundle = parent.join(format!(".attendance-new-{operation_id}.app"));
    let backup_bundle = parent.join(format!(".attendance-backup-{operation_id}.app"));
    let script = r#"#!/bin/bash
set -euo pipefail
app_pid="$1"
image="$2"
mount_point="$3"
source_root="$4"
target_app="$5"
new_app="$6"
backup_app="$7"
release_url="$8"
cleanup_failed() {
  if [[ -d "$backup_app" && ! -d "$target_app" ]]; then mv "$backup_app" "$target_app" || true; fi
  hdiutil detach "$mount_point" >/dev/null 2>&1 || true
  open "$release_url"
}
trap cleanup_failed ERR
for ((attempt=0; attempt<60; attempt++)); do
  if ! kill -0 "$app_pid" 2>/dev/null; then break; fi
  if ((attempt == 59)); then exit 1; fi
  sleep 1
done
mkdir -p "$mount_point"
hdiutil attach -nobrowse -readonly -mountpoint "$mount_point" "$image"
source_app="$(find "$source_root" -maxdepth 1 -name '*.app' -print -quit)"
if [[ -z "$source_app" ]]; then exit 1; fi
ditto "$source_app" "$new_app"
codesign --verify --deep --strict "$new_app"
mv "$target_app" "$backup_app"
mv "$new_app" "$target_app"
open "$target_app"
hdiutil detach "$mount_point"
rm -rf -- "$backup_app"
trap - ERR
"#;
    std::fs::write(&script_path, script).map_err(|error| format!("无法准备 macOS 更新程序：{error}"))?;
    let log = std::fs::File::create(&log_path).map_err(|error| format!("无法创建更新日志：{error}"))?;
    let stderr = log.try_clone().map_err(|error| format!("无法准备更新日志：{error}"))?;
    Command::new("/bin/bash")
        .arg(&script_path)
        .arg(std::process::id().to_string())
        .arg(installer)
        .arg(&mount_dir)
        .arg(&mount_dir)
        .arg(&bundle)
        .arg(&new_bundle)
        .arg(&backup_bundle)
        .arg(&release.release_url)
        .stdout(log).stderr(stderr)
        .spawn().map_err(|error| format!("无法启动 macOS 更新程序：{error}"))?;
    app.exit(0);
    Ok(())
}

#[cfg(not(any(target_os = "windows", target_os = "macos")))]
fn launch_installer(_app: AppHandle, _installer: &Path, _release: &SelectedRelease) -> Result<(), String> {
    Err("当前系统不支持自动安装，请使用 Release 下载页。".into())
}

#[tauri::command]
pub async fn download_and_install_update(app: AppHandle, expected_version: String) -> Result<(), String> {
    let (installer, release) = download_verified_update(&app, &expected_version).await?;
    let _ = app.emit("update-progress", serde_json::json!({"stage": "installing", "message": "校验通过，正在启动安装…"}));
    launch_installer(app, &installer, &release)
}

#[tauri::command]
#[allow(deprecated)] // 沿用现有 shell 插件打开固定项目地址，避免为单个 URL 引入额外插件。
pub fn open_update_release(app: AppHandle) -> Result<(), String> {
    tauri_plugin_shell::ShellExt::shell(&app).open(RELEASE_PAGE, None)
        .map_err(|error| format!("无法打开 Release 下载页：{error}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn release(tag: &str, prerelease: bool) -> GithubRelease {
        let version = tag.trim_start_matches('v');
        let asset = |name: String| GithubAsset {
            browser_download_url: format!("https://github.com/{REPOSITORY}/releases/download/{tag}/{name}"),
            name, digest: None, size: 3,
        };
        GithubRelease {
            tag_name: tag.into(), body: "更新说明".into(), draft: false, prerelease,
            assets: vec![
                asset(format!("AttendanceTool_{version}_windows_x64_setup.exe")),
                asset(format!("AttendanceTool_{version}_macos_arm64_unsigned.dmg")),
            ],
        }
    }

    #[test]
    fn release_selection_compares_versions_and_platform_assets() {
        let current = Version::parse("0.4.2").unwrap();
        let selected = select_release(release("v0.4.3", false), &current, "windows").unwrap().unwrap();
        assert_eq!(selected.asset.name, "AttendanceTool_0.4.3_windows_x64_setup.exe");
        let selected = select_release(release("v0.4.3", false), &current, "macos").unwrap().unwrap();
        assert_eq!(selected.asset.name, "AttendanceTool_0.4.3_macos_arm64_unsigned.dmg");
        assert!(select_release(release("v0.4.2", false), &current, "windows").unwrap().is_none());
        assert!(select_release(release("v0.5.0", true), &current, "windows").unwrap().is_none());
        assert!(select_release(release("v0.5.0-beta.1", false), &current, "windows").unwrap().is_none());
    }

    #[test]
    fn release_selection_rejects_missing_or_untrusted_asset() {
        let current = Version::parse("0.4.2").unwrap();
        assert!(select_release(release("v0.4.3", false), &current, "other").is_err());
        let mut value = release("v0.4.3", false);
        value.assets[0].browser_download_url = "https://example.com/update.exe".into();
        assert!(select_release(value, &current, "windows").is_err());
    }

    #[test]
    fn update_result_uses_frontend_camel_case_fields() {
        let result = UpdateCheckResult::Available {
            current_version: "0.4.2".into(), latest_version: "0.4.3".into(),
            release_url: "https://github.com/release".into(), release_notes: "说明".into(),
            asset_name: "AttendanceTool_0.4.3_windows_x64_setup.exe".into(), asset_size: 3,
        };
        let payload = serde_json::to_value(result).unwrap();
        assert_eq!(payload["status"], "available");
        assert_eq!(payload["currentVersion"], "0.4.2");
        assert_eq!(payload["latestVersion"], "0.4.3");
        assert!(payload.get("latest_version").is_none());
    }

    #[test]
    fn checksum_verification_requires_exact_asset_and_digest() {
        let current = Version::parse("0.4.2").unwrap();
        let selected = select_release(release("v0.4.3", false), &current, "windows").unwrap().unwrap();
        let digest = format!("{:x}", Sha256::digest(b"abc"));
        let checksums = format!("{digest}  AttendanceTool_0.4.3_windows_x64_setup.exe\n");
        assert_eq!(verify_asset_bytes(b"abc", &selected, &checksums).unwrap(), digest);
        assert!(verify_asset_bytes(b"abd", &selected, &checksums).is_err());
        assert!(checksum_for_asset("", &selected.asset.name).is_err());
    }
}
