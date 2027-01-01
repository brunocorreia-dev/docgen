import { formatLocalizedBytes, formatLocalizedDateTime } from '@/i18n';
import type { LocalePreference } from '@/preferences/uiPreferences';

export function formatDurationMs(durationMs: number | null | undefined): string {
  if (durationMs == null || Number.isNaN(durationMs) || durationMs < 0) {
    return '—';
  }
  if (durationMs < 1000) {
    return `${Math.round(durationMs)}ms`;
  }
  const totalSeconds = Math.floor(durationMs / 1000);
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  if (minutes === 0) {
    return `${seconds}s`;
  }
  const hours = Math.floor(minutes / 60);
  const remMinutes = minutes % 60;
  if (hours === 0) {
    return `${minutes}m ${seconds.toString().padStart(2, '0')}s`;
  }
  return `${hours}h ${remMinutes.toString().padStart(2, '0')}m`;
}

export function formatShortTimestamp(
  isoDate: string | null | undefined,
  locale?: LocalePreference,
): string {
  if (!isoDate) {
    return '—';
  }
  if (locale) {
    return formatLocalizedDateTime(isoDate, locale);
  }
  const parsed = new Date(isoDate);
  if (Number.isNaN(parsed.getTime())) {
    return isoDate;
  }
  const yyyy = parsed.getFullYear();
  const mm = String(parsed.getMonth() + 1).padStart(2, '0');
  const dd = String(parsed.getDate()).padStart(2, '0');
  const hh = String(parsed.getHours()).padStart(2, '0');
  const min = String(parsed.getMinutes()).padStart(2, '0');
  return `${yyyy}-${mm}-${dd} ${hh}:${min}`;
}

export function formatBytes(
  bytes: number | null | undefined,
  locale?: LocalePreference,
): string {
  if (bytes == null || Number.isNaN(bytes) || bytes < 0) {
    return '—';
  }
  if (locale) {
    return formatLocalizedBytes(bytes, locale);
  }
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  const units = ['KB', 'MB', 'GB', 'TB'];
  let value = bytes / 1024;
  let unitIndex = 0;
  while (value >= 1024 && unitIndex < units.length - 1) {
    value /= 1024;
    unitIndex += 1;
  }
  return `${value.toFixed(1)} ${units[unitIndex]}`;
}
