import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { translate, type TranslationKey } from '@/i18n';
import {
  applyUiDocumentAttributes,
  clearUiPreferences,
  DEFAULT_UI_PREFERENCES,
  isOpaqueProjectId,
  loadUiPreferences,
  resolveEffectiveLocale,
  resolveEffectiveTheme,
  saveUiPreferences,
  type DensityPreference,
  type LocalePreference,
  type ResolvedTheme,
  type ThemePreference,
  type UiPreferences,
} from './uiPreferences';
import { UiPreferencesContext, type UiPreferencesContextValue } from './useUiPreferences';

export interface UiPreferencesProviderProps {
  children: ReactNode;
  initialPreferences?: Partial<UiPreferences>;
}

export function UiPreferencesProvider({
  children,
  initialPreferences,
}: UiPreferencesProviderProps) {
  const [preferences, setPreferences] = useState<UiPreferences>(() => {
    const loaded = loadUiPreferences();
    return initialPreferences ? { ...loaded, ...initialPreferences } : loaded;
  });
  const [systemPrefersLight, setSystemPrefersLight] = useState<boolean>(() => {
    if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
      return window.matchMedia('(prefers-color-scheme: light)').matches;
    }
    return false;
  });
  const [onboardingOpen, setOnboardingOpen] = useState(false);
  const [commandPaletteOpen, setCommandPaletteOpen] = useState(false);

  const resolvedTheme = useMemo<ResolvedTheme>(
    () => resolveEffectiveTheme(preferences.theme, systemPrefersLight),
    [preferences.theme, systemPrefersLight],
  );

  const locale = useMemo<LocalePreference>(
    () => resolveEffectiveLocale(preferences),
    [preferences],
  );

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return;
    }
    const media = window.matchMedia('(prefers-color-scheme: light)');
    const handleChange = (event: MediaQueryListEvent) => {
      setSystemPrefersLight(event.matches);
    };
    if (typeof media.addEventListener === 'function') {
      media.addEventListener('change', handleChange);
      return () => media.removeEventListener('change', handleChange);
    }
    return undefined;
  }, []);

  useEffect(() => {
    applyUiDocumentAttributes(resolvedTheme, preferences.density, locale);
  }, [resolvedTheme, preferences.density, locale]);

  const updatePreferences = useCallback((updater: (prev: UiPreferences) => UiPreferences) => {
    setPreferences((prev) => {
      const next = updater(prev);
      saveUiPreferences(next);
      return next;
    });
  }, []);

  const setTheme = useCallback(
    (theme: ThemePreference) => {
      updatePreferences((prev) => ({ ...prev, theme }));
    },
    [updatePreferences],
  );

  const cycleTheme = useCallback(() => {
    updatePreferences((prev) => {
      const nextTheme: ThemePreference =
        prev.theme === 'dark' ? 'light' : prev.theme === 'light' ? 'system' : 'dark';
      return { ...prev, theme: nextTheme };
    });
  }, [updatePreferences]);

  const setLocale = useCallback(
    (nextLocale: LocalePreference | null) => {
      updatePreferences((prev) => ({ ...prev, locale: nextLocale }));
    },
    [updatePreferences],
  );

  const toggleLocale = useCallback(() => {
    updatePreferences((prev) => {
      const active = resolveEffectiveLocale(prev);
      return { ...prev, locale: active === 'pt-BR' ? 'en-US' : 'pt-BR' };
    });
  }, [updatePreferences]);

  const setDensity = useCallback(
    (density: DensityPreference) => {
      updatePreferences((prev) => ({ ...prev, density }));
    },
    [updatePreferences],
  );

  const setSidebarCollapsed = useCallback(
    (sidebarCollapsed: boolean) => {
      updatePreferences((prev) => ({ ...prev, sidebarCollapsed }));
    },
    [updatePreferences],
  );

  const toggleSidebarCollapsed = useCallback(() => {
    updatePreferences((prev) => ({ ...prev, sidebarCollapsed: !prev.sidebarCollapsed }));
  }, [updatePreferences]);

  const setLogAutoScroll = useCallback(
    (logAutoScroll: boolean) => {
      updatePreferences((prev) => ({ ...prev, logAutoScroll }));
    },
    [updatePreferences],
  );

  const setLogLineWrap = useCallback(
    (logLineWrap: boolean) => {
      updatePreferences((prev) => ({ ...prev, logLineWrap }));
    },
    [updatePreferences],
  );

  const markOnboardingCompleted = useCallback(() => {
    updatePreferences((prev) => ({ ...prev, onboardingCompleted: true }));
  }, [updatePreferences]);

  const togglePinnedProject = useCallback(
    (projectId: string) => {
      if (!isOpaqueProjectId(projectId)) return;
      updatePreferences((prev) => {
        const exists = prev.pinnedProjectIds.includes(projectId);
        const pinnedProjectIds = exists
          ? prev.pinnedProjectIds.filter((id) => id !== projectId)
          : [projectId, ...prev.pinnedProjectIds].slice(0, 10);
        return { ...prev, pinnedProjectIds };
      });
    },
    [updatePreferences],
  );

  const recordRecentProject = useCallback(
    (projectId: string) => {
      if (!isOpaqueProjectId(projectId)) return;
      updatePreferences((prev) => {
        const filtered = prev.recentProjectIds.filter((id) => id !== projectId);
        const recentProjectIds = [projectId, ...filtered].slice(0, 6);
        if (
          recentProjectIds.length === prev.recentProjectIds.length &&
          recentProjectIds.every((id, index) => id === prev.recentProjectIds[index])
        ) {
          return prev;
        }
        return { ...prev, recentProjectIds };
      });
    },
    [updatePreferences],
  );

  const resetPreferences = useCallback(() => {
    clearUiPreferences();
    setPreferences({ ...DEFAULT_UI_PREFERENCES });
  }, []);

  const t = useCallback(
    (key: TranslationKey, params?: Record<string, string | number>) =>
      translate(locale, key, params),
    [locale],
  );

  const value = useMemo<UiPreferencesContextValue>(
    () => ({
      preferences,
      resolvedTheme,
      locale,
      t,
      setTheme,
      cycleTheme,
      setLocale,
      toggleLocale,
      setDensity,
      setSidebarCollapsed,
      toggleSidebarCollapsed,
      setLogAutoScroll,
      setLogLineWrap,
      markOnboardingCompleted,
      togglePinnedProject,
      recordRecentProject,
      resetPreferences,
      onboardingOpen,
      setOnboardingOpen,
      commandPaletteOpen,
      setCommandPaletteOpen,
    }),
    [
      preferences,
      resolvedTheme,
      locale,
      t,
      setTheme,
      cycleTheme,
      setLocale,
      toggleLocale,
      setDensity,
      setSidebarCollapsed,
      toggleSidebarCollapsed,
      setLogAutoScroll,
      setLogLineWrap,
      markOnboardingCompleted,
      togglePinnedProject,
      recordRecentProject,
      resetPreferences,
      onboardingOpen,
      commandPaletteOpen,
    ],
  );

  return <UiPreferencesContext.Provider value={value}>{children}</UiPreferencesContext.Provider>;
}
