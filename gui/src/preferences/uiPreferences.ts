import { z } from 'zod';

export const UI_PREFERENCES_STORAGE_KEY = 'docgen.ui.preferences.v1';

export const ThemePreferenceSchema = z.enum(['dark', 'light', 'system']);
export type ThemePreference = z.infer<typeof ThemePreferenceSchema>;

export const ResolvedThemeSchema = z.enum(['dark', 'light']);
export type ResolvedTheme = z.infer<typeof ResolvedThemeSchema>;

export const LocalePreferenceSchema = z.enum(['pt-BR', 'en-US']);
export type LocalePreference = z.infer<typeof LocalePreferenceSchema>;

export const DensityPreferenceSchema = z.enum(['comfortable', 'compact']);
export type DensityPreference = z.infer<typeof DensityPreferenceSchema>;

/**
 * Opaque project identifier only — NEVER filesystem paths, repository names, or secrets.
 */
const OpaqueProjectIdSchema = z
  .string()
  .regex(/^[A-Za-z0-9_-]{1,64}$/, 'Project ID must be an opaque identifier');

/**
 * Strictly allowlisted local visual preferences persisted in browser localStorage.
 *
 * SECURITY INVARIANT (Stage 12 / AC12-10 & AC12-50):
 * - Stores ONLY visual/layout preferences and opaque project IDs (pinned/recent).
 * - NEVER stores tokens, cookies, launch codes, prompts, diffs, repository paths,
 *   source code, logs, notes, or API responses.
 */
export const UiPreferencesSchema = z.strictObject({
  theme: ThemePreferenceSchema,
  locale: LocalePreferenceSchema.nullable(),
  density: DensityPreferenceSchema,
  sidebarCollapsed: z.boolean(),
  logAutoScroll: z.boolean(),
  logLineWrap: z.boolean(),
  onboardingCompleted: z.boolean(),
  pinnedProjectIds: z.array(OpaqueProjectIdSchema).max(10),
  recentProjectIds: z.array(OpaqueProjectIdSchema).max(6),
});

export type UiPreferences = z.infer<typeof UiPreferencesSchema>;

export const DEFAULT_UI_PREFERENCES: UiPreferences = {
  theme: 'system',
  locale: null,
  density: 'comfortable',
  sidebarCollapsed: false,
  logAutoScroll: true,
  logLineWrap: false,
  onboardingCompleted: false,
  pinnedProjectIds: [],
  recentProjectIds: [],
};

export function detectBrowserLocale(navigatorLike?: {
  language?: string;
  languages?: readonly string[];
}): LocalePreference {
  const nav =
    navigatorLike ?? (typeof navigator !== 'undefined' ? navigator : undefined);
  const candidates: string[] = [];
  if (nav?.languages && nav.languages.length > 0) {
    candidates.push(...nav.languages);
  }
  if (nav?.language) {
    candidates.push(nav.language);
  }
  for (const tag of candidates) {
    const normalized = tag.trim().toLowerCase();
    if (normalized === 'pt' || normalized.startsWith('pt-')) {
      return 'pt-BR';
    }
    if (normalized === 'en' || normalized.startsWith('en-')) {
      return 'en-US';
    }
  }
  return 'en-US';
}

export function resolveEffectiveTheme(
  preference: ThemePreference,
  prefersLight?: boolean,
): ResolvedTheme {
  if (preference === 'dark' || preference === 'light') {
    return preference;
  }
  if (typeof prefersLight === 'boolean') {
    return prefersLight ? 'light' : 'dark';
  }
  if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
    return window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark';
  }
  return 'dark';
}

export function resolveEffectiveLocale(
  preferences: Pick<UiPreferences, 'locale'>,
  navigatorLike?: { language?: string; languages?: readonly string[] },
): LocalePreference {
  return preferences.locale ?? detectBrowserLocale(navigatorLike);
}

export function loadUiPreferences(storage?: Pick<Storage, 'getItem'> | null): UiPreferences {
  const target = storage ?? (typeof window !== 'undefined' ? window.localStorage : null);
  if (!target) {
    return { ...DEFAULT_UI_PREFERENCES };
  }
  try {
    const raw = target.getItem(UI_PREFERENCES_STORAGE_KEY);
    if (!raw) {
      return { ...DEFAULT_UI_PREFERENCES };
    }
    const parsedJson: unknown = JSON.parse(raw);
    if (!parsedJson || typeof parsedJson !== 'object' || Array.isArray(parsedJson)) {
      return { ...DEFAULT_UI_PREFERENCES };
    }
    const rec = parsedJson as Record<string, unknown>;
    // Extract ONLY explicitly allowlisted fields; silently drop any unknown keys.
    const candidate = {
      theme: ThemePreferenceSchema.safeParse(rec.theme).success
        ? (rec.theme as ThemePreference)
        : DEFAULT_UI_PREFERENCES.theme,
      locale:
        rec.locale === null
          ? null
          : LocalePreferenceSchema.safeParse(rec.locale).success
            ? (rec.locale as LocalePreference)
            : DEFAULT_UI_PREFERENCES.locale,
      density: DensityPreferenceSchema.safeParse(rec.density).success
        ? (rec.density as DensityPreference)
        : DEFAULT_UI_PREFERENCES.density,
      sidebarCollapsed:
        typeof rec.sidebarCollapsed === 'boolean'
          ? rec.sidebarCollapsed
          : DEFAULT_UI_PREFERENCES.sidebarCollapsed,
      logAutoScroll:
        typeof rec.logAutoScroll === 'boolean'
          ? rec.logAutoScroll
          : DEFAULT_UI_PREFERENCES.logAutoScroll,
      logLineWrap:
        typeof rec.logLineWrap === 'boolean'
          ? rec.logLineWrap
          : DEFAULT_UI_PREFERENCES.logLineWrap,
      onboardingCompleted:
        typeof rec.onboardingCompleted === 'boolean'
          ? rec.onboardingCompleted
          : DEFAULT_UI_PREFERENCES.onboardingCompleted,
      pinnedProjectIds: Array.isArray(rec.pinnedProjectIds)
        ? rec.pinnedProjectIds
            .filter((item): item is string => OpaqueProjectIdSchema.safeParse(item).success)
            .slice(0, 10)
        : [],
      recentProjectIds: Array.isArray(rec.recentProjectIds)
        ? rec.recentProjectIds
            .filter((item): item is string => OpaqueProjectIdSchema.safeParse(item).success)
            .slice(0, 6)
        : [],
    };
    const validated = UiPreferencesSchema.safeParse(candidate);
    return validated.success ? validated.data : { ...DEFAULT_UI_PREFERENCES };
  } catch {
    return { ...DEFAULT_UI_PREFERENCES };
  }
}

export function saveUiPreferences(
  preferences: UiPreferences,
  storage?: Pick<Storage, 'setItem'> | null,
): void {
  const target = storage ?? (typeof window !== 'undefined' ? window.localStorage : null);
  if (!target) return;
  const validated = UiPreferencesSchema.safeParse(preferences);
  if (!validated.success) return;
  try {
    target.setItem(UI_PREFERENCES_STORAGE_KEY, JSON.stringify(validated.data));
  } catch {
    // Ignore storage quota or restricted-mode errors gracefully.
  }
}

export function clearUiPreferences(storage?: Pick<Storage, 'removeItem'> | null): void {
  const target = storage ?? (typeof window !== 'undefined' ? window.localStorage : null);
  if (!target) return;
  try {
    target.removeItem(UI_PREFERENCES_STORAGE_KEY);
  } catch {
    // Ignore storage errors gracefully.
  }
}

export function applyUiDocumentAttributes(
  theme: ResolvedTheme,
  density: DensityPreference,
  locale: LocalePreference,
): void {
  if (typeof document === 'undefined') return;
  const root = document.documentElement;
  root.dataset.theme = theme;
  root.dataset.density = density;
  root.lang = locale;
  root.classList.toggle('dark', theme === 'dark');
  root.classList.toggle('light', theme === 'light');
}

export function isOpaqueProjectId(id: string): boolean {
  return OpaqueProjectIdSchema.safeParse(id).success;
}
