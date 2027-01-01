import { ArrowRight, Database, RefreshCw, ShieldAlert } from 'lucide-react';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import { EmptyState, ErrorState, LoadingState } from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { TaskStateBadge } from '@/components/shared/TaskStateBadge';
import { Alert } from '@/components/ui/Alert';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { Tabs } from '@/components/ui/Tabs';
import { useMemoryEntries } from '@/hooks/useMemory';
import { useTasks } from '@/hooks/useTasks';
import { formatShortTimestamp } from '@/lib/format';
import { useUiPreferences } from '@/preferences/useUiPreferences';

export function ApprovalsCenterPage() {
  const { activeProjectId } = useWorkspace();
  const { locale, t } = useUiPreferences();
  const [activeTab, setActiveTab] = useState<'tasks' | 'memory'>('tasks');

  const tasksQuery = useTasks({
    projectId: activeProjectId ?? undefined,
    status: 'WAITING_APPROVAL',
  });
  const memoryQuery = useMemoryEntries({
    projectId: activeProjectId ?? undefined,
    state: 'PROPOSED',
  });

  const pendingTasks = tasksQuery.data?.data ?? [];
  const proposedNotes = memoryQuery.data?.data ?? [];
  const isFetching = tasksQuery.isFetching || memoryQuery.isFetching;

  function handleRefresh() {
    void tasksQuery.refetch();
    void memoryQuery.refetch();
  }

  return (
    <div className="space-y-4">
      <PageHeader
        title={t('approvals.title')}
        description={t('approvals.subtitle')}
        actions={
          <Button size="sm" variant="secondary" onClick={handleRefresh} disabled={isFetching}>
            <RefreshCw
              aria-hidden="true"
              className={`h-3.5 w-3.5 ${isFetching ? 'animate-spin' : ''}`}
            />
            {t('common.refresh')}
          </Button>
        }
      />

      <Alert tone="warning" title={t('approvals.title')}>
        <p>{t('approvals.guarantee')}</p>
        <p className="mt-1 text-[11px] text-[var(--dg-text-muted)]">
          {t('approvals.scopeNotice')}
        </p>
      </Alert>

      <Tabs<'tasks' | 'memory'>
        ariaLabel={t('approvals.title')}
        activeTab={activeTab}
        onChange={setActiveTab}
        tabs={[
          {
            id: 'tasks',
            label: t('approvals.tasksTab'),
            badge: (
              <Badge tone={pendingTasks.length > 0 ? 'warning' : 'neutral'} mono>
                {pendingTasks.length}
              </Badge>
            ),
          },
          {
            id: 'memory',
            label: t('approvals.memoryTab'),
            badge: (
              <Badge tone={proposedNotes.length > 0 ? 'info' : 'neutral'} mono>
                {proposedNotes.length}
              </Badge>
            ),
          },
        ]}
      />

      {activeTab === 'tasks' && (
        <Panel title={t('approvals.tasksTab')}>
          {tasksQuery.isPending ? (
            <LoadingState label={t('common.loading')} />
          ) : tasksQuery.isError ? (
            <ErrorState error={tasksQuery.error} onRetry={() => void tasksQuery.refetch()} />
          ) : pendingTasks.length === 0 ? (
            <EmptyState
              title={t('approvals.tasksTab')}
              description={t('approvals.emptyTasks')}
            />
          ) : (
            <ul className="divide-y divide-[var(--dg-border-subtle)]">
              {pendingTasks.map((task) => (
                <li
                  key={task.id}
                  className="flex flex-wrap items-center justify-between gap-3 py-3 first:pt-0 last:pb-0"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <ShieldAlert
                        aria-hidden="true"
                        className="h-4 w-4 shrink-0 text-[var(--dg-warning)]"
                      />
                      <Link
                        to={`/tasks/${task.id}`}
                        className="truncate text-[13px] font-semibold text-[var(--dg-text-primary)] hover:text-[var(--dg-accent)] hover:underline"
                      >
                        {task.title}
                      </Link>
                      <TaskStateBadge status={task.status} />
                    </div>
                    <div className="mt-1 flex flex-wrap items-center gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                      <span>{task.id}</span>
                      <span>·</span>
                      <span>{task.projectName}</span>
                      <span>·</span>
                      <span>{formatShortTimestamp(task.updatedAt, locale)}</span>
                    </div>
                  </div>
                  <Link
                    to={`/tasks/${task.id}`}
                    className="inline-flex h-8 shrink-0 items-center gap-1.5 rounded-[var(--dg-radius-md)] bg-[var(--dg-accent)] px-3 text-[12px] font-medium text-white hover:bg-[var(--dg-accent-hover)]"
                  >
                    <span>{t('approvals.reviewAndDecide')}</span>
                    <ArrowRight aria-hidden="true" className="h-3.5 w-3.5" />
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      )}

      {activeTab === 'memory' && (
        <Panel title={t('approvals.memoryTab')}>
          {memoryQuery.isPending ? (
            <LoadingState label={t('common.loading')} />
          ) : memoryQuery.isError ? (
            <ErrorState error={memoryQuery.error} onRetry={() => void memoryQuery.refetch()} />
          ) : proposedNotes.length === 0 ? (
            <EmptyState
              title={t('approvals.memoryTab')}
              description={t('approvals.emptyMemory')}
            />
          ) : (
            <ul className="divide-y divide-[var(--dg-border-subtle)]">
              {proposedNotes.map((entry) => (
                <li
                  key={entry.id}
                  className="flex flex-wrap items-center justify-between gap-3 py-3 first:pt-0 last:pb-0"
                >
                  <div className="min-w-0 flex-1">
                    <div className="flex flex-wrap items-center gap-2">
                      <Database
                        aria-hidden="true"
                        className="h-4 w-4 shrink-0 text-[var(--dg-info)]"
                      />
                      <span className="truncate text-[13px] font-semibold text-[var(--dg-text-primary)]">
                        {entry.title}
                      </span>
                      <Badge tone="warning" mono>
                        {entry.state ?? 'PROPOSED'}
                      </Badge>
                      <Badge tone="neutral" mono>
                        {entry.category}
                      </Badge>
                    </div>
                    <p className="mt-1 truncate text-[12px] text-[var(--dg-text-secondary)]">
                      {entry.summary}
                    </p>
                  </div>
                  <Link
                    to="/memory"
                    className="inline-flex h-8 shrink-0 items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-3 text-[12px] font-medium text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)] hover:bg-[var(--dg-bg-subtle)]"
                  >
                    <span>{t('approvals.openMemoryProposal')}</span>
                    <ArrowRight aria-hidden="true" className="h-3.5 w-3.5" />
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </Panel>
      )}
    </div>
  );
}
