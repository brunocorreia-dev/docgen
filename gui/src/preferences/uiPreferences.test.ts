import { describe, expect, it } from 'vitest';
import {
  clearUiPreferences,
  DEFAULT_UI_PREFERENCES,
  detectBrowserLocale,
  isOpaqueProjectId,
  loadUiPreferences,
  resolveEffectiveLocale,
  resolveEffectiveTheme,
  saveUiPreferences,
  UI_PREFERENCES_STORAGE_KEY,
} from './uiPreferences';

function createMemoryStorage() {
  const map = new Map<string, string>();
  return {
    getItem: (key: string) => map.get(key) ?? null,
    setItem: (key: string, value: string) => {
      map.set(key, value);
    },
    removeItem: (key: string) => {
      map.delete(key);
    },
    raw: map,
  };
}

describe('uiPreferences — safe local visual preferences and theme/locale resolution', () => {
  it('resolves dark, light, and system themes deterministically', () => {
    expect(resolveEffectiveTheme('dark', true)).toBe('dark');
    expect(resolveEffectiveTheme('light', false)).toBe('light');
    expect(resolveEffectiveTheme('system', true)).toBe('light');
    expect(resolveEffectiveTheme('system', false)).toBe('dark');
  });

  it('detects pt-BR for Portuguese browsers and falls back to en-US internationally', () => {
    expect(detectBrowserLocale({ language: 'pt-BR', languages: ['pt-BR', 'en-US'] })).toBe('pt-BR');
    expect(detectBrowserLocale({ language: 'pt', languages: ['pt'] })).toBe('pt-BR');
    expect(detectBrowserLocale({ language: 'en-US', languages: ['en-US'] })).toBe('en-US');
    expect(detectBrowserLocale({ language: 'de-DE', languages: ['de-DE'] })).toBe('en-US');
    expect(resolveEffectiveLocale({ locale: 'pt-BR' }, { language: 'en-US' })).toBe('pt-BR');
    expect(resolveEffectiveLocale({ locale: null }, { language: 'pt-BR' })).toBe('pt-BR');
  });

  it('persists only allowlisted visual preferences and opaque project IDs, rejecting paths and unknown keys', () => {
    const storage = createMemoryStorage();
    saveUiPreferences(
      {
        ...DEFAULT_UI_PREFERENCES,
        theme: 'light',
        locale: 'pt-BR',
        density: 'compact',
        pinnedProjectIds: ['proj-123', 'abc_456'],
      },
      storage,
    );

    const loaded = loadUiPreferences(storage);
    expect(loaded.theme).toBe('light');
    expect(loaded.locale).toBe('pt-BR');
    expect(loaded.density).toBe('compact');
    expect(loaded.pinnedProjectIds).toEqual(['proj-123', 'abc_456']);

    // Inject unknown sensitive fields and filesystem paths into raw storage — loader MUST drop them.
    storage.setItem(
      UI_PREFERENCES_STORAGE_KEY,
      JSON.stringify({
        theme: 'dark',
        locale: 'pt-BR',
        token: 'SHOULD_BE_DROPPED',
        repositoryPath: '/home/bruno/private-repo',
        pinnedProjectIds: ['valid-id-1', '/etc/passwd', 'C:\\Users\\secret\\repo'],
      }),
    );

    const sanitized = loadUiPreferences(storage);
    expect(sanitized.pinnedProjectIds).toEqual(['valid-id-1']);
    expect('token' in sanitized).toBe(false);
    expect('repositoryPath' in sanitized).toBe(false);
    expect(isOpaqueProjectId('proj_01')).toBe(true);
    expect(isOpaqueProjectId('/home/user/repo')).toBe(false);
    expect(isOpaqueProjectId('C:\\repo')).toBe(false);

    clearUiPreferences(storage);
    expect(loadUiPreferences(storage)).toEqual(DEFAULT_UI_PREFERENCES);
  });

  it('falls back safely to defaults on malformed storage JSON', () => {
    const storage = createMemoryStorage();
    storage.setItem(UI_PREFERENCES_STORAGE_KEY, '{invalid-json');
    expect(loadUiPreferences(storage)).toEqual(DEFAULT_UI_PREFERENCES);
  });
});
