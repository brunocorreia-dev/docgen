import { createContext, useContext } from 'react';
import { translate, type TranslationKey } from '@/i18n';
import {
  DEFAULT_UI_PREFERENCES,
  type DensityPreference,
  type LocalePreference,
  type ResolvedTheme,
  type ThemePreference,
  type UiPreferences,
} from './uiPreferences';

export interface UiPreferencesContextValue {
  preferences: UiPreferences;
  resolvedTheme: ResolvedTheme;
  locale: LocalePreference;
  t: (key: TranslationKey, params?: Record<string, string | number>) => string;
  setTheme: (theme: ThemePreference) => void;
  cycleTheme: () => void;
  setLocale: (locale: LocalePreference | null) => void;
  toggleLocale: () => void;
  setDensity: (density: DensityPreference) => void;
  setSidebarCollapsed: (collapsed: boolean) => void;
  toggleSidebarCollapsed: () => void;
  setLogAutoScroll: (enabled: boolean) => void;
  setLogLineWrap: (enabled: boolean) => void;
  markOnboardingCompleted: () => void;
  togglePinnedProject: (projectId: string) => void;
  recordRecentProject: (projectId: string) => void;
  resetPreferences: () => void;
  onboardingOpen: boolean;
  setOnboardingOpen: (open: boolean) => void;
  commandPaletteOpen: boolean;
  setCommandPaletteOpen: (open: boolean) => void;
}

const FALLBACK_CONTEXT: UiPreferencesContextValue = {
  preferences: DEFAULT_UI_PREFERENCES,
  resolvedTheme: 'dark',
  locale: 'en-US',
  t: (key, params) => translate('en-US', key, params),
  setTheme: () => {},
  cycleTheme: () => {},
  setLocale: () => {},
  toggleLocale: () => {},
  setDensity: () => {},
  setSidebarCollapsed: () => {},
  toggleSidebarCollapsed: () => {},
  setLogAutoScroll: () => {},
  setLogLineWrap: () => {},
  markOnboardingCompleted: () => {},
  togglePinnedProject: () => {},
  recordRecentProject: () => {},
  resetPreferences: () => {},
  onboardingOpen: false,
  setOnboardingOpen: () => {},
  commandPaletteOpen: false,
  setCommandPaletteOpen: () => {},
};

export const UiPreferencesContext = createContext<UiPreferencesContextValue>(FALLBACK_CONTEXT);

export function useUiPreferences(): UiPreferencesContextValue {
  return useContext(UiPreferencesContext);
}

export function useI18n(): Pick<
  UiPreferencesContextValue,
  'locale' | 't' | 'setLocale' | 'toggleLocale'
> {
  const { locale, t, setLocale, toggleLocale } = useContext(UiPreferencesContext);
  return { locale, t, setLocale, toggleLocale };
}
