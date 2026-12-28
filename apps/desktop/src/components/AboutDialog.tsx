import { useEffect, useReducer, useRef } from 'react';
import { invoke, isTauri } from '@tauri-apps/api/core';
import { formatAssetSize, initialUpdateState, updateReducer, type UpdateCheckResult } from '../update';

const RELEASE_PAGE = 'https://github.com/michaelchui007/Attendance_tool/releases/latest';

/** 展示公开信息，并提供检查、下载和安装更新入口。 */
export default function AboutDialog({ version, author, onClose }: { version: string; author: string; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [update, dispatch] = useReducer(updateReducer, initialUpdateState);
  useEffect(() => { dialog.current?.showModal(); return () => dialog.current?.close(); }, []);

  async function checkUpdate() {
    dispatch({ type: 'checkStart' });
    try {
      if (!isTauri()) throw new Error('浏览器预览不提供安装更新，请前往 Release 下载页。');
      const result = await invoke<UpdateCheckResult>('check_for_update');
      if (!result?.currentVersion || !result.latestVersion || !['upToDate', 'available'].includes(result.status)) {
        throw new Error('更新接口返回的信息不完整，请重试。');
      }
      dispatch({ type: 'checkSuccess', result });
    } catch (reason) {
      dispatch({ type: 'checkError', message: String(reason) });
    }
  }

  async function installUpdate() {
    dispatch({ type: 'installStart' });
    try {
      await invoke('download_and_install_update', { expectedVersion: update.result?.latestVersion });
      dispatch({ type: 'installReady' });
    } catch (reason) {
      dispatch({ type: 'installError', message: String(reason) });
    }
  }

  async function openRelease() {
    if (isTauri()) {
      try { await invoke('open_update_release'); return; } catch { /* 使用系统浏览器回退。 */ }
    }
    window.open(RELEASE_PAGE, '_blank', 'noopener,noreferrer');
  }

  const busy = update.phase === 'checking' || update.phase === 'downloading';
  return <dialog ref={dialog} className="about-dialog" aria-labelledby="about-title" onCancel={onClose}>
    <h2 id="about-title">关于考勤统计</h2>
    <p>版本：{version || '开发版'}</p>
    <p>作者：<strong>{author || '作者信息暂不可用'}</strong></p>
    <p>考勤资料在本机处理，原始记录与人工修订可追溯。</p>
    <section className="update-section" aria-label="软件更新">
      <div className="update-heading"><h3>软件更新</h3><button className="secondary-button" onClick={checkUpdate} disabled={busy}>{update.phase === 'checking' ? '正在检查…' : '检查更新'}</button></div>
      {update.phase === 'idle' && <p className="muted">检查 GitHub 上是否有更新的正式版本。</p>}
      {update.message && <p className={update.phase === 'error' ? 'update-error' : 'update-status'} role={update.phase === 'error' ? 'alert' : 'status'}>{update.message}</p>}
      {update.phase === 'upToDate' && <p className="update-success" role="status">当前已是最新版本，无需更新。</p>}
      {update.result?.status === 'available' && <div className="update-available">
        <strong>发现新版本 v{update.result.latestVersion}</strong>
        <p>当前版本 v{update.result.currentVersion} · {update.result.assetName}{formatAssetSize(update.result.assetSize) && ` · ${formatAssetSize(update.result.assetSize)}`}</p>
        {update.result.releaseNotes && <details><summary>查看发布说明</summary><pre>{update.result.releaseNotes}</pre></details>}
        <button className="primary-button" onClick={installUpdate} disabled={busy || update.phase === 'installing'}>{update.phase === 'downloading' ? '正在下载…' : '一键更新'}</button>
      </div>}
      <button className="text-button release-link" onClick={openRelease}>打开 Release 下载页</button>
    </section>
    <div className="dialog-actions"><button className="primary-button" onClick={onClose}>关闭</button></div>
  </dialog>;
}
