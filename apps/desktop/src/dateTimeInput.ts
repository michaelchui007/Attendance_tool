/** 将用户输入的本地考勤时间规范为协议使用的分钟级 ISO 文本。 */
export function parseDateTimeInput(value: string): string | null {
  const match = value.trim().match(/^(\d{4})[-/](\d{1,2})[-/](\d{1,2})(?:[T\s]+)(\d{1,2}):(\d{2})$/);
  if (!match) return null;
  const [year, month, day, hour, minute] = match.slice(1).map(Number);
  if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59) return null;
  const normalized = `${year}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}T${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`;
  const date = new Date(`${normalized}:00Z`);
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 16) === normalized ? normalized : null;
}

/** 输入框使用易读格式，存储仍保持 ISO，避免本地时区转换。 */
export function displayDateTime(value: string | null): string {
  return value ? value.slice(0, 16).replace('T', ' ').replaceAll('-', '/') : '';
}
