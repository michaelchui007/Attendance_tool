/** 更新检查结果与 GitHub Release 资产摘要。 */
export interface UpdateCheckResult {
  status: 'upToDate' | 'available';
  currentVersion: string;
  latestVersion: string;
  releaseUrl?: string;
  releaseNotes?: string;
  assetName?: string;
  assetSize?: number;
}

export type UpdatePhase = 'idle' | 'checking' | 'upToDate' | 'available' | 'downloading' | 'installing' | 'error';

export interface UpdateState {
  phase: UpdatePhase;
  result: UpdateCheckResult | null;
  message: string;
}

export const initialUpdateState: UpdateState = { phase: 'idle', result: null, message: '' };

export type UpdateAction =
  | { type: 'checkStart' }
  | { type: 'checkSuccess'; result: UpdateCheckResult }
  | { type: 'checkError'; message: string }
  | { type: 'installStart' }
  | { type: 'installReady' }
  | { type: 'installError'; message: string };

/** 用明确状态迁移避免重复点击和失败后的陈旧提示。 */
export function updateReducer(state: UpdateState, action: UpdateAction): UpdateState {
  switch (action.type) {
    case 'checkStart': return { phase: 'checking', result: null, message: '正在检查 GitHub 正式版本…' };
    case 'checkSuccess': return { phase: action.result.status, result: action.result, message: '' };
    case 'checkError': return { phase: 'error', result: null, message: action.message };
    case 'installStart': return { ...state, phase: 'downloading', message: '正在下载并校验安装包…' };
    case 'installReady': return { ...state, phase: 'installing', message: '安装程序已启动，请按系统提示完成更新。' };
    case 'installError': return { ...state, phase: 'error', message: action.message };
    default: return state;
  }
}

/** 仅展示字节量，不依赖浏览器本地化差异。 */
export function formatAssetSize(bytes?: number): string {
  if (!bytes || bytes <= 0) return '';
  return `约 ${(bytes / 1024 / 1024).toFixed(1)} MB`;
}
