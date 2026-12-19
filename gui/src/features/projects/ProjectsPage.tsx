import {
  ArrowRight,
  Check,
  FolderGit2,
  FolderPlus,
  RefreshCw,
  Search,
} from 'lucide-react';
import { useState } from 'react';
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

export function ProjectsPage() {
  const navigate = useNavigate();
  const { activeProjectId, setActiveProjectId, baseUrl } = useWorkspace();
  const projectsQuery = useProjects();
  const [search, setSearch] = useState('');
  const [registerOpen, setRegisterOpen] = useState(false);

  if (projectsQuery.isPending) {
    return (
      <div>
        <PageHeader
          title="Projects"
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
          title="Projects"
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

  const projects = projectsQuery.data.data;
  const query = search.trim().toLowerCase();
  const filtered = query
    ? projects.filter(
        (project) =>
          project.name.toLowerCase().includes(query) ||
          project.repositoryPath.toLowerCase().includes(query) ||
          project.detectedStack.some((tech) => tech.toLowerCase().includes(query)),
      )
    : projects;

  return (
    <div className="space-y-5">
      <PageHeader
        title="Projects"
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
              Refresh
            </Button>
            <Button size="sm" variant="primary" onClick={() => setRegisterOpen(true)}>
              <FolderPlus aria-hidden="true" className="h-3.5 w-3.5" />
              Register Project
            </Button>
          </>
        }
      />

      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="relative w-full max-w-sm">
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
        <span className="font-mono text-[12px] tabular-nums text-[var(--dg-text-muted)]">
          {filtered.length} of {projects.length} project(s)
        </span>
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
              <Button size="sm" variant="secondary" onClick={() => setSearch('')}>
                Clear filter
              </Button>
            )
          }
        />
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
                            className="font-medium text-[var(--dg-text-primary)] hover:text-[var(--dg-accent)] hover:underline"
                          >
                            {project.name}
                          </Link>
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
                        {formatShortTimestamp(project.updatedAt)}
                      </td>
                      <td className="py-3 align-top text-right">
                        <div className="flex justify-end gap-1.5">
                          <Button
                            size="sm"
                            variant={isActive ? 'secondary' : 'ghost'}
                            onClick={() => setActiveProjectId(isActive ? null : project.id)}
                          >
                            {isActive && <Check aria-hidden="true" className="h-3.5 w-3.5" />}
                            {isActive ? 'Active' : 'Set active'}
                          </Button>
                          <Link
                            to={`/projects/${project.id}`}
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
          setActiveProjectId(created.id);
          navigate(`/projects/${created.id}`);
        }}
      />
    </div>
  );
}
