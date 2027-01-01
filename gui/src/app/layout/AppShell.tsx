import { ChevronRight, FolderGit2, LogOut, Menu, Terminal, X } from 'lucide-react';
import { useEffect, useState, type ReactNode } from 'react';
import { NavLink, useLocation } from 'react-router-dom';
import {
  DemoModeBanner,
  LoadingState,
  OfflineBanner,
  SessionExpiredState,
} from '@/components/feedback/StateViews';
import { StatusDot, type StatusDotTone } from '@/components/shared/StatusDot';
import { Badge } from '@/components/ui/Badge';
import { ConfirmDialog } from '@/components/ui/ConfirmDialog';
import { useWorkspace } from '@/app/providers/AppProviders';
import { findNavItem, NAV_GROUPS } from '@/app/router/navigation';
import { useOverview } from '@/hooks/useOverview';
import { cn } from '@/lib/cn';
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

function sseLabel(state: SseConnectionState, attempt: number): string {
  switch (state) {
    case 'connected':
      return 'SSE: connected';
    case 'connecting':
      return 'SSE: connecting';
    case 'reconnecting':
      return `SSE: reconnecting (#${attempt})`;
    case 'demo_static':
      return 'SSE: static demo';
    case 'unavailable':
      return 'SSE: unavailable';
    case 'disconnected':
      return 'SSE: disconnected';
    default:
      return 'SSE: idle';
  }
}

export function AppShell({ children }: { children: ReactNode }) {
  const location = useLocation();
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [confirmEndSessionOpen, setConfirmEndSessionOpen] = useState(false);
  const [endingSession, setEndingSession] = useState(false);
  const {
    dataMode,
    activeProjectId,
    setActiveProjectId,
    sseState,
    sseReconnectAttempt,
    isOnline,
    sessionStatus,
    sessionError,
    endSession,
  } = useWorkspace();

  const overviewQuery = useOverview();
  const projects = overviewQuery.data?.data.projects ?? [];
  const health = overviewQuery.data?.data.health;
  const activeProject = projects.find((project) => project.id === activeProjectId) ?? null;

  const currentNav = findNavItem(location.pathname);

  // Allow keyboard users to dismiss the mobile navigation drawer with Escape.
  useEffect(() => {
    if (!mobileNavOpen) return;
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setMobileNavOpen(false);
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [mobileNavOpen]);

  async function handleConfirmEndSession() {
    setEndingSession(true);
    try {
      await endSession();
    } finally {
      setEndingSession(false);
      setConfirmEndSessionOpen(false);
    }
  }

  const sidebarContent = (
    <div className="flex h-full flex-col bg-[var(--dg-bg-sidebar)]">
      {/* Brand header */}
      <div className="flex h-[var(--dg-topbar-height)] items-center justify-between border-b border-[var(--dg-border-subtle)] px-4">
        <div className="flex items-center gap-2.5">
          <span
            aria-hidden="true"
            className="flex h-6 w-6 items-center justify-center rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] font-mono text-[12px] font-bold text-[var(--dg-accent)]"
          >
            D
          </span>
          <div className="leading-tight">
            <span className="block text-[13px] font-semibold tracking-tight text-[var(--dg-text-primary)]">
              DocGen
            </span>
            <span className="block font-mono text-[10px] text-[var(--dg-text-muted)]">
              local console
            </span>
          </div>
        </div>
        <button
          type="button"
          onClick={() => setMobileNavOpen(false)}
          aria-label="Close navigation menu"
          className="rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] lg:hidden"
        >
          <X className="h-4 w-4" />
        </button>
      </div>

      {/* Active project selector */}
      <div className="border-b border-[var(--dg-border-subtle)] p-3">
        <label
          htmlFor="active-project-select"
          className="mb-1.5 flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
        >
          <FolderGit2 aria-hidden="true" className="h-3.5 w-3.5" />
          Current Project
        </label>
        <select
          id="active-project-select"
          aria-label="Current Project"
          value={activeProjectId ?? ''}
          onChange={(event) => setActiveProjectId(event.target.value || null)}
          className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] px-2 text-[12px] text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)]"
        >
          <option value="">All workspace projects</option>
          {projects.map((project) => (
            <option key={project.id} value={project.id}>
              {project.name}
            </option>
          ))}
        </select>
      </div>

      {/* Grouped Navigation */}
      <nav aria-label="Main navigation" className="flex-1 overflow-y-auto px-2.5 py-3">
        <div className="space-y-4">
          {NAV_GROUPS.map((group) => (
            <div key={group.title}>
              <p className="mb-1 px-2 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                {group.title}
              </p>
              <ul className="space-y-0.5">
                {group.items.map((item) => {
                  const Icon = item.icon;
                  return (
                    <li key={item.path}>
                      <NavLink
                        to={item.path}
                        onClick={() => setMobileNavOpen(false)}
                        className={({ isActive }) =>
                          cn(
                            'flex items-center justify-between gap-2 rounded-[var(--dg-radius-md)] px-2.5 py-1.5 text-[13px] font-medium transition-colors',
                            isActive
                              ? 'bg-[var(--dg-accent-bg)] text-[var(--dg-text-primary)] border border-[var(--dg-accent-border)]'
                              : 'border border-transparent text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]',
                          )
                        }
                      >
                        <span className="flex items-center gap-2.5 truncate">
                          <Icon aria-hidden="true" className="h-4 w-4 shrink-0" />
                          <span className="truncate">{item.label}</span>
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
        <div className="flex items-center gap-1.5 font-mono">
          <Terminal aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-text-secondary)]" />
          <span>CLI-first · Local-only</span>
        </div>
      </div>
    </div>
  );

  let mainContent: ReactNode = children;
  if (sessionStatus === 'exchanging') {
    mainContent = <LoadingState label="Establishing local DocGen session…" />;
  } else if (sessionStatus === 'unauthenticated') {
    mainContent = (
      <SessionExpiredState
        title="Launch Code Rejected or Expired"
        message={
          isApiError(sessionError)
            ? sessionError.message
            : 'Could not establish a local DocGen session from the launch code.'
        }
        traceId={isApiError(sessionError) ? sessionError.traceId : undefined}
      />
    );
  } else if (sessionStatus === 'ended') {
    mainContent = (
      <SessionExpiredState
        title="Local Session Ended"
        message="You ended this local GUI session. Run docgen ui in your terminal whenever you want to open a new session."
      />
    );
  }

  return (
    <div className="flex h-full flex-col bg-[var(--dg-bg-canvas)] text-[var(--dg-text-primary)]">
      <a
        href="#main-content"
        className="sr-only focus:not-sr-only focus:fixed focus:left-3 focus:top-3 focus:z-50 focus:rounded-[var(--dg-radius-md)] focus:border focus:border-[var(--dg-accent)] focus:bg-[var(--dg-bg-elevated)] focus:px-3 focus:py-1.5 focus:text-[12px] focus:font-medium focus:text-[var(--dg-text-primary)]"
      >
        Skip to main content
      </a>

      {!import.meta.env.PROD && dataMode === 'demo' && <DemoModeBanner />}
      {!isOnline && <OfflineBanner />}

      <div className="flex min-h-0 flex-1">
        {/* Desktop Sidebar */}
        <aside className="hidden w-[var(--dg-sidebar-width)] shrink-0 border-r border-[var(--dg-border-subtle)] lg:block">
          {sidebarContent}
        </aside>

        {/* Mobile Drawer */}
        {mobileNavOpen && (
          <div
            className="fixed inset-0 z-40 flex lg:hidden"
            role="dialog"
            aria-modal="true"
            aria-label="Navigation"
          >
            <div
              className="fixed inset-0 bg-black/60"
              onClick={() => setMobileNavOpen(false)}
              aria-hidden="true"
            />
            <aside className="relative z-50 w-[var(--dg-sidebar-width)] max-w-[85vw] border-r border-[var(--dg-border-default)]">
              {sidebarContent}
            </aside>
          </div>
        )}

        {/* Main Workspace Column */}
        <div className="flex min-w-0 flex-1 flex-col">
          {/* Top bar with Breadcrumbs */}
          <header className="flex h-[var(--dg-topbar-height)] shrink-0 items-center justify-between gap-3 border-b border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-4">
            <div className="flex min-w-0 items-center gap-2.5">
              <button
                type="button"
                onClick={() => setMobileNavOpen(true)}
                aria-label="Open navigation menu"
                aria-expanded={mobileNavOpen}
                className="rounded-[var(--dg-radius-md)] p-1.5 text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)] lg:hidden"
              >
                <Menu className="h-4 w-4" />
              </button>

              <nav
                aria-label="Breadcrumb"
                className="flex min-w-0 items-center gap-1.5 text-[12px]"
              >
                <span className="text-[var(--dg-text-muted)]">
                  {currentNav?.group ?? 'Workspace'}
                </span>
                <ChevronRight
                  aria-hidden="true"
                  className="h-3.5 w-3.5 text-[var(--dg-text-muted)]"
                />
                {currentNav && location.pathname !== currentNav.path ? (
                  <>
                    <NavLink
                      to={currentNav.path}
                      className="text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)] hover:underline"
                    >
                      {currentNav.label}
                    </NavLink>
                    <ChevronRight
                      aria-hidden="true"
                      className="h-3.5 w-3.5 text-[var(--dg-text-muted)]"
                    />
                    <span className="truncate font-mono font-medium text-[var(--dg-text-primary)]">
                      {decodeURIComponent(location.pathname.slice(currentNav.path.length + 1))}
                    </span>
                  </>
                ) : (
                  <span className="truncate font-medium text-[var(--dg-text-primary)]">
                    {currentNav?.label ?? 'Overview'}
                  </span>
                )}
              </nav>
            </div>

            <div className="flex shrink-0 items-center gap-2">
              {activeProject ? (
                <Badge tone="accent" mono>
                  project: {activeProject.name}
                </Badge>
              ) : (
                <Badge tone="neutral" mono>
                  scope: all projects
                </Badge>
              )}
              {!import.meta.env.PROD && dataMode === 'demo' && (
                <Badge tone="warning" mono>
                  DEMO
                </Badge>
              )}
            </div>
          </header>

          {/* Main scrollable view */}
          <main
            id="main-content"
            tabIndex={-1}
            className="min-h-0 flex-1 overflow-y-auto px-5 py-5 outline-none lg:px-6"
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
          <span className="inline-flex items-center gap-1.5">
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
            <span>
              Backend:{' '}
              {sessionStatus === 'unauthenticated' || sessionStatus === 'ended'
                ? 'session closed'
                : overviewQuery.isError
                  ? 'unavailable'
                  : !import.meta.env.PROD && dataMode === 'demo'
                    ? 'demo fixtures'
                    : health
                      ? health.status.toLowerCase()
                      : 'checking'}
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
              <span>End session</span>
            </button>
          )}
        </div>
      </footer>

      <ConfirmDialog
        open={confirmEndSessionOpen}
        onOpenChange={setConfirmEndSessionOpen}
        title="End local GUI session?"
        description="This clears your local session cookie (DELETE /api/v1/session). You will need to run `docgen ui` again to open a new authenticated session."
        confirmLabel="End Session"
        destructive
        pending={endingSession}
        onConfirm={() => void handleConfirmEndSession()}
      />
    </div>
  );
}
