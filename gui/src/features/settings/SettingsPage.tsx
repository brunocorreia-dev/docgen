import {
  Bot,
  CheckCircle2,
  Cpu,
  Database,
  FolderKanban,
  Lock,
  Monitor,
  RotateCcw,
  Save,
  Server,
  ShieldCheck,
  Sliders,
  Sparkles,
  type LucideIcon,
} from 'lucide-react';
import { useState } from 'react';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { Alert } from '@/components/ui/Alert';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { Switch } from '@/components/ui/Switch';
import { useSettings, useUpdateSettings } from '@/hooks/useSettings';
import { formatShortTimestamp } from '@/lib/format';
import type {
  DensityPreference,
  LocalePreference,
  ThemePreference,
} from '@/preferences/uiPreferences';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import { isApiError } from '@/services/api/errors';
import { SETTING_CATEGORIES, type SettingCategory, type SettingItem } from '@/types/domain';

const CATEGORY_META: Record<
  SettingCategory,
  { label: string; description: string; icon: LucideIcon }
> = {
  general: {
    label: 'General',
    description: 'Core workflow defaults, language, and human approval gates.',
    icon: Sliders,
  },
  projects: {
    label: 'Projects',
    description: 'Default repository safety policy and ignore rules.',
    icon: FolderKanban,
  },
  memory: {
    label: 'Memory',
    description: 'Operational H2 storage behavior and decision recording.',
    icon: Database,
  },
  models: {
    label: 'Models',
    description: 'Local provider selection and stream timeouts.',
    icon: Cpu,
  },
  agents: {
    label: 'Agents',
    description: 'Execution loop bounds and agent roster visibility.',
    icon: Bot,
  },
  interface: {
    label: 'Interface',
    description: 'Visual density and dark-first console preferences.',
    icon: Monitor,
  },
  system: {
    label: 'System',
    description: 'Loopback security invariants and local-first telemetry guarantees.',
    icon: Server,
  },
};

function LocalInterfacePreferencesPanel() {
  const {
    locale,
    preferences,
    resetPreferences,
    resolvedTheme,
    setDensity,
    setLocale,
    setLogAutoScroll,
    setLogLineWrap,
    setOnboardingOpen,
    setSidebarCollapsed,
    setTheme,
    t,
  } = useUiPreferences();
  const [resetFeedback, setResetFeedback] = useState(false);

  function handleResetLocal() {
    resetPreferences();
    setResetFeedback(true);
    window.setTimeout(() => setResetFeedback(false), 3000);
  }

  return (
    <Panel
      title={t('settings.localSectionTitle')}
      subtitle={t('settings.localSectionSubtitle')}
      action={
        <div className="flex flex-wrap items-center gap-2">
          <Button size="sm" variant="ghost" onClick={() => setOnboardingOpen(true)}>
            <Sparkles aria-hidden="true" className="h-3.5 w-3.5" />
            {t('settings.reopenOnboarding')}
          </Button>
          <Button size="sm" variant="secondary" onClick={handleResetLocal}>
            <RotateCcw aria-hidden="true" className="h-3.5 w-3.5" />
            {t('settings.resetLocal')}
          </Button>
        </div>
      }
    >
      <div className="space-y-4">
        {resetFeedback && (
          <Alert tone="success">{t('settings.resetLocalDone')}</Alert>
        )}

        <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
          {/* Theme selector */}
          <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
            <p className="text-[12px] font-semibold text-[var(--dg-text-primary)]">
              {t('theme.label')}
            </p>
            <p className="mt-0.5 font-mono text-[11px] text-[var(--dg-text-muted)]">
              Active: {resolvedTheme}
            </p>
            <div className="mt-2.5 flex flex-wrap gap-1.5" role="group" aria-label={t('theme.label')}>
              {(['dark', 'light', 'system'] as ThemePreference[]).map((opt) => (
                <Button
                  key={opt}
                  size="sm"
                  variant={preferences.theme === opt ? 'primary' : 'secondary'}
                  aria-pressed={preferences.theme === opt}
                  onClick={() => setTheme(opt)}
                >
                  {t(`theme.${opt}`)}
                </Button>
              ))}
            </div>
          </div>

          {/* Language selector */}
          <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
            <p className="text-[12px] font-semibold text-[var(--dg-text-primary)]">
              {t('locale.label')}
            </p>
            <p className="mt-0.5 font-mono text-[11px] text-[var(--dg-text-muted)]">
              Active: {locale}
            </p>
            <div className="mt-2.5 flex flex-wrap gap-1.5" role="group" aria-label={t('locale.label')}>
              {(['pt-BR', 'en-US'] as LocalePreference[]).map((opt) => (
                <Button
                  key={opt}
                  size="sm"
                  variant={locale === opt ? 'primary' : 'secondary'}
                  aria-pressed={locale === opt}
                  onClick={() => setLocale(opt)}
                >
                  {t(`locale.${opt}`)}
                </Button>
              ))}
            </div>
          </div>

          {/* Visual density */}
          <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
            <p className="text-[12px] font-semibold text-[var(--dg-text-primary)]">
              {t('density.label')}
            </p>
            <p className="mt-0.5 font-mono text-[11px] text-[var(--dg-text-muted)]">
              Active: {preferences.density}
            </p>
            <div className="mt-2.5 flex flex-wrap gap-1.5" role="group" aria-label={t('density.label')}>
              {(['comfortable', 'compact'] as DensityPreference[]).map((opt) => (
                <Button
                  key={opt}
                  size="sm"
                  variant={preferences.density === opt ? 'primary' : 'secondary'}
                  aria-pressed={preferences.density === opt}
                  onClick={() => setDensity(opt)}
                >
                  {t(`density.${opt}`)}
                </Button>
              ))}
            </div>
          </div>
        </div>

        <div className="grid grid-cols-1 gap-3 md:grid-cols-3">
          <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
            <Switch
              id="pref-sidebar-collapsed"
              label={t('settings.sidebarCollapsed')}
              checked={preferences.sidebarCollapsed}
              onChange={setSidebarCollapsed}
            />
          </div>
          <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
            <Switch
              id="pref-log-autoscroll"
              label={t('settings.logAutoScroll')}
              checked={preferences.logAutoScroll}
              onChange={setLogAutoScroll}
            />
          </div>
          <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
            <Switch
              id="pref-log-linewrap"
              label={t('settings.logLineWrap')}
              checked={preferences.logLineWrap}
              onChange={setLogLineWrap}
            />
          </div>
        </div>
      </div>
    </Panel>
  );
}

/**
 * Categorized Settings workspace (/settings).
 * Clearly separates browser-local visual UI preferences (always working, strictly allowlisted,
 * zero secrets/paths) from Backend Product Settings (managed via GET/PATCH /api/v1/settings in B8.3).
 */
export function SettingsPage() {
  const { baseUrl } = useWorkspace();
  const { t } = useUiPreferences();
  const settingsQuery = useSettings();
  const updateMutation = useUpdateSettings();

  const [activeCategory, setActiveCategory] = useState<SettingCategory>('general');
  const [draftValues, setDraftValues] = useState<Record<string, boolean | string | number>>({});
  const [savedNotice, setSavedNotice] = useState(false);

  const isBackendSettingsPendingB8 =
    settingsQuery.isError &&
    isApiError(settingsQuery.error) &&
    settingsQuery.error.kind === 'NOT_FOUND';

  if (settingsQuery.isPending) {
    return (
      <div className="space-y-5">
        <PageHeader
          title={t('nav.settings')}
          description="Local interface preferences and Backend product configuration."
        />
        <LocalInterfacePreferencesPanel />
        <LoadingState label="Loading settings…" />
      </div>
    );
  }

  if (isBackendSettingsPendingB8) {
    return (
      <div className="space-y-5">
        <PageHeader
          title={t('nav.settings')}
          description="Local interface preferences take effect immediately; Backend product configuration awaits phase B8.3."
        />
        <LocalInterfacePreferencesPanel />
        <Panel
          title={t('settings.backendSectionTitle')}
          subtitle={t('settings.backendSectionSubtitle')}
        >
          <Alert tone="info" title={t('settings.backendPendingTitle')}>
            {t('settings.backendPendingBody')}
          </Alert>
        </Panel>
      </div>
    );
  }

  if (settingsQuery.isError) {
    return (
      <div className="space-y-5">
        <PageHeader
          title={t('nav.settings')}
          description="Local DocGen configuration organized by domain."
        />
        <LocalInterfacePreferencesPanel />
        {isApiError(settingsQuery.error) &&
        settingsQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={settingsQuery.error.message}
            onRetry={() => void settingsQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load settings"
            error={settingsQuery.error}
            onRetry={() => void settingsQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const snapshot = settingsQuery.data.data;
  const categoryItems = snapshot.items.filter((item) => item.category === activeCategory);
  const categoryMeta = CATEGORY_META[activeCategory];

  const dirtyKeys = Object.keys(draftValues).filter((key) => {
    const serverItem = snapshot.items.find((item) => item.key === key);
    return serverItem && serverItem.value !== draftValues[key];
  });
  const hasUnsavedChanges = dirtyKeys.length > 0;

  function currentValue(item: SettingItem): boolean | string | number {
    return item.key in draftValues ? draftValues[item.key]! : item.value;
  }

  function setFieldValue(key: string, value: boolean | string | number) {
    setSavedNotice(false);
    setDraftValues((prev) => ({ ...prev, [key]: value }));
  }

  function discardDraft() {
    setDraftValues({});
    setSavedNotice(false);
    updateMutation.reset();
  }

  async function handleSave() {
    const payload: Record<string, boolean | string | number> = {};
    for (const key of dirtyKeys) {
      payload[key] = draftValues[key]!;
    }
    if (Object.keys(payload).length === 0) return;

    try {
      await updateMutation.mutateAsync(payload);
      setDraftValues({});
      setSavedNotice(true);
    } catch {
      // Mutation error surfaced inline below.
    }
  }

  return (
    <div className="space-y-5">
      <PageHeader
        title={t('nav.settings')}
        description={`Backend-managed local configuration · last updated ${formatShortTimestamp(snapshot.updatedAt)}`}
        actions={
          <>
            {hasUnsavedChanges && (
              <Button
                size="sm"
                variant="secondary"
                onClick={discardDraft}
                disabled={updateMutation.isPending}
              >
                <RotateCcw aria-hidden="true" className="h-3.5 w-3.5" />
                Discard ({dirtyKeys.length})
              </Button>
            )}
            <Button
              size="sm"
              variant="primary"
              onClick={() => void handleSave()}
              disabled={!hasUnsavedChanges || updateMutation.isPending}
            >
              <Save aria-hidden="true" className="h-3.5 w-3.5" />
              {updateMutation.isPending ? 'Saving…' : 'Save Changes'}
            </Button>
          </>
        }
      />

      {/* Real Local Interface Preferences (strictly allowlisted visual preferences only) */}
      <LocalInterfacePreferencesPanel />

      {/* Explicit security boundary notice */}
      <div className="flex items-center gap-2 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-4 py-2.5 text-[12px] text-[var(--dg-text-secondary)]">
        <ShieldCheck aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-success)]" />
        <span>
          Zero sensitive secrets are stored in the browser (<code className="font-mono">localStorage</code>{' '}
          and <code className="font-mono">sessionStorage</code> are never used for tokens or keys).
          Operational settings persist via the local Backend.
        </span>
      </div>

      {savedNotice && (
        <div
          role="status"
          className="flex items-center gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-success-border)] bg-[var(--dg-success-bg)] px-3.5 py-2 text-[12px] text-[var(--dg-success)]"
        >
          <CheckCircle2 aria-hidden="true" className="h-4 w-4 shrink-0" />
          <span>Settings saved via DocGen Backend.</span>
        </div>
      )}

      {updateMutation.isError && (
        <ErrorState title="Could not save settings" error={updateMutation.error} />
      )}

      <div className="grid grid-cols-1 gap-4 lg:grid-cols-12">
        {/* Category sidebar */}
        <nav
          aria-label="Settings categories"
          className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-2 lg:col-span-3"
        >
          <ul className="space-y-0.5">
            {SETTING_CATEGORIES.map((category) => {
              const meta = CATEGORY_META[category];
              const Icon = meta.icon;
              const isSelected = category === activeCategory;
              const count = snapshot.items.filter((i) => i.category === category).length;
              return (
                <li key={category}>
                  <button
                    type="button"
                    aria-current={isSelected ? 'page' : undefined}
                    onClick={() => setActiveCategory(category)}
                    className={`flex w-full items-center justify-between gap-2 rounded-[var(--dg-radius-md)] px-2.5 py-2 text-[13px] font-medium transition-colors cursor-pointer ${
                      isSelected
                        ? 'border border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)] text-[var(--dg-text-primary)]'
                        : 'border border-transparent text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]'
                    }`}
                  >
                    <span className="flex items-center gap-2">
                      <Icon aria-hidden="true" className="h-4 w-4 shrink-0" />
                      <span>{meta.label}</span>
                    </span>
                    <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                      {count}
                    </span>
                  </button>
                </li>
              );
            })}
          </ul>
        </nav>

        {/* Active category settings list */}
        <Panel
          className="lg:col-span-9"
          title={categoryMeta.label}
          subtitle={categoryMeta.description}
        >
          {categoryItems.length === 0 ? (
            <EmptyState
              title="No settings in this category"
              description="No configurable parameters were returned by the Backend for this section."
            />
          ) : (
            <ul className="divide-y divide-[var(--dg-border-subtle)]">
              {categoryItems.map((item) => {
                const value = currentValue(item);
                const inputId = `setting-${item.key}`;
                return (
                  <li
                    key={item.key}
                    className="flex flex-wrap items-start justify-between gap-4 py-3.5 first:pt-0 last:pb-0"
                  >
                    <div className="min-w-[220px] flex-1">
                      <div className="flex flex-wrap items-center gap-2">
                        <label
                          htmlFor={inputId}
                          className="text-[13px] font-medium text-[var(--dg-text-primary)]"
                        >
                          {item.label}
                        </label>
                        {!item.editable && (
                          <Badge tone="neutral" mono>
                            <Lock aria-hidden="true" className="h-3 w-3" />
                            READ_ONLY
                          </Badge>
                        )}
                      </div>
                      <p className="mt-0.5 text-[12px] text-[var(--dg-text-secondary)]">
                        {item.description}
                      </p>
                      <p className="mt-1 font-mono text-[11px] text-[var(--dg-text-muted)]">
                        {item.key}
                      </p>
                    </div>

                    <div className="w-full shrink-0 sm:w-64">
                      {item.valueType === 'BOOLEAN' ? (
                        <label className="inline-flex items-center gap-2 text-[12px] text-[var(--dg-text-primary)]">
                          <input
                            id={inputId}
                            type="checkbox"
                            checked={Boolean(value)}
                            disabled={!item.editable}
                            onChange={(event) => setFieldValue(item.key, event.target.checked)}
                            className="h-4 w-4 rounded border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] accent-[var(--dg-accent)]"
                          />
                          <span className="font-mono">
                            {value ? 'ENABLED' : 'DISABLED'}
                          </span>
                        </label>
                      ) : item.valueType === 'SELECT' && item.options ? (
                        <select
                          id={inputId}
                          value={String(value)}
                          disabled={!item.editable}
                          onChange={(event) => setFieldValue(item.key, event.target.value)}
                          className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)] disabled:opacity-60"
                        >
                          {item.options.map((opt) => (
                            <option key={opt} value={opt}>
                              {opt}
                            </option>
                          ))}
                        </select>
                      ) : item.valueType === 'NUMBER' ? (
                        <Input
                          id={inputId}
                          type="number"
                          value={Number(value)}
                          disabled={!item.editable}
                          onChange={(event) => {
                            const parsed = Number(event.target.value);
                            if (!Number.isNaN(parsed)) {
                              setFieldValue(item.key, parsed);
                            }
                          }}
                          className="font-mono tabular-nums"
                        />
                      ) : (
                        <Input
                          id={inputId}
                          type="text"
                          value={String(value)}
                          disabled={!item.editable}
                          onChange={(event) => setFieldValue(item.key, event.target.value)}
                          className="font-mono text-[12px]"
                        />
                      )}
                    </div>
                  </li>
                );
              })}
            </ul>
          )}
        </Panel>
      </div>
    </div>
  );
}
