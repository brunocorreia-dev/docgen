import { Activity, Bot, CheckCircle2, History, PlayCircle, RefreshCw, Shield } from 'lucide-react';
import { useState } from 'react';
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
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { useAgents } from '@/hooks/useAgents';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import type { AgentActivityEntry, AgentDetail, AgentRuntimeState } from '@/types/domain';

function runtimeTone(state: AgentRuntimeState): StatusDotTone {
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

function outcomeTone(outcome: AgentActivityEntry['outcome']): NonNullable<BadgeProps['tone']> {
  switch (outcome) {
    case 'SUCCEEDED':
      return 'success';
    case 'RUNNING':
      return 'info';
    case 'FAILED':
      return 'danger';
    case 'CANCELLED':
      return 'neutral';
  }
}

/**
 * Dedicated Agents view (/agents).
 * Presents the 7 specialized DocGen agents with their exact availability, runtime state,
 * capabilities, active execution (strictly when real work is running), last result, and history.
 */
export function AgentsPage() {
  const { baseUrl } = useWorkspace();
  const agentsQuery = useAgents();
  const [selectedAgentId, setSelectedAgentId] = useState<string | null>(null);

  if (agentsQuery.isPending) {
    return (
      <div>
        <PageHeader
          title="Agents"
          description="Runtime state, responsibilities, capabilities, and activity history of DocGen's specialized agents."
        />
        <LoadingState label="Loading agents…" />
      </div>
    );
  }

  if (agentsQuery.isError) {
    return (
      <div>
        <PageHeader
          title="Agents"
          description="Runtime state, responsibilities, capabilities, and activity history of DocGen's specialized agents."
        />
        {isApiError(agentsQuery.error) &&
        agentsQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={agentsQuery.error.message}
            onRetry={() => void agentsQuery.refetch()}
          />
        ) : isApiError(agentsQuery.error) && agentsQuery.error.kind === 'NOT_FOUND' ? (
          <EmptyState
            title="Agent runtime endpoint planned for Backend phase B7"
            description="The connected DocGen server implements OpenAPI 0.2.0-draft where GET /api/v1/agents is marked x-status: planned (404). Specialized agent state will appear automatically once the Agent Engine ships in B7."
            action={
              <Button size="sm" variant="secondary" onClick={() => void agentsQuery.refetch()}>
                <RefreshCw aria-hidden="true" className="h-3.5 w-3.5" />
                Check Again
              </Button>
            }
          />
        ) : (
          <ErrorState
            title="Could not load agents"
            error={agentsQuery.error}
            onRetry={() => void agentsQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const agents = agentsQuery.data.data;
  const activeCount = agents.filter((agent) => agent.state === 'WORKING').length;
  const availableCount = agents.filter((agent) => agent.available).length;

  // Prefer explicit user selection; otherwise focus the currently working agent if any, or the first agent.
  const selectedAgent: AgentDetail | null =
    agents.find((agent) => agent.id === selectedAgentId) ??
    agents.find((agent) => agent.state === 'WORKING') ??
    agents[0] ??
    null;

  return (
    <div className="space-y-5">
      <PageHeader
        title="Agents"
        description="Runtime state, responsibilities, capabilities, and activity history of DocGen's specialized agents."
        actions={
          <>
            <Badge tone="neutral" mono>
              {availableCount}/{agents.length} available
            </Badge>
            <Badge tone={activeCount > 0 ? 'info' : 'neutral'} mono>
              {activeCount} working
            </Badge>
            <Button
              size="sm"
              variant="secondary"
              onClick={() => void agentsQuery.refetch()}
              disabled={agentsQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${agentsQuery.isFetching ? 'animate-spin' : ''}`}
              />
              Refresh
            </Button>
          </>
        }
      />

      {agents.length === 0 ? (
        <EmptyState
          title="No agents reported"
          description="The Backend returned an empty agent registry."
        />
      ) : (
        <>
          {agents.length < 7 && (
            <div className="rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-4 py-2.5 text-[12px] text-[var(--dg-text-secondary)]">
              Showing the <strong className="font-mono text-[var(--dg-text-primary)]">{agents.length}</strong>{' '}
              agent(s) currently active on this Backend build. Remaining specialized agents
              (Executor, Reviewer, Debugger, Documenter, Memory Agent) appear automatically as they
              are enabled in Backend phases B7.2–B7.3.
            </div>
          )}
          <div className="grid grid-cols-1 gap-4 xl:grid-cols-12">
            {/* Roster of all specialized agents */}
            <Panel
              className="xl:col-span-7"
              title="Specialized Agent Roster"
              subtitle="Agents only report WORKING when an actual Backend execution is active"
              action={<Bot aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
            >
            <ul className="divide-y divide-[var(--dg-border-subtle)]" aria-label="Registered agents">
              {agents.map((agent) => {
                const isSelected = selectedAgent?.id === agent.id;
                const isWorking = agent.state === 'WORKING';

                return (
                  <li key={agent.id} className="py-2 first:pt-0 last:pb-0">
                    <button
                      type="button"
                      onClick={() => setSelectedAgentId(agent.id)}
                      aria-pressed={isSelected}
                      className={`w-full rounded-[var(--dg-radius-md)] border p-3 text-left transition-colors cursor-pointer ${
                        isSelected
                          ? 'border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)]'
                          : 'border-transparent hover:border-[var(--dg-border-subtle)] hover:bg-[var(--dg-bg-canvas)]'
                      }`}
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div className="flex flex-wrap items-center gap-2">
                          <StatusDot tone={runtimeTone(agent.state)} active={isWorking} />
                          <span className="text-[13px] font-semibold text-[var(--dg-text-primary)]">
                            {agent.role}
                          </span>
                          <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                            ({agent.id})
                          </span>
                          <Badge tone={agent.role === 'Orchestrator' ? 'accent' : 'info'}>
                            {agent.role === 'Orchestrator'
                              ? 'Deterministic (Java)'
                              : 'LLM Inference'}
                          </Badge>
                          {(agent.role === 'Orchestrator' ||
                            agent.role === 'Planner' ||
                            agent.role === 'Executor') && (
                            <Badge tone="warning">Human Approval Gate</Badge>
                          )}
                        </div>
                        <div className="flex items-center gap-1.5">
                          <Badge tone={agent.available ? 'success' : 'danger'} mono>
                            {agent.available ? 'AVAILABLE' : 'UNAVAILABLE'}
                          </Badge>
                          <Badge
                            tone={
                              isWorking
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
                      </div>

                      <p className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
                        {agent.responsibility}
                      </p>

                      <div className="mt-2 flex flex-wrap items-center justify-between gap-2 text-[11px]">
                        <span className="min-w-0 truncate text-[var(--dg-text-muted)]">
                          {isWorking && agent.currentActivity ? (
                            <span className="font-mono text-[var(--dg-info)]">
                              Active: {agent.currentActivity}
                            </span>
                          ) : (
                            <span>
                              Last result: {agent.lastResult ?? 'No recorded execution yet'}
                            </span>
                          )}
                        </span>
                        <span className="shrink-0 font-mono tabular-nums text-[var(--dg-text-muted)]">
                          {agent.lastActiveAt
                            ? formatShortTimestamp(agent.lastActiveAt)
                            : 'Never run'}
                        </span>
                      </div>
                    </button>
                  </li>
                );
              })}
            </ul>
          </Panel>

          {/* Detailed Inspector for Selected Agent */}
          <div className="space-y-4 xl:col-span-5">
            {selectedAgent && (
              <>
                <Panel
                  title={selectedAgent.role}
                  subtitle={selectedAgent.responsibility}
                  action={
                    <Badge
                      tone={
                        selectedAgent.state === 'WORKING'
                          ? 'info'
                          : selectedAgent.state === 'ERROR'
                            ? 'danger'
                            : 'neutral'
                      }
                      mono
                    >
                      {selectedAgent.state}
                    </Badge>
                  }
                >
                  <dl className="space-y-3 text-[12px]">
                    <div className="flex items-center justify-between gap-2">
                      <dt className="text-[var(--dg-text-muted)]">Availability</dt>
                      <dd>
                        <Badge tone={selectedAgent.available ? 'success' : 'danger'} mono>
                          {selectedAgent.available ? 'AVAILABLE' : 'UNAVAILABLE'}
                        </Badge>
                      </dd>
                    </div>

                    <div className="border-t border-[var(--dg-border-subtle)] pt-2.5">
                      <dt className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                        <Activity aria-hidden="true" className="h-3.5 w-3.5" />
                        Current Activity
                      </dt>
                      <dd className="mt-1">
                        {selectedAgent.state === 'WORKING' && selectedAgent.currentActivity ? (
                          <div className="space-y-1.5">
                            <p className="text-[var(--dg-text-primary)]">
                              {selectedAgent.currentActivity}
                            </p>
                            <div className="flex flex-wrap gap-2 font-mono text-[11px]">
                              {selectedAgent.currentTaskId && (
                                <Link
                                  to={`/tasks/${selectedAgent.currentTaskId}`}
                                  className="text-[var(--dg-accent)] hover:underline"
                                >
                                  Task {selectedAgent.currentTaskId}
                                </Link>
                              )}
                              {selectedAgent.currentExecutionId && (
                                <Link
                                  to={`/executions/${selectedAgent.currentExecutionId}`}
                                  className="inline-flex items-center gap-1 text-[var(--dg-info)] hover:underline"
                                >
                                  <PlayCircle aria-hidden="true" className="h-3 w-3" />
                                  {selectedAgent.currentExecutionId}
                                </Link>
                              )}
                            </div>
                          </div>
                        ) : (
                          <p className="text-[var(--dg-text-muted)]">
                            Idle — no active execution assigned by the Backend.
                          </p>
                        )}
                      </dd>
                    </div>

                    <div className="border-t border-[var(--dg-border-subtle)] pt-2.5">
                      <dt className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                        <CheckCircle2 aria-hidden="true" className="h-3.5 w-3.5" />
                        Last Result
                      </dt>
                      <dd className="mt-1 text-[var(--dg-text-secondary)]">
                        {selectedAgent.lastResult ?? 'No result recorded yet.'}
                      </dd>
                    </div>

                    <div className="border-t border-[var(--dg-border-subtle)] pt-2.5">
                      <dt className="flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                        <Shield aria-hidden="true" className="h-3.5 w-3.5" />
                        Declared Capabilities
                      </dt>
                      <dd className="mt-1.5">
                        {selectedAgent.capabilities.length === 0 ? (
                          <span className="text-[var(--dg-text-muted)]">None declared</span>
                        ) : (
                          <div className="flex flex-wrap gap-1">
                            {selectedAgent.capabilities.map((cap) => (
                              <Badge key={cap} tone="neutral" mono>
                                {cap}
                              </Badge>
                            ))}
                          </div>
                        )}
                      </dd>
                    </div>
                  </dl>
                </Panel>

                <Panel
                  title="Activity History"
                  subtitle={`Recent operations performed by ${selectedAgent.role}`}
                  action={<History aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
                >
                  {selectedAgent.activityHistory.length === 0 ? (
                    <EmptyState
                      title="No activity history yet"
                      description={`${selectedAgent.role} has not executed any recorded operations yet.`}
                    />
                  ) : (
                    <ul className="space-y-2.5">
                      {selectedAgent.activityHistory.map((entry) => (
                        <li
                          key={entry.id}
                          className="border-l-2 border-[var(--dg-border-default)] pl-3 text-[12px]"
                        >
                          <div className="flex flex-wrap items-center justify-between gap-2">
                            <Badge tone={outcomeTone(entry.outcome)} mono>
                              {entry.outcome}
                            </Badge>
                            <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                              {formatShortTimestamp(entry.timestamp)}
                            </span>
                          </div>
                          <p className="mt-1 text-[var(--dg-text-secondary)]">{entry.summary}</p>
                          {(entry.taskId || entry.executionId) && (
                            <div className="mt-1 flex flex-wrap gap-2 font-mono text-[11px]">
                              {entry.taskId && (
                                <Link
                                  to={`/tasks/${entry.taskId}`}
                                  className="text-[var(--dg-accent)] hover:underline"
                                >
                                  {entry.taskId}
                                </Link>
                              )}
                              {entry.executionId && (
                                <Link
                                  to={`/executions/${entry.executionId}`}
                                  className="text-[var(--dg-text-secondary)] hover:text-[var(--dg-accent)] hover:underline"
                                >
                                  {entry.executionId}
                                </Link>
                              )}
                            </div>
                          )}
                        </li>
                      ))}
                    </ul>
                  )}
                </Panel>
              </>
            )}
          </div>
        </div>

        {/* Explanatory reference lifecycle (explicitly NOT a live trace) */}
        <Panel
          title="DocGen Supervised Engineering Flow (Explanatory)"
          subtitle="Reference lifecycle overview — not a live trace of a specific task"
        >
          <ol className="grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6">
            {[
              { step: '1', title: 'Request', desc: 'Deterministic Java Orchestrator records task' },
              { step: '2', title: 'Plan', desc: 'Planner inspects repo read-only via File Guardian' },
              { step: '3', title: 'Human Gate', desc: 'Explicit user approval required before edits' },
              { step: '4', title: 'Execute', desc: 'Executor proposes diffs, deletions, or commands' },
              { step: '5', title: 'Verify & Review', desc: 'Deterministic checks + Reviewer findings' },
              { step: '6', title: 'Memory & Docs', desc: 'H2/Obsidian proposals & project docs' },
            ].map((stage) => (
              <li
                key={stage.step}
                className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-2.5 text-[11px]"
              >
                <div className="flex items-center gap-1.5">
                  <Badge tone="neutral" mono>
                    {stage.step}
                  </Badge>
                  <span className="font-semibold text-[var(--dg-text-primary)]">{stage.title}</span>
                </div>
                <p className="mt-1 text-[var(--dg-text-secondary)]">{stage.desc}</p>
              </li>
            ))}
          </ol>
        </Panel>
        </>
      )}
    </div>
  );
}
