import {
  ArrowRight,
  Boxes,
  Check,
  CheckSquare,
  Database,
  FolderGit2,
  FolderPlus,
  LayoutGrid,
  List,
  Pin,
  PinOff,
  RefreshCw,
  Search,
} from 'lucide-react';
import { useMemo, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { useProjects } from '@/hooks/useProjects';
import { formatShortTimestamp } from '@/lib/format';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import { isApiError } from '@/services/api/errors';
import type { AnalysisStatus, RepositoryStatus } from '@/types/domain';
import { RegisterProjectDialog } from './RegisterProjectDialog';

function analysisTone(status: AnalysisStatus): NonNullable<BadgeProps['tone']> {
  switch (status) {
    case 'ANALYZED':
      return 'success';
    case 'ANALYZING':
      return 'info';
    case 'FAILED':
      return 'danger';
    default:
      return 'neutral';
  }
}

function repoTone(status: RepositoryStatus): NonNullable<BadgeProps['tone']> {
  switch (status) {
    case 'AVAILABLE':
      return 'success';
    case 'MISSING':
    case 'NOT_READABLE':
      return 'danger';
  }
}

type SortKey = 'name' | 'updated' | 'status';
type AvailabilityFilter = 'ALL' | 'AVAILABLE' | 'ISSUES';

export function ProjectsPage() {
  const navigate = useNavigate();
  const { activeProjectId, setActiveProjectId, baseUrl } = useWorkspace();
  const { locale, preferences, recordRecentProject, t, togglePinnedProject } = useUiPreferences();
  const projectsQuery = useProjects();

  const [search, setSearch] = useState('');
  const [sortBy, setSortBy] = useState<SortKey>('name');
  const [availabilityFilter, setAvailabilityFilter] = useState<AvailabilityFilter>('ALL');
  const [viewMode, setViewMode] = useState<'table' | 'cards'>('table');
  const [registerOpen, setRegisterOpen] = useState(false);

  const projects = useMemo(() => projectsQuery.data?.data ?? [], [projectsQuery.data]);
  const pinnedIds = preferences.pinnedProjectIds;

  const filtered = useMemo(() => {
    const query = search.trim().toLowerCase();
    const matched = projects.filter((project) => {
      if (availabilityFilter === 'AVAILABLE' && project.repositoryStatus !== 'AVAILABLE') {
        return false;
      }
      if (availabilityFilter === 'ISSUES' && project.repositoryStatus === 'AVAILABLE') {
        return false;
      }
      if (!query) return true;
      return (
        project.name.toLowerCase().includes(query) ||
        project.repositoryPath.toLowerCase().includes(query) ||
        project.detectedStack.some((tech) => tech.toLowerCase().includes(query))
      );
    });

    return [...matched].sort((a, b) => {
      const aPinned = pinnedIds.includes(a.id);
      const bPinned = pinnedIds.includes(b.id);
      if (aPinned !== bPinned) return aPinned ? -1 : 1;

      if (sortBy === 'updated') {
        return b.updatedAt.localeCompare(a.updatedAt);
      }
      if (sortBy === 'status') {
        if (a.repositoryStatus !== b.repositoryStatus) {
          return a.repositoryStatus === 'AVAILABLE' ? -1 : 1;
        }
      }
      return a.name.localeCompare(b.name);
    });
  }, [availabilityFilter, pinnedIds, projects, search, sortBy]);

  if (projectsQuery.isPending) {
    return (
      <div>
        <PageHeader
          title={t('nav.projects')}
          description="Registered local repositories, detected stacks, and analysis state."
        />
        <LoadingState label="Loading registered projects…" />
      </div>
    );
  }

  if (projectsQuery.isError) {
    return (
      <div>
        <PageHeader
          title={t('nav.projects')}
          description="Registered local repositories, detected stacks, and analysis state."
        />
        {isApiError(projectsQuery.error) &&
        projectsQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={projectsQuery.error.message}
            onRetry={() => void projectsQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load projects"
            error={projectsQuery.error}
            onRetry={() => void projectsQuery.refetch()}
          />
        )}
      </div>
    );
  }

  function activateProject(projectId: string, destination?: string) {
    setActiveProjectId(projectId);
    recordRecentProject(projectId);
    if (destination) {
      navigate(destination);
    }
  }

  return (
    <div className="space-y-5">
      <PageHeader
        title={t('nav.projects')}
        description="Registered local repositories, detected stacks, and analysis state."
        actions={
          <>
            <Button
              size="sm"
              variant="secondary"
              onClick={() => void projectsQuery.refetch()}
              disabled={projectsQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${projectsQuery.isFetching ? 'animate-spin' : ''}`}
              />
              {t('common.refresh')}
            </Button>
            <Button size="sm" variant="primary" onClick={() => setRegisterOpen(true)}>
              <FolderPlus aria-hidden="true" className="h-3.5 w-3.5" />
              Register Project
            </Button>
          </>
        }
      />

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex flex-1 flex-wrap items-center gap-2">
          <div className="relative w-full max-w-xs">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-[var(--dg-text-muted)]"
            />
            <Input
              type="search"
              aria-label="Filter projects"
              placeholder="Filter by name, path, or stack…"
              value={search}
              onChange={(event) => setSearch(event.target.value)}
              className="pl-8"
            />
          </div>

          <select
            aria-label="Filter availability"
            value={availabilityFilter}
            onChange={(event) => setAvailabilityFilter(event.target.value as AvailabilityFilter)}
            className="h-8 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] px-2 text-[12px] text-[var(--dg-text-primary)]"
          >
            <option value="ALL">{t('projects.filterAll')}</option>
            <option value="AVAILABLE">{t('projects.filterAvailable')}</option>
            <option value="ISSUES">{t('projects.filterIssues')}</option>
          </select>

          <select
            aria-label={t('projects.sortLabel')}
            value={sortBy}
            onChange={(event) => setSortBy(event.target.value as SortKey)}
            className="h-8 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] px-2 text-[12px] text-[var(--dg-text-primary)]"
          >
            <option value="name">{t('projects.sortName')}</option>
            <option value="updated">{t('projects.sortUpdated')}</option>
            <option value="status">{t('projects.sortStatus')}</option>
          </select>
        </div>

        <div className="flex items-center gap-2">
          <span className="font-mono text-[12px] tabular-nums text-[var(--dg-text-muted)]">
            {filtered.length} of {projects.length} project(s)
          </span>
          <div className="inline-flex rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] p-0.5">
            <button
              type="button"
              onClick={() => setViewMode('table')}
              aria-pressed={viewMode === 'table'}
              aria-label={t('projects.viewTable')}
              className={`rounded-[var(--dg-radius-sm)] p-1 ${
                viewMode === 'table'
                  ? 'bg-[var(--dg-accent-muted)] text-[var(--dg-text-primary)]'
                  : 'text-[var(--dg-text-muted)] hover:text-[var(--dg-text-primary)]'
              }`}
            >
              <List aria-hidden="true" className="h-3.5 w-3.5" />
            </button>
            <button
              type="button"
              onClick={() => setViewMode('cards')}
              aria-pressed={viewMode === 'cards'}
              aria-label={t('projects.viewCards')}
              className={`rounded-[var(--dg-radius-sm)] p-1 ${
                viewMode === 'cards'
                  ? 'bg-[var(--dg-accent-muted)] text-[var(--dg-text-primary)]'
                  : 'text-[var(--dg-text-muted)] hover:text-[var(--dg-text-primary)]'
              }`}
            >
              <LayoutGrid aria-hidden="true" className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>
      </div>

      {filtered.length === 0 ? (
        <EmptyState
          title={projects.length === 0 ? 'No projects registered' : 'No matching projects'}
          description={
            projects.length === 0
              ? 'Register a local repository to inspect its structure, stack, architecture, and tasks.'
              : 'No registered projects match the current filter criteria.'
          }
          action={
            projects.length === 0 ? (
              <Button size="sm" variant="primary" onClick={() => setRegisterOpen(true)}>
                <FolderPlus aria-hidden="true" className="h-3.5 w-3.5" />
                Register Project
              </Button>
            ) : (
              <Button
                size="sm"
                variant="secondary"
                onClick={() => {
                  setSearch('');
                  setAvailabilityFilter('ALL');
                }}
              >
                Clear filter
              </Button>
            )
          }
        />
      ) : viewMode === 'cards' ? (
        <div className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-3">
          {filtered.map((project) => {
            const isActive = project.id === activeProjectId;
            const isPinned = pinnedIds.includes(project.id);
            return (
              <div
                key={project.id}
                className={`flex flex-col justify-between gap-3 rounded-[var(--dg-radius-lg)] border bg-[var(--dg-bg-surface)] p-4 ${
                  isActive
                    ? 'border-[var(--dg-accent)]'
                    : 'border-[var(--dg-border-subtle)]'
                }`}
              >
                <div className="space-y-2">
                  <div className="flex items-start justify-between gap-2">
                    <div className="min-w-0">
                      <div className="flex items-center gap-1.5">
                        <Link
                          to={`/projects/${project.id}`}
                          onClick={() => recordRecentProject(project.id)}
                          className="truncate text-[14px] font-semibold text-[var(--dg-text-primary)] hover:text-[var(--dg-accent)] hover:underline"
                        >
                          {project.name}
                        </Link>
                        {isActive && (
                          <Badge tone="accent" mono>
                            ACTIVE
                          </Badge>
                        )}
                      </div>
                      <p className="mt-0.5 truncate font-mono text-[11px] text-[var(--dg-text-muted)]">
                        {project.repositoryPath}
                      </p>
                    </div>
                    <button
                      type="button"
                      onClick={() => togglePinnedProject(project.id)}
                      aria-label={isPinned ? t('projects.unpin') : t('projects.pin')}
                      title={isPinned ? t('projects.unpin') : t('projects.pin')}
                      className="rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-accent)]"
                    >
                      {isPinned ? (
                        <PinOff aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-accent)]" />
                      ) : (
                        <Pin aria-hidden="true" className="h-3.5 w-3.5" />
                      )}
                    </button>
                  </div>

                  <div className="flex flex-wrap gap-1.5">
                    <Badge tone={repoTone(project.repositoryStatus)} mono>
                      {project.repositoryStatus}
                    </Badge>
                    <Badge tone={analysisTone(project.analysisStatus)} mono>
                      {project.analysisStatus}
                    </Badge>
                    {project.detectedStack.slice(0, 4).map((tech) => (
                      <Badge key={tech} tone="neutral">
                        {tech}
                      </Badge>
                    ))}
                  </div>
                </div>

                <div className="flex flex-wrap items-center justify-between gap-2 border-t border-[var(--dg-border-subtle)] pt-3">
                  <div className="flex flex-wrap gap-1">
                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() => activateProject(project.id, '/architecture')}
                    >
                      <Boxes aria-hidden="true" className="h-3 w-3" />
                      {t('nav.architecture')}
                    </Button>
                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() => activateProject(project.id, '/tasks')}
                    >
                      <CheckSquare aria-hidden="true" className="h-3 w-3" />
                      {t('nav.tasks')}
                    </Button>
                    <Button
                      size="sm"
                      variant="ghost"
                      onClick={() => activateProject(project.id, '/memory')}
                    >
                      <Database aria-hidden="true" className="h-3 w-3" />
                      {t('nav.memory')}
                    </Button>
                  </div>
                  <Link
                    to={`/projects/${project.id}`}
                    onClick={() => recordRecentProject(project.id)}
                    className="inline-flex h-7 items-center gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:bg-[var(--dg-bg-subtle)]"
                  >
                    Context
                    <ArrowRight aria-hidden="true" className="h-3 w-3" />
                  </Link>
                </div>
              </div>
            );
          })}
        </div>
      ) : (
        <Panel>
          <div className="overflow-x-auto">
            <table className="w-full border-collapse text-left text-[12px]">
              <thead>
                <tr className="border-b border-[var(--dg-border-subtle)] text-[11px] uppercase tracking-wider text-[var(--dg-text-muted)]">
                  <th className="py-2 pr-3 font-medium">Project</th>
                  <th className="py-2 pr-3 font-medium">Repository</th>
                  <th className="py-2 pr-3 font-medium">Analysis</th>
                  <th className="py-2 pr-3 font-medium">Detected Stack</th>
                  <th className="py-2 pr-3 font-medium">Updated</th>
                  <th className="py-2 text-right font-medium">Actions</th>
                </tr>
              </thead>
              <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                {filtered.map((project) => {
                  const isActive = project.id === activeProjectId;
                  const isPinned = pinnedIds.includes(project.id);
                  return (
                    <tr key={project.id} className="hover:bg-[var(--dg-bg-subtle)]/50">
                      <td className="py-3 pr-3 align-top">
                        <div className="flex items-center gap-2">
                          <FolderGit2
                            aria-hidden="true"
                            className="h-4 w-4 shrink-0 text-[var(--dg-text-muted)]"
                          />
                          <Link
                            to={`/projects/${project.id}`}
                            onClick={() => recordRecentProject(project.id)}
                            className="font-medium text-[var(--dg-text-primary)] hover:text-[var(--dg-accent)] hover:underline"
                          >
                            {project.name}
                          </Link>
                          {isPinned && <Badge tone="info">{t('projects.pinned')}</Badge>}
                          {isActive && (
                            <Badge tone="accent" mono>
                              ACTIVE
                            </Badge>
                          )}
                        </div>
                        <p className="mt-1 font-mono text-[11px] text-[var(--dg-text-muted)]">
                          {project.repositoryPath}
                        </p>
                      </td>
                      <td className="py-3 pr-3 align-top">
                        <Badge tone={repoTone(project.repositoryStatus)} mono>
                          {project.repositoryStatus}
                        </Badge>
                      </td>
                      <td className="py-3 pr-3 align-top">
                        <Badge tone={analysisTone(project.analysisStatus)} mono>
                          {project.analysisStatus}
                        </Badge>
                      </td>
                      <td className="py-3 pr-3 align-top">
                        {project.detectedStack.length > 0 ? (
                          <div className="flex flex-wrap gap-1">
                            {project.detectedStack.map((tech) => (
                              <Badge key={tech} tone="neutral">
                                {tech}
                              </Badge>
                            ))}
                          </div>
                        ) : (
                          <span className="text-[var(--dg-text-muted)]">Pending analysis</span>
                        )}
                      </td>
                      <td className="py-3 pr-3 align-top font-mono tabular-nums text-[var(--dg-text-muted)]">
                        {formatShortTimestamp(project.updatedAt, locale)}
                      </td>
                      <td className="py-3 align-top text-right">
                        <div className="flex justify-end gap-1.5">
                          <Button
                            size="sm"
                            variant="ghost"
                            aria-label={isPinned ? t('projects.unpin') : t('projects.pin')}
                            title={isPinned ? t('projects.unpin') : t('projects.pin')}
                            onClick={() => togglePinnedProject(project.id)}
                          >
                            {isPinned ? (
                              <PinOff aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-accent)]" />
                            ) : (
                              <Pin aria-hidden="true" className="h-3.5 w-3.5" />
                            )}
                          </Button>
                          <Button
                            size="sm"
                            variant={isActive ? 'secondary' : 'ghost'}
                            onClick={() => {
                              if (isActive) {
                                setActiveProjectId(null);
                              } else {
                                activateProject(project.id);
                              }
                            }}
                          >
                            {isActive && <Check aria-hidden="true" className="h-3.5 w-3.5" />}
                            {isActive ? 'Active' : 'Set active'}
                          </Button>
                          <Link
                            to={`/projects/${project.id}`}
                            onClick={() => recordRecentProject(project.id)}
                            className="inline-flex h-7 items-center gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)] hover:bg-[var(--dg-bg-subtle)]"
                          >
                            Context
                            <ArrowRight aria-hidden="true" className="h-3 w-3" />
                          </Link>
                        </div>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        </Panel>
      )}

      <RegisterProjectDialog
        open={registerOpen}
        onOpenChange={setRegisterOpen}
        onRegistered={(created) => {
          activateProject(created.id, `/projects/${created.id}`);
        }}
      />
    </div>
  );
}
