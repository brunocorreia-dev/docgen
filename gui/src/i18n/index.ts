import type { LocalePreference } from '@/preferences/uiPreferences';
import type { ExecutionStatus, TaskStatus } from '@/types/domain';
import { enUS, type TranslationKey } from './locales/en-US';
import { ptBR } from './locales/pt-BR';

export type { TranslationKey };

export const LOCALE_DICTIONARIES: Record<LocalePreference, Record<TranslationKey, string>> = {
  'en-US': enUS,
  'pt-BR': ptBR,
};

export function translate(
  locale: LocalePreference,
  key: TranslationKey,
  params?: Record<string, string | number>,
): string {
  const dict = LOCALE_DICTIONARIES[locale] ?? enUS;
  let template = dict[key] ?? enUS[key] ?? key;
  if (params) {
    for (const [paramKey, paramValue] of Object.entries(params)) {
      template = template.replaceAll(`{${paramKey}}`, String(paramValue));
    }
  }
  return template;
}

export function getTaskStateLabel(status: TaskStatus, locale: LocalePreference): string {
  return translate(locale, `taskState.${status}` as TranslationKey);
}

export function getExecutionStatusLabel(
  status: ExecutionStatus,
  locale: LocalePreference,
): string {
  return translate(locale, `executionStatus.${status}` as TranslationKey);
}

export function formatLocalizedDateTime(
  isoDate: string | null | undefined,
  locale: LocalePreference = 'en-US',
): string {
  if (!isoDate) return '—';
  const parsed = new Date(isoDate);
  if (Number.isNaN(parsed.getTime())) return isoDate;
  try {
    return new Intl.DateTimeFormat(locale, {
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
      hour: '2-digit',
      minute: '2-digit',
      hour12: false,
    }).format(parsed);
  } catch {
    return isoDate;
  }
}

export function formatLocalizedNumber(
  value: number | null | undefined,
  locale: LocalePreference = 'en-US',
): string {
  if (value == null || Number.isNaN(value)) return '—';
  try {
    return new Intl.NumberFormat(locale).format(value);
  } catch {
    return String(value);
  }
}

export function formatLocalizedBytes(
  bytes: number | null | undefined,
  locale: LocalePreference = 'en-US',
): string {
  if (bytes == null || Number.isNaN(bytes) || bytes < 0) return '—';
  if (bytes < 1024) {
    return `${formatLocalizedNumber(Math.round(bytes), locale)} B`;
  }
  const units = ['KB', 'MB', 'GB', 'TB'];
  let value = bytes / 1024;
  let unitIndex = 0;
  while (value >= 1024 && unitIndex < units.length - 1) {
    value /= 1024;
    unitIndex += 1;
  }
  try {
    const formatted = new Intl.NumberFormat(locale, {
      minimumFractionDigits: 1,
      maximumFractionDigits: 1,
    }).format(value);
    return `${formatted} ${units[unitIndex]}`;
  } catch {
    return `${value.toFixed(1)} ${units[unitIndex]}`;
  }
}
