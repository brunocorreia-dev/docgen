import {
  Activity,
  Boxes,
  CheckSquare,
  Cpu,
  Database,
  FolderGit2,
  FolderPlus,
  RefreshCw,
  ShieldAlert,
  Sparkles,
  Stethoscope,
} from 'lucide-react';
import { Link } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { StatusDot, type StatusDotTone } from '@/components/shared/StatusDot';
import { TaskStateBadge } from '@/components/shared/TaskStateBadge';
import { Alert } from '@/components/ui/Alert';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { useOverview } from '@/hooks/useOverview';
import { formatDurationMs, formatShortTimestamp } from '@/lib/format';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import { isApiError } from '@/services/api/errors';
import type { AgentRuntimeState } from '@/types/domain';

function agentTone(state: AgentRuntimeState): StatusDotTone {
  switch (state) {
    case 'WORKING':
      return 'info';
    case 'IDLE':
      return 'neutral';
    case 'ERROR':
      return 'danger';
    case 'UNAVAILABLE':
      return 'warning';
  }
}

export function OverviewPage() {
  const {
    activeProjectId,
    setActiveProjectId,
    baseUrl,
    dataMode,
    sseState,
    reconnectSse,
  } = useWorkspace();
  const { locale, preferences, recordRecentProject, setOnboardingOpen, t } = useUiPreferences();
  const overviewQuery = useOverview();

  if (overviewQuery.isPending) {
    return (
      <div>
        <PageHeader
          title={t('overview.title')}
          description="Operational snapshot of projects, tasks, executions, agents, memory, and local AI runtime."
        />
        <LoadingState label="Loading workspace overview…" />
      </div>
    );
  }

  if (overviewQuery.isError) {
    return (
      <div>
        <PageHeader
          title={t('overview.title')}
          description="Operational snapshot of projects, tasks, executions, agents, memory, and local AI runtime."
        />
        {isApiError(overviewQuery.error) &&
        overviewQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={overviewQuery.error.message}
            onRetry={() => void overviewQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load workspace overview"
            error={overviewQuery.error}
            onRetry={() => void overviewQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const snapshot = overviewQuery.data.data;
  const activeProject =
    snapshot.projects.find((project) => project.id === activeProjectId) ?? null;

  const filteredTasks = activeProject
    ? snapshot.recentTasks.filter((task) => task.projectId === activeProject.id)
    : snapshot.recentTasks;

  const filteredExecutions = activeProject
    ? snapshot.activeExecutions.filter((exec) => exec.projectId === activeProject.id)
    : snapshot.activeExecutions;

  const filteredActivity = activeProject
    ? snapshot.recentActivity.filter(
        (item) => item.projectId === null || item.projectId === activeProject.id,
      )
    : snapshot.recentActivity;

  const waitingApprovalTasks = filteredTasks.filter(
    (task) => task.status === 'WAITING_APPROVAL',
  );
  const waitingApprovalCount = waitingApprovalTasks.length;

  const recentProjects = preferences.recentProjectIds
    .map((id) => snapshot.projects.find((project) => project.id === id))
    .filter((p): p is NonNullable<typeof p> => Boolean(p))
    .slice(0, 3);

  const sseDisconnected =
    dataMode === 'live' && (sseState === 'disconnected' || sseState === 'unavailable');

  return (
    <div className="space-y-5">
      <PageHeader
        title={t('overview.title')}
        description={
          activeProject
            ? `Scoped to project ${activeProject.name} (${activeProject.repositoryPath})`
            : locale === 'pt-BR'
              ? 'Status operacional de todos os projetos locais cadastrados.'
              : 'Operational status across all registered local projects.'
        }
        actions={
          <>
            {!import.meta.env.PROD && dataMode === 'demo' && (
              <Badge tone="warning" mono>
                FIXTURE DATA
              </Badge>
            )}
            <Button
              size="sm"
              variant="secondary"
              onClick={() => void overviewQuery.refetch()}
              disabled={overviewQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${overviewQuery.isFetching ? 'animate-spin' : ''}`}
              />
              {t('common.refresh')}
            </Button>
          </>
        }
      />

      {/* First-Run Onboarding Prompt when workspace has zero projects */}
      {snapshot.projects.length === 0 && (
        <Alert
          tone="info"
          title={t('onboarding.bannerTitle')}
          action={
            <Button size="sm" variant="primary" onClick={() => setOnboardingOpen(true)}>
              <Sparkles aria-hidden="true" className="h-3.5 w-3.5" />
              {t('onboarding.bannerAction')}
            </Button>
          }
        >
          {t('onboarding.bannerDesc')}
        </Alert>
      )}

      {/* Honest degradation banners for SSE disconnect or offline Ollama */}
      {sseDisconnected && (
        <Alert
          tone="warning"
          title={t('shell.sseDisconnected')}
          action={
            <Button size="sm" variant="secondary" onClick={reconnectSse}>
              {t('common.reconnect')}
            </Button>
          }
        >
          {t('executions.staleWarning')}
        </Alert>
      )}

      {snapshot.health.provider.status !== 'AVAILABLE' && (
        <Alert
          tone="warning"
          title={`AI Provider (${snapshot.health.provider.provider}): ${snapshot.health.provider.status}`}
          action={
            <Link
              to="/diagnostics"
              className="inline-flex h-7 items-center gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:bg-[var(--dg-bg-subtle)]"
            >
              <Stethoscope aria-hidden="true" className="h-3.5 w-3.5" />
              {t('overview.runDiagnostics')}
            </Link>
          }
        >
          {t('onboarding.step5.unavailable')}
        </Alert>
      )}

      {/* Quick Operational Actions Strip */}
      <div
        aria-label={t('overview.quickActions')}
        className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-3.5 py-2.5"
      >
        <div className="flex flex-wrap items-center gap-2">
          <Link
            to="/projects"
            className="inline-flex h-7 items-center gap-1.5 rounded-[var(--dg-radius-md)] bg-[var(--dg-accent)] px-2.5 text-[12px] font-medium text-white hover:bg-[var(--dg-accent-hover)]"
          >
            <FolderPlus aria-hidden="true" className="h-3.5 w-3.5" />
            {t('overview.addProject')}
          </Link>
          <Link
            to="/tasks"
            className="inline-flex h-7 items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:bg-[var(--dg-bg-subtle)]"
          >
            <CheckSquare aria-hidden="true" className="h-3.5 w-3.5" />
            {t('overview.newTask')}
          </Link>
          <Link
            to="/approvals"
            className="inline-flex h-7 items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:bg-[var(--dg-bg-subtle)]"
          >
            <ShieldAlert aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-warning)]" />
            {t('overview.viewApprovals')}
            {waitingApprovalCount > 0 && (
              <Badge tone="warning" mono>
                {waitingApprovalCount}
              </Badge>
            )}
          </Link>
          <Link
            to="/architecture"
            className="inline-flex h-7 items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:bg-[var(--dg-bg-subtle)]"
          >
            <Boxes aria-hidden="true" className="h-3.5 w-3.5" />
            {t('overview.exploreArch')}
          </Link>
          <Link
            to="/memory"
            className="inline-flex h-7 items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:bg-[var(--dg-bg-subtle)]"
          >
            <Database aria-hidden="true" className="h-3.5 w-3.5" />
            {t('overview.openMemory')}
          </Link>
          <Link
            to="/diagnostics"
            className="inline-flex h-7 items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:bg-[var(--dg-bg-subtle)]"
          >
            <Stethoscope aria-hidden="true" className="h-3.5 w-3.5" />
            {t('overview.runDiagnostics')}
          </Link>
        </div>
        <span className="text-[11px] text-[var(--dg-text-muted)]">
          {t('overview.scopePageNote')}
        </span>
      </div>

      {/* Continue Working strip when there are pending approvals or recent projects */}
      {(waitingApprovalTasks.length > 0 || recentProjects.length > 0) && (
        <Panel title={t('overview.continueWorking')}>
          <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2 lg:grid-cols-3">
            {waitingApprovalTasks.slice(0, 2).map((task) => (
              <Link
                key={task.id}
                to={`/tasks/${task.id}`}
                className="flex flex-col justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]/50 p-3 transition-colors hover:border-[var(--dg-warning)]"
              >
                <div className="flex items-center justify-between gap-2">
                  <TaskStateBadge status={task.status} />
                  <span className="font-mono text-[10px] text-[var(--dg-text-muted)]">
                    {formatShortTimestamp(task.updatedAt, locale)}
                  </span>
                </div>
                <p className="truncate text-[12px] font-semibold text-[var(--dg-text-primary)]">
                  {task.title}
                </p>
                <span className="text-[11px] font-medium text-[var(--dg-accent)]">
                  {t('approvals.reviewAndDecide')} →
                </span>
              </Link>
            ))}
            {recentProjects.map((project) => (
              <Link
                key={project.id}
                to={`/projects/${project.id}`}
                onClick={() => {
                  setActiveProjectId(project.id);
                  recordRecentProject(project.id);
                }}
                className="flex flex-col justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 transition-colors hover:border-[var(--dg-accent)]"
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="truncate text-[12px] font-semibold text-[var(--dg-text-primary)]">
                    {project.name}
                  </span>
                  <Badge
                    tone={project.repositoryStatus === 'AVAILABLE' ? 'success' : 'danger'}
                    mono
                  >
                    {project.repositoryStatus}
                  </Badge>
                </div>
                <p className="truncate font-mono text-[11px] text-[var(--dg-text-muted)]">
                  {project.detectedStack.slice(0, 3).join(' · ') || project.analysisStatus}
                </p>
              </Link>
            ))}
          </div>
        </Panel>
      )}

      {/* Row 1: Operational Environment Status (Current Project, AI Provider, Memory) */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
        {/* Current Project */}
        <Panel
          title="Current Project"
          subtitle={activeProject ? 'Selected workspace context' : 'Workspace-wide view'}
          action={
            <FolderGit2 aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />
          }
        >
          {activeProject ? (
            <div className="space-y-2.5">
              <div className="flex items-center justify-between gap-2">
                <span className="truncate text-[14px] font-semibold text-[var(--dg-text-primary)]">
                  {activeProject.name}
                </span>
                <Badge
                  tone={activeProject.repositoryStatus === 'AVAILABLE' ? 'success' : 'danger'}
                  mono
                >
                  {activeProject.repositoryStatus}
                </Badge>
              </div>
              <p className="truncate font-mono text-[11px] text-[var(--dg-text-muted)]">
                {activeProject.repositoryPath}
              </p>
              <div className="flex flex-wrap gap-1.5">
                <Badge tone="neutral" mono>
                  analysis: {activeProject.analysisStatus}
                </Badge>
                {activeProject.detectedStack.map((tech) => (
                  <Badge key={tech} tone="info">
                    {tech}
                  </Badge>
                ))}
              </div>
            </div>
          ) : (
            <div className="space-y-2">
              <p className="text-[13px] text-[var(--dg-text-secondary)]">
                Showing <span className="font-mono text-[var(--dg-text-primary)]">{snapshot.projects.length}</span>{' '}
                registered project(s). Select a project in the sidebar or list below to scope this view.
              </p>
              {waitingApprovalCount > 0 && (
                <Link to="/approvals" className="inline-block">
                  <Badge tone="warning" mono>
                    {waitingApprovalCount} task(s) WAITING_APPROVAL
                  </Badge>
                </Link>
              )}
            </div>
          )}
        </Panel>

        {/* AI Provider (via Backend) */}
        <Panel
          title="AI Provider"
          subtitle="Accessed exclusively via local Backend"
          action={<Cpu aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          <div className="space-y-2.5">
            <div className="flex items-center justify-between gap-2">
              <span className="text-[13px] font-medium text-[var(--dg-text-primary)]">
                {snapshot.health.provider.provider}
              </span>
              <Badge
                tone={
                  snapshot.health.provider.status === 'AVAILABLE'
                    ? 'success'
                    : snapshot.health.provider.status === 'DEGRADED'
                      ? 'warning'
                      : 'danger'
                }
                mono
              >
                {snapshot.health.provider.status}
              </Badge>
            </div>
            <dl className="grid grid-cols-2 gap-2 text-[12px]">
              <div>
                <dt className="text-[var(--dg-text-muted)]">Selected model</dt>
                <dd className="truncate font-mono text-[var(--dg-text-primary)]">
                  {snapshot.health.provider.selectedModel ?? 'None configured'}
                </dd>
              </div>
              <div>
                <dt className="text-[var(--dg-text-muted)]">Installed models</dt>
                <dd className="font-mono tabular-nums text-[var(--dg-text-primary)]">
                  {snapshot.health.provider.installedModelsCount}
                </dd>
              </div>
            </dl>
            {snapshot.health.provider.message && (
              <p className="text-[11px] text-[var(--dg-text-muted)]">
                {snapshot.health.provider.message}
              </p>
            )}
          </div>
        </Panel>

        {/* Memory Status (Operational H2 vs Optional Obsidian) */}
        <Panel
          title="Persistent Memory"
          subtitle="Operational store vs. external Markdown vault"
          action={<Database aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          <div className="space-y-2.5 text-[12px]">
            <div className="flex items-center justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-2.5 py-2">
              <div className="min-w-0">
                <div className="flex items-center gap-1.5">
                  <Badge tone="info" mono>
                    H2 · Operational
                  </Badge>
                  <span className="font-mono tabular-nums text-[var(--dg-text-secondary)]">
                    {snapshot.health.memory.operationalH2.entryCount} entries
                  </span>
                </div>
              </div>
              <Badge
                tone={
                  snapshot.health.memory.operationalH2.status === 'HEALTHY'
                    ? 'success'
                    : 'danger'
                }
                mono
              >
                {snapshot.health.memory.operationalH2.status}
              </Badge>
            </div>

            <div className="flex items-center justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-2.5 py-2">
              <div className="min-w-0">
                <div className="flex items-center gap-1.5">
                  <Badge tone="accent" mono>
                    Vault · Markdown
                  </Badge>
                  <span className="text-[11px] text-[var(--dg-text-muted)]">
                    Obsidian (optional)
                  </span>
                </div>
                {snapshot.health.memory.obsidianVault.vaultPath && (
                  <p className="mt-1 truncate font-mono text-[11px] text-[var(--dg-text-muted)]">
                    {snapshot.health.memory.obsidianVault.vaultPath}
                  </p>
                )}
              </div>
              <Badge
                tone={snapshot.health.memory.obsidianVault.connected ? 'success' : 'neutral'}
                mono
              >
                {snapshot.health.memory.obsidianVault.connected ? 'CONNECTED' : 'DISCONNECTED'}
              </Badge>
            </div>
          </div>
        </Panel>
      </div>

      {/* Row 2: Recent Tasks & Active Executions */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
        <Panel
          className="xl:col-span-2"
          title="Recent Tasks"
          subtitle="Exact lifecycle states reported by Backend"
          action={
            <Link
              to="/tasks"
              className="text-[12px] font-medium text-[var(--dg-accent)] hover:underline"
            >
              View all tasks
            </Link>
          }
        >
          {filteredTasks.length === 0 ? (
            <EmptyState
              title="No tasks found"
              description="No tasks are registered for the current project scope. Create one via the CLI or once the Tasks workflow is connected."
            />
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full border-collapse text-left text-[12px]">
                <thead>
                  <tr className="border-b border-[var(--dg-border-subtle)] text-[11px] uppercase tracking-wider text-[var(--dg-text-muted)]">
                    <th className="py-2 pr-3 font-medium">ID</th>
                    <th className="py-2 pr-3 font-medium">Task</th>
                    <th className="py-2 pr-3 font-medium">State</th>
                    <th className="py-2 pr-3 font-medium">Agent</th>
                    <th className="py-2 text-right font-medium">Updated</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                  {filteredTasks.map((task) => (
                    <tr key={task.id} className="hover:bg-[var(--dg-bg-subtle)]/50">
                      <td className="py-2.5 pr-3 font-mono text-[var(--dg-text-secondary)]">
                        <Link
                          to={`/tasks/${task.id}`}
                          className="hover:text-[var(--dg-accent)] hover:underline"
                        >
                          {task.id}
                        </Link>
                      </td>
                      <td className="py-2.5 pr-3">
                        <Link
                          to={`/tasks/${task.id}`}
                          className="font-medium text-[var(--dg-text-primary)] hover:text-[var(--dg-accent)] hover:underline"
                        >
                          {task.title}
                        </Link>
                        <div className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                          <Link
                            to={`/projects/${task.projectId}`}
                            className="hover:text-[var(--dg-text-secondary)] hover:underline"
                          >
                            {task.projectName}
                          </Link>
                        </div>
                      </td>
                      <td className="py-2.5 pr-3">
                        <TaskStateBadge status={task.status} />
                      </td>
                      <td className="py-2.5 pr-3 font-mono text-[var(--dg-text-secondary)]">
                        {task.activeAgent ?? '—'}
                      </td>
                      <td className="py-2.5 text-right font-mono tabular-nums text-[var(--dg-text-muted)]">
                        {formatShortTimestamp(task.updatedAt)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </Panel>

        <Panel
          title="Active Executions"
          subtitle="Running operations reported by Backend"
          action={
            <Link
              to="/executions"
              className="text-[12px] font-medium text-[var(--dg-accent)] hover:underline"
            >
              View all
            </Link>
          }
        >
          {filteredExecutions.length === 0 ? (
            <EmptyState
              title="No active executions"
              description="All agents are currently idle for this project scope."
            />
          ) : (
            <ul className="space-y-2.5">
              {filteredExecutions.map((execution) => (
                <li
                  key={execution.id}
                  className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3"
                >
                  <div className="flex items-center justify-between gap-2">
                    <Link
                      to={`/executions/${execution.id}`}
                      className="font-mono text-[12px] font-medium text-[var(--dg-text-primary)] hover:text-[var(--dg-accent)] hover:underline"
                    >
                      {execution.id}
                    </Link>
                    <Badge
                      tone={execution.status === 'RUNNING' ? 'info' : 'neutral'}
                      mono
                    >
                      {execution.status}
                    </Badge>
                  </div>
                  <p className="mt-1 text-[12px] text-[var(--dg-text-primary)]">
                    {execution.taskTitle}
                  </p>
                  <div className="mt-1.5 flex flex-wrap items-center gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                    <Link
                      to={`/tasks/${execution.taskId}`}
                      className="hover:text-[var(--dg-accent)] hover:underline"
                    >
                      {execution.taskId}
                    </Link>
                    <span>·</span>
                    <span>{execution.agent}</span>
                    <span>·</span>
                    <span className="tabular-nums">{formatDurationMs(execution.durationMs)}</span>
                  </div>
                  {execution.summary && (
                    <p className="mt-1.5 text-[11px] text-[var(--dg-text-secondary)]">
                      {execution.summary}
                    </p>
                  )}
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>

      {/* Row 3: Agents, Registered Projects, Recent Activity */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
        {/* Specialized Agents */}
        <Panel
          title="Agents"
          subtitle="Actual runtime state of specialized agents"
          action={
            <Link
              to="/agents"
              className="text-[12px] font-medium text-[var(--dg-accent)] hover:underline"
            >
              Inspect
            </Link>
          }
        >
          {snapshot.agents.length === 0 ? (
            <EmptyState
              title="Agent runtime arrives in Backend phase B7"
              description="GET /api/v1/agents is marked planned in OpenAPI 0.2.0-draft. No simulated agent activity is shown in live mode."
            />
          ) : (
            <ul className="divide-y divide-[var(--dg-border-subtle)]">
              {snapshot.agents.map((agent) => (
                <li key={agent.role} className="py-2 first:pt-0 last:pb-0">
                  <div className="flex items-center justify-between gap-2">
                    <div className="flex items-center gap-2">
                      <StatusDot
                        tone={agentTone(agent.state)}
                        active={agent.state === 'WORKING'}
                      />
                      <span className="text-[12px] font-medium text-[var(--dg-text-primary)]">
                        {agent.role}
                      </span>
                    </div>
                    <Badge
                      tone={
                        agent.state === 'WORKING'
                          ? 'info'
                          : agent.state === 'ERROR'
                            ? 'danger'
                            : 'neutral'
                      }
                      mono
                    >
                      {agent.state}
                    </Badge>
                  </div>
                  <p className="mt-0.5 text-[11px] text-[var(--dg-text-muted)]">
                    {agent.currentActivity ?? agent.lastResult ?? agent.responsibility}
                  </p>
                </li>
              ))}
            </ul>
          )}
        </Panel>

        {/* Registered Projects */}
        <Panel
          title="Registered Projects"
          subtitle="Select a project to scope operational views"
          action={
            <Link
              to="/projects"
              className="text-[12px] font-medium text-[var(--dg-accent)] hover:underline"
            >
              Manage
            </Link>
          }
        >
          {snapshot.projects.length === 0 ? (
            <EmptyState
              title="No projects registered"
              description="Register a local repository in Projects or via the DocGen CLI."
            />
          ) : (
            <ul className="space-y-2">
              {snapshot.projects.map((project) => {
                const isSelected = project.id === activeProjectId;
                return (
                  <li key={project.id}>
                    <button
                      type="button"
                      onClick={() =>
                        setActiveProjectId(isSelected ? null : project.id)
                      }
                      className={`w-full rounded-[var(--dg-radius-md)] border p-3 text-left transition-colors cursor-pointer ${
                        isSelected
                          ? 'border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)]'
                          : 'border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] hover:border-[var(--dg-border-default)]'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-[13px] font-medium text-[var(--dg-text-primary)]">
                          {project.name}
                        </span>
                        <Badge
                          tone={project.analysisStatus === 'ANALYZED' ? 'success' : 'neutral'}
                          mono
                        >
                          {project.analysisStatus}
                        </Badge>
                      </div>
                      <p className="mt-1 truncate font-mono text-[11px] text-[var(--dg-text-muted)]">
                        {project.repositoryPath}
                      </p>
                      <div className="mt-2 flex flex-wrap gap-1">
                        {project.detectedStack.slice(0, 4).map((tech) => (
                          <Badge key={tech} tone="neutral">
                            {tech}
                          </Badge>
                        ))}
                      </div>
                    </button>
                  </li>
                );
              })}
            </ul>
          )}
        </Panel>

        {/* Recent Activity */}
        <Panel
          title="Recent Activity"
          subtitle="Chronological operational events"
          action={<Activity aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {filteredActivity.length === 0 ? (
            <EmptyState
              title="No recent activity"
              description="Operational events from tasks, executions, reviews, and memory appear here."
            />
          ) : (
            <ul className="space-y-2.5">
              {filteredActivity.map((item) => (
                <li
                  key={item.id}
                  className="border-l-2 border-[var(--dg-border-default)] pl-3 text-[12px]"
                >
                  <div className="flex items-center justify-between gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                    <span>{item.actor}</span>
                    <span className="tabular-nums">{formatShortTimestamp(item.timestamp)}</span>
                  </div>
                  <p className="mt-0.5 text-[var(--dg-text-secondary)]">{item.message}</p>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      </div>
    </div>
  );
}
