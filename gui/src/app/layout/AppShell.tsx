import {
  Bell,
  ChevronRight,
  FolderGit2,
  Globe,
  LogOut,
  Menu,
  Monitor,
  Moon,
  PanelLeftClose,
  PanelLeftOpen,
  Search,
  Sparkles,
  Stethoscope,
  Sun,
  Terminal,
  X,
} from 'lucide-react';
import { useCallback, useEffect, useState, type ReactNode } from 'react';
import { Link, NavLink, useLocation } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import { findNavItem, NAV_GROUPS } from '@/app/router/navigation';
import {
  DemoModeBanner,
  LoadingState,
  OfflineBanner,
  SessionExpiredState,
} from '@/components/feedback/StateViews';
import { StatusDot, type StatusDotTone } from '@/components/shared/StatusDot';
import { Badge } from '@/components/ui/Badge';
import { ConfirmDialog } from '@/components/ui/ConfirmDialog';
import { CommandPalette } from '@/features/command-palette/CommandPalette';
import { NotificationCenter } from '@/features/notifications/NotificationCenter';
import {
  markAllSessionNotificationsRead,
  markSessionNotificationRead,
  notificationFromPendingTask,
  notificationFromRealtimeEvent,
  upsertSessionNotification,
  type SessionNotification,
} from '@/features/notifications/notificationStore';
import { FirstRunWizard } from '@/features/onboarding/FirstRunWizard';
import { useOverview } from '@/hooks/useOverview';
import type { TranslationKey } from '@/i18n';
import { cn } from '@/lib/cn';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import { isApiError } from '@/services/api/errors';
import type { SseConnectionState } from '@/services/events/sseClient';

function sseTone(state: SseConnectionState): StatusDotTone {
  switch (state) {
    case 'connected':
      return 'success';
    case 'connecting':
    case 'reconnecting':
      return 'warning';
    case 'demo_static':
      return 'accent';
    case 'unavailable':
      return 'danger';
    default:
      return 'neutral';
  }
}

function isEditableElement(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  const tag = target.tagName;
  return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || target.isContentEditable;
}

export function AppShell({ children }: { children: ReactNode }) {
  const location = useLocation();
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [confirmEndSessionOpen, setConfirmEndSessionOpen] = useState(false);
  const [endingSession, setEndingSession] = useState(false);
  const [notificationsOpen, setNotificationsOpen] = useState(false);
  const [notifications, setNotifications] = useState<SessionNotification[]>([]);

  const {
    dataMode,
    activeProjectId,
    setActiveProjectId,
    sseState,
    sseReconnectAttempt,
    subscribeRealtimeEvents,
    isOnline,
    sessionStatus,
    sessionError,
    endSession,
  } = useWorkspace();

  const {
    commandPaletteOpen,
    cycleTheme,
    locale,
    onboardingOpen,
    preferences,
    recordRecentProject,
    setCommandPaletteOpen,
    setOnboardingOpen,
    t,
    toggleLocale,
    toggleSidebarCollapsed,
  } = useUiPreferences();

  const overviewQuery = useOverview();
  const projects = overviewQuery.data?.data.projects ?? [];
  const overviewTasks = overviewQuery.data?.data.recentTasks;
  const health = overviewQuery.data?.data.health;
  const activeProject = projects.find((project) => project.id === activeProjectId) ?? null;

  const currentNav = findNavItem(location.pathname);

  // Clear session-only notifications and close interactive overlays whenever session closes.
  useEffect(() => {
    if (sessionStatus === 'ended' || sessionStatus === 'unauthenticated') {
      setNotifications([]);
      setNotificationsOpen(false);
      setCommandPaletteOpen(false);
      setOnboardingOpen(false);
    }
  }, [sessionStatus, setCommandPaletteOpen, setOnboardingOpen]);

  // Surface waiting-approval tasks from the current overview snapshot inside session notifications.
  useEffect(() => {
    if (sessionStatus !== 'ready' || !overviewTasks || overviewTasks.length === 0) return;
    const waiting = overviewTasks.filter((task) => task.status === 'WAITING_APPROVAL');
    if (waiting.length === 0) return;
    setNotifications((prev) => {
      let next = prev;
      for (const task of waiting) {
        next = upsertSessionNotification(next, notificationFromPendingTask(task, locale));
      }
      return next;
    });
  }, [overviewTasks, locale, sessionStatus]);

  // Subscribe to realtime SSE events for session-only notifications.
  useEffect(() => {
    if (sessionStatus !== 'ready') return;
    return subscribeRealtimeEvents((event) => {
      const item = notificationFromRealtimeEvent(event, locale);
      if (item) {
        setNotifications((prev) => upsertSessionNotification(prev, item));
      }
    });
  }, [subscribeRealtimeEvents, locale, sessionStatus]);

  // Global keyboard shortcuts: Ctrl/Cmd+K for Command Palette, Ctrl/Cmd+B for desktop sidebar.
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault();
        if (sessionStatus === 'ready') {
          setCommandPaletteOpen(!commandPaletteOpen);
        }
        return;
      }
      if (
        (event.ctrlKey || event.metaKey) &&
        event.key.toLowerCase() === 'b' &&
        !isEditableElement(event.target)
      ) {
        event.preventDefault();
        toggleSidebarCollapsed();
        return;
      }
      if (mobileNavOpen && event.key === 'Escape') {
        setMobileNavOpen(false);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [
    commandPaletteOpen,
    mobileNavOpen,
    sessionStatus,
    setCommandPaletteOpen,
    toggleSidebarCollapsed,
  ]);

  const handleMarkNotificationRead = useCallback((id: string) => {
    setNotifications((prev) => markSessionNotificationRead(prev, id));
  }, []);

  const handleMarkAllNotificationsRead = useCallback(() => {
    setNotifications((prev) => markAllSessionNotificationsRead(prev));
  }, []);

  const handleClearNotifications = useCallback(() => {
    setNotifications([]);
  }, []);

  async function handleConfirmEndSession() {
    setEndingSession(true);
    try {
      await endSession();
    } finally {
      setEndingSession(false);
      setConfirmEndSessionOpen(false);
    }
  }

  function sseLabel(state: SseConnectionState, attempt: number): string {
    switch (state) {
      case 'connected':
        return t('shell.sseConnected');
      case 'connecting':
        return t('shell.sseConnecting');
      case 'reconnecting':
        return t('shell.sseReconnecting', { attempt });
      case 'demo_static':
        return !import.meta.env.PROD
          ? locale === 'pt-BR'
            ? 'SSE: demo estático'
            : 'SSE: static demo'
          : t('shell.sseIdle');
      case 'unavailable':
        return t('shell.sseUnavailable');
      case 'disconnected':
        return t('shell.sseDisconnected');
      default:
        return t('shell.sseIdle');
    }
  }

  const unreadCount = notifications.filter((item) => !item.read).length;
  const sidebarCollapsed = preferences.sidebarCollapsed;
  const ThemeIcon =
    preferences.theme === 'dark' ? Moon : preferences.theme === 'light' ? Sun : Monitor;
  const themeLabel = t(`theme.${preferences.theme}` as TranslationKey);

  const renderSidebar = (compactDesktop: boolean) => (
    <div className="flex h-full flex-col bg-[var(--dg-bg-sidebar)]">
      {/* Brand header */}
      <div
        className={cn(
          'flex h-[var(--dg-topbar-height)] items-center border-b border-[var(--dg-border-subtle)]',
          compactDesktop ? 'justify-center px-2' : 'justify-between px-4',
        )}
      >
        <div className="flex items-center gap-2.5 overflow-hidden">
          <span
            aria-hidden="true"
            className="flex h-6 w-6 shrink-0 items-center justify-center rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] font-mono text-[12px] font-bold text-[var(--dg-accent)]"
          >
            D
          </span>
          {!compactDesktop && (
            <div className="min-w-0 leading-tight">
              <span className="block truncate text-[13px] font-semibold tracking-tight text-[var(--dg-text-primary)]">
                DocGen
              </span>
              <span className="block truncate font-mono text-[10px] text-[var(--dg-text-muted)]">
                {t('shell.brandSubtitle')}
              </span>
            </div>
          )}
        </div>

        <button
          type="button"
          onClick={() => setMobileNavOpen(false)}
          aria-label={t('shell.closeNav')}
          className="rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] lg:hidden"
        >
          <X className="h-4 w-4" />
        </button>

        {!compactDesktop && (
          <button
            type="button"
            onClick={toggleSidebarCollapsed}
            aria-label={t('shell.collapseSidebar')}
            title={`${t('shell.collapseSidebar')} (Ctrl+B)`}
            className="hidden rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)] lg:inline-flex"
          >
            <PanelLeftClose className="h-4 w-4" />
          </button>
        )}
      </div>

      {/* Expand button when collapsed on desktop */}
      {compactDesktop && (
        <div className="hidden justify-center border-b border-[var(--dg-border-subtle)] py-2 lg:flex">
          <button
            type="button"
            onClick={toggleSidebarCollapsed}
            aria-label={t('shell.expandSidebar')}
            title={`${t('shell.expandSidebar')} (Ctrl+B)`}
            className="rounded-[var(--dg-radius-sm)] p-1.5 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
          >
            <PanelLeftOpen className="h-4 w-4" />
          </button>
        </div>
      )}

      {/* Active project selector */}
      {!compactDesktop && (
        <div className="border-b border-[var(--dg-border-subtle)] p-3">
          <label
            htmlFor="active-project-select"
            className="mb-1.5 flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            <FolderGit2 aria-hidden="true" className="h-3.5 w-3.5" />
            {t('shell.currentProject')}
          </label>
          <select
            id="active-project-select"
            aria-label={t('shell.currentProject')}
            value={activeProjectId ?? ''}
            onChange={(event) => {
              const nextId = event.target.value || null;
              setActiveProjectId(nextId);
              if (nextId) {
                recordRecentProject(nextId);
              }
            }}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] px-2 text-[12px] text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)]"
          >
            <option value="">{t('common.allProjects')}</option>
            {projects.map((project) => (
              <option key={project.id} value={project.id}>
                {project.name}
              </option>
            ))}
          </select>
        </div>
      )}

      {/* Grouped Navigation */}
      <nav aria-label={t('shell.mainNav')} className="flex-1 overflow-y-auto px-2 py-3">
        <div className="space-y-4">
          {NAV_GROUPS.map((group) => (
            <div key={group.title}>
              {!compactDesktop && (
                <p className="mb-1 px-2 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                  {t(group.titleKey)}
                </p>
              )}
              <ul className="space-y-0.5">
                {group.items.map((item) => {
                  const Icon = item.icon;
                  const itemLabel = t(item.labelKey);
                  return (
                    <li key={item.path}>
                      <NavLink
                        to={item.path}
                        onClick={() => setMobileNavOpen(false)}
                        title={compactDesktop ? itemLabel : undefined}
                        aria-label={compactDesktop ? itemLabel : undefined}
                        className={({ isActive }) =>
                          cn(
                            'flex items-center rounded-[var(--dg-radius-md)] py-1.5 text-[13px] font-medium transition-colors',
                            compactDesktop
                              ? 'justify-center px-2'
                              : 'justify-between gap-2 px-2.5',
                            isActive
                              ? 'border border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)] text-[var(--dg-text-primary)]'
                              : 'border border-transparent text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]',
                          )
                        }
                      >
                        <span className="flex items-center gap-2.5 truncate">
                          <Icon aria-hidden="true" className="h-4 w-4 shrink-0" />
                          {!compactDesktop && <span className="truncate">{itemLabel}</span>}
                        </span>
                      </NavLink>
                    </li>
                  );
                })}
              </ul>
            </div>
          ))}
        </div>
      </nav>

      {/* CLI-first reminder footer */}
      <div className="border-t border-[var(--dg-border-subtle)] px-3 py-2.5 text-[11px] text-[var(--dg-text-muted)]">
        <div
          className={cn(
            'flex items-center gap-1.5 font-mono',
            compactDesktop ? 'justify-center' : '',
          )}
          title={t('shell.cliFirstFooter')}
        >
          <Terminal aria-hidden="true" className="h-3.5 w-3.5 shrink-0 text-[var(--dg-text-secondary)]" />
          {!compactDesktop && <span className="truncate">{t('shell.cliFirstFooter')}</span>}
        </div>
      </div>
    </div>
  );

  let mainContent: ReactNode = children;
  if (sessionStatus === 'exchanging') {
    mainContent = <LoadingState label={t('shell.sessionExchanging')} />;
  } else if (sessionStatus === 'unauthenticated') {
    mainContent = (
      <SessionExpiredState
        title={t('shell.sessionRejectedTitle')}
        message={isApiError(sessionError) ? sessionError.message : t('shell.sessionRejectedDesc')}
        traceId={isApiError(sessionError) ? sessionError.traceId : undefined}
      />
    );
  } else if (sessionStatus === 'ended') {
    mainContent = (
      <SessionExpiredState
        title={t('shell.sessionEndedTitle')}
        message={t('shell.sessionEndedDesc')}
      />
    );
  }

  return (
    <div className="flex h-full flex-col bg-[var(--dg-bg-canvas)] text-[var(--dg-text-primary)]">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-50 focus:rounded-[var(--dg-radius-md)] focus:border focus:border-[var(--dg-accent)] focus:bg-[var(--dg-bg-elevated)] focus:px-3 focus:py-1.5 focus:text-[12px] focus:font-medium focus:text-[var(--dg-text-primary)]"
      >
        {t('shell.skipToMain')}
      </a>

      {!import.meta.env.PROD && dataMode === 'demo' && <DemoModeBanner />}
      {!isOnline && <OfflineBanner />}

      <div className="flex min-h-0 flex-1">
        {/* Desktop Sidebar */}
        <aside
          className={cn(
            'hidden shrink-0 border-r border-[var(--dg-border-subtle)] transition-[width] duration-150 lg:block',
            sidebarCollapsed ? 'w-[var(--dg-sidebar-collapsed-width)]' : 'w-[var(--dg-sidebar-width)]',
          )}
        >
          {renderSidebar(sidebarCollapsed)}
        </aside>

        {/* Mobile Drawer */}
        {mobileNavOpen && (
          <div
            className="fixed inset-0 z-40 flex lg:hidden"
            role="dialog"
            aria-modal="true"
            aria-label={locale === 'pt-BR' ? 'Navegação' : 'Navigation'}
          >
            <div
              className="fixed inset-0 bg-[var(--dg-backdrop)]"
              onClick={() => setMobileNavOpen(false)}
              aria-hidden="true"
            />
            <aside className="relative z-50 w-[var(--dg-sidebar-width)] max-w-[85vw] border-r border-[var(--dg-border-default)]">
              {renderSidebar(false)}
            </aside>
          </div>
        )}

        {/* Main Workspace Column */}
        <div className="flex min-w-0 flex-1 flex-col">
          {/* Top bar with Breadcrumbs & Daily Workspace Controls */}
          <header className="flex h-[var(--dg-topbar-height)] shrink-0 items-center justify-between gap-2 border-b border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-3 sm:px-4">
            <div className="flex min-w-0 items-center gap-2">
              <button
                type="button"
                onClick={() => setMobileNavOpen(true)}
                aria-label={t('shell.openNav')}
                aria-expanded={mobileNavOpen}
                className="rounded-[var(--dg-radius-md)] p-1.5 text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] lg:hidden"
              >
                <Menu className="h-4 w-4" />
              </button>

              <nav
                aria-label="Breadcrumb"
                className="flex min-w-0 items-center gap-1.5 text-[12px]"
              >
                <span className="hidden text-[var(--dg-text-muted)] sm:inline">
                  {currentNav
                    ? t(`nav.group.${currentNav.group}` as TranslationKey)
                    : t('nav.group.Workspace')}
                </span>
                <ChevronRight
                  aria-hidden="true"
                  className="hidden h-3.5 w-3.5 text-[var(--dg-text-muted)] sm:inline"
                />
                {currentNav && location.pathname !== currentNav.path ? (
                  <>
                    <NavLink
                      to={currentNav.path}
                      className="text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)] hover:underline"
                    >
                      {t(currentNav.labelKey)}
                    </NavLink>
                    <ChevronRight
                      aria-hidden="true"
                      className="h-3.5 w-3.5 shrink-0 text-[var(--dg-text-muted)]"
                    />
                    <span className="truncate font-mono font-medium text-[var(--dg-text-primary)]">
                      {decodeURIComponent(location.pathname.slice(currentNav.path.length + 1))}
                    </span>
                  </>
                ) : (
                  <span className="truncate font-medium text-[var(--dg-text-primary)]">
                    {currentNav ? t(currentNav.labelKey) : t('nav.overview')}
                  </span>
                )}
              </nav>
            </div>

            <div className="flex shrink-0 items-center gap-1.5 sm:gap-2">
              {sessionStatus === 'ready' && (
                <button
                  type="button"
                  onClick={() => setCommandPaletteOpen(true)}
                  aria-label={t('shell.commandPaletteAria')}
                  className="inline-flex h-7 items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 text-[11px] text-[var(--dg-text-secondary)] transition-colors hover:border-[var(--dg-border-strong)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
                >
                  <Search aria-hidden="true" className="h-3.5 w-3.5" />
                  <span className="hidden md:inline">{t('shell.commandPaletteTrigger')}</span>
                  <kbd className="hidden rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-1 font-mono text-[10px] text-[var(--dg-text-muted)] md:inline">
                    Ctrl+K
                  </kbd>
                </button>
              )}

              <div className="hidden xl:flex items-center gap-1.5">
                {activeProject ? (
                  <Badge tone="accent" mono>
                    {t('common.projectPrefix', { name: activeProject.name })}
                  </Badge>
                ) : (
                  <Badge tone="neutral" mono>
                    {t('common.scopeAll')}
                  </Badge>
                )}
              </div>

              {!import.meta.env.PROD && dataMode === 'demo' && (
                <Badge tone="warning" mono className="hidden sm:inline-flex">
                  DEMO
                </Badge>
              )}

              {sessionStatus === 'ready' && (
                <button
                  type="button"
                  onClick={() => setNotificationsOpen(true)}
                  aria-label={t('shell.notificationsAria')}
                  title={t('shell.notificationsAria')}
                  className="relative inline-flex h-7 w-7 items-center justify-center rounded-[var(--dg-radius-md)] border border-transparent text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
                >
                  <Bell aria-hidden="true" className="h-3.5 w-3.5" />
                  {unreadCount > 0 && (
                    <span
                      aria-label={`${unreadCount}`}
                      className="absolute -right-0.5 -top-0.5 flex h-3.5 min-w-3.5 items-center justify-center rounded-full bg-[var(--dg-warning)] px-1 font-mono text-[9px] font-bold text-black"
                    >
                      {unreadCount > 9 ? '9+' : unreadCount}
                    </span>
                  )}
                </button>
              )}

              <Link
                to="/diagnostics"
                aria-label={t('shell.diagnosticsAria')}
                title={t('shell.diagnosticsAria')}
                className="hidden h-7 w-7 items-center justify-center rounded-[var(--dg-radius-md)] text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)] sm:inline-flex"
              >
                <Stethoscope aria-hidden="true" className="h-3.5 w-3.5" />
              </Link>

              {sessionStatus === 'ready' && (
                <button
                  type="button"
                  onClick={() => setOnboardingOpen(true)}
                  aria-label={t('shell.onboardingAria')}
                  title={t('shell.onboardingAria')}
                  className="hidden h-7 w-7 items-center justify-center rounded-[var(--dg-radius-md)] text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)] sm:inline-flex"
                >
                  <Sparkles aria-hidden="true" className="h-3.5 w-3.5" />
                </button>
              )}

              <button
                type="button"
                onClick={cycleTheme}
                aria-label={t('shell.themeAria', { current: themeLabel })}
                title={t('shell.themeAria', { current: themeLabel })}
                className="inline-flex h-7 w-7 items-center justify-center rounded-[var(--dg-radius-md)] text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
              >
                <ThemeIcon aria-hidden="true" className="h-3.5 w-3.5" />
              </button>

              <button
                type="button"
                onClick={toggleLocale}
                aria-label={t('shell.languageAria', { current: locale })}
                title={t('shell.languageAria', { current: locale })}
                className="inline-flex h-7 items-center gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] px-1.5 font-mono text-[10px] font-semibold text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
              >
                <Globe aria-hidden="true" className="h-3 w-3" />
                <span>{locale === 'pt-BR' ? 'PT' : 'EN'}</span>
              </button>
            </div>
          </header>

          {/* Main scrollable view */}
          <main
            id="main-content"
            tabIndex={-1}
            className="min-h-0 flex-1 overflow-y-auto px-4 py-4 outline-none sm:px-5 sm:py-5 lg:px-6"
          >
            <div className="mx-auto max-w-[1440px]">{mainContent}</div>
          </main>
        </div>
      </div>

      {/* Technical Status Bar */}
      <footer
        aria-label="System status bar"
        className="flex h-[var(--dg-statusbar-height)] shrink-0 items-center justify-between gap-4 border-t border-[var(--dg-border-subtle)] bg-[var(--dg-bg-sidebar)] px-4 font-mono text-[11px] text-[var(--dg-text-muted)]"
      >
        <div className="flex min-w-0 items-center gap-4">
          <span className="inline-flex items-center gap-1.5 truncate">
            <StatusDot
              tone={
                sessionStatus === 'unauthenticated' || sessionStatus === 'ended'
                  ? 'warning'
                  : overviewQuery.isError
                    ? 'danger'
                    : !import.meta.env.PROD && dataMode === 'demo'
                      ? 'warning'
                      : health
                        ? 'success'
                        : 'neutral'
              }
            />
            <span className="truncate">
              {t('shell.backendPrefix')}{' '}
              {sessionStatus === 'unauthenticated' || sessionStatus === 'ended'
                ? t('shell.backendSessionClosed')
                : overviewQuery.isError
                  ? t('shell.backendUnavailable')
                  : !import.meta.env.PROD && dataMode === 'demo'
                    ? locale === 'pt-BR'
                      ? 'dados de demonstração'
                      : 'demo fixtures'
                    : health
                      ? health.status.toLowerCase()
                      : t('shell.backendChecking')}
            </span>
          </span>

          <span className="hidden items-center gap-1.5 sm:inline-flex">
            <StatusDot
              tone={sseTone(sseState)}
              active={sseState === 'connecting' || sseState === 'reconnecting'}
            />
            <span>{sseLabel(sseState, sseReconnectAttempt)}</span>
          </span>
        </div>

        <div className="flex shrink-0 items-center gap-4">
          {health && (
            <>
              <span className="hidden md:inline">
                AI: {health.provider.provider} ({health.provider.selectedModel ?? 'none'})
              </span>
              <span className="hidden lg:inline">
                Memory: H2 {health.memory.operationalH2.status.toLowerCase()} · Obsidian{' '}
                {health.memory.obsidianVault.connected ? 'connected' : 'optional/disconnected'}
              </span>
            </>
          )}
          {dataMode === 'live' && sessionStatus === 'ready' && health && (
            <button
              type="button"
              onClick={() => setConfirmEndSessionOpen(true)}
              className="inline-flex items-center gap-1 rounded-[var(--dg-radius-sm)] px-1.5 py-0.5 text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]"
            >
              <LogOut aria-hidden="true" className="h-3 w-3" />
              <span>{t('shell.endSession')}</span>
            </button>
          )}
        </div>
      </footer>

      {sessionStatus === 'ready' && (
        <>
          <CommandPalette open={commandPaletteOpen} onOpenChange={setCommandPaletteOpen} />
          <NotificationCenter
            open={notificationsOpen}
            onOpenChange={setNotificationsOpen}
            notifications={notifications}
            onMarkRead={handleMarkNotificationRead}
            onMarkAllRead={handleMarkAllNotificationsRead}
            onClearAll={handleClearNotifications}
          />
          <FirstRunWizard open={onboardingOpen} onOpenChange={setOnboardingOpen} />
        </>
      )}

      <ConfirmDialog
        open={confirmEndSessionOpen}
        onOpenChange={setConfirmEndSessionOpen}
        title={t('shell.endSessionTitle')}
        description={t('shell.endSessionDesc')}
        confirmLabel={t('shell.endSessionConfirm')}
        destructive
        pending={endingSession}
        onConfirm={() => void handleConfirmEndSession()}
      />
    </div>
  );
}
