import { describe, expect, it } from 'vitest';
import { ExecutionStatusSchema, TASK_STATUSES } from '@/types/domain';
import {
  formatLocalizedBytes,
  formatLocalizedDateTime,
  formatLocalizedNumber,
  getExecutionStatusLabel,
  getTaskStateLabel,
  LOCALE_DICTIONARIES,
  translate,
} from './index';
import { enUS } from './locales/en-US';
import { ptBR } from './locales/pt-BR';

describe('i18n — pt-BR and en-US localization parity, interpolation, and Intl formatting', () => {
  it('maintains 100% key parity between en-US and pt-BR with non-empty translations', () => {
    const enKeys = Object.keys(enUS).sort();
    const ptKeys = Object.keys(ptBR).sort();
    expect(ptKeys).toEqual(enKeys);

    for (const key of enKeys) {
      const k = key as keyof typeof enUS;
      expect(enUS[k].trim().length).toBeGreaterThan(0);
      expect(ptBR[k].trim().length).toBeGreaterThan(0);
    }
  });

  it('interpolates parameters cleanly and falls back safely when unknown locale is passed', () => {
    expect(translate('pt-BR', 'onboarding.stepCounter', { current: 2, total: 6 })).toBe(
      'Etapa 2 de 6',
    );
    expect(translate('en-US', 'onboarding.stepCounter', { current: 2, total: 6 })).toBe(
      'Step 2 of 6',
    );
    expect(translate('pt-BR', 'shell.sseReconnecting', { attempt: 3 })).toBe(
      'SSE: reconectando (#3)',
    );
    expect(
      translate('fr-FR' as keyof typeof LOCALE_DICTIONARIES, 'nav.overview'),
    ).toBe('Overview');
  });

  it('provides friendly pt-BR and en-US labels for all 11 official task states and 5 execution statuses without mutating API values', () => {
    for (const status of TASK_STATUSES) {
      expect(getTaskStateLabel(status, 'pt-BR').length).toBeGreaterThan(0);
      expect(getTaskStateLabel(status, 'en-US').length).toBeGreaterThan(0);
    }
    for (const status of ExecutionStatusSchema.options) {
      expect(getExecutionStatusLabel(status, 'pt-BR').length).toBeGreaterThan(0);
      expect(getExecutionStatusLabel(status, 'en-US').length).toBeGreaterThan(0);
    }
    expect(getTaskStateLabel('WAITING_APPROVAL', 'pt-BR')).toBe('Aguardando Aprovação');
    expect(getExecutionStatusLabel('RUNNING', 'pt-BR')).toBe('Em execução');
    expect(getExecutionStatusLabel('COMPLETED', 'en-US')).toBe('Completed');
  });

  it('formats numbers, byte sizes, and dates with Intl for pt-BR and en-US', () => {
    const ptNum = formatLocalizedNumber(12345, 'pt-BR');
    const enNum = formatLocalizedNumber(12345, 'en-US');
    expect(ptNum).toContain('12');
    expect(enNum).toBe('12,345');

    const ptBytes = formatLocalizedBytes(1536, 'pt-BR');
    const enBytes = formatLocalizedBytes(1536, 'en-US');
    expect(ptBytes).toMatch(/1,5\s*KB/);
    expect(enBytes).toBe('1.5 KB');
    expect(formatLocalizedBytes(null, 'pt-BR')).toBe('—');

    const ptDate = formatLocalizedDateTime('2026-12-29T14:30:00Z', 'pt-BR');
    const enDate = formatLocalizedDateTime('2026-12-29T14:30:00Z', 'en-US');
    expect(ptDate).toMatch(/2026/);
    expect(enDate).toMatch(/2026/);
    expect(formatLocalizedDateTime(null, 'pt-BR')).toBe('—');
    expect(formatLocalizedDateTime('not-a-date', 'pt-BR')).toBe('not-a-date');
  });
});
