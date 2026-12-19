import {
  ArrowRight,
  Boxes,
  FileCode,
  Folder,
  GitBranch,
  Layers,
  Package,
  RefreshCw,
} from 'lucide-react';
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
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { useProjectArchitecture } from '@/hooks/useArchitecture';
import { useProjects } from '@/hooks/useProjects';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';

/**
 * Project Architecture view (/architecture).
 * Renders real analyzed components, relationships, modules, dependencies, technologies,
 * and structure. Strictly refuses to fabricate diagrams or dependencies when a project
 * has not yet been analyzed by the Backend.
 */
export function ArchitecturePage() {
  const { activeProjectId, setActiveProjectId, baseUrl } = useWorkspace();
  const projectsQuery = useProjects();
  const projects = projectsQuery.data?.data ?? [];

  const selectedProjectId = activeProjectId ?? projects[0]?.id ?? null;
  const architectureQuery = useProjectArchitecture(selectedProjectId);

  const [selectedComponentId, setSelectedComponentId] = useState<string | null>(null);
  const [dependencyFilter, setDependencyFilter] = useState('');

  if (projectsQuery.isPending || (selectedProjectId && architectureQuery.isPending)) {
    return (
      <div>
        <PageHeader
          title="Architecture"
          description="Verified project components, modules, dependencies, relationships, and technologies."
        />
        <LoadingState label="Loading project architecture…" />
      </div>
    );
  }

  const activeError = projectsQuery.error ?? architectureQuery.error;
  if (activeError) {
    return (
      <div>
        <PageHeader
          title="Architecture"
          description="Verified project components, modules, dependencies, relationships, and technologies."
        />
        {isApiError(activeError) && activeError.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={activeError.message}
            onRetry={() => {
              void projectsQuery.refetch();
              void architectureQuery.refetch();
            }}
          />
        ) : (
          <ErrorState
            title="Could not load project architecture"
            error={activeError}
            onRetry={() => {
              void projectsQuery.refetch();
              void architectureQuery.refetch();
            }}
          />
        )}
      </div>
    );
  }

  if (projects.length === 0 || !selectedProjectId || !architectureQuery.data) {
    return (
      <div className="space-y-5">
        <PageHeader
          title="Architecture"
          description="Verified project components, modules, dependencies, relationships, and technologies."
        />
        <EmptyState
          title="No project available for architecture inspection"
          description="Register and analyze a local repository first to inspect its components and dependencies."
          action={
            <Link
              to="/projects"
              className="inline-flex h-7 items-center gap-1 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)]"
            >
              Go to Projects
            </Link>
          }
        />
      </div>
    );
  }

  const arch = architectureQuery.data.data;
  const componentMap = new Map(arch.components.map((comp) => [comp.id, comp]));

  const visibleRelationships = selectedComponentId
    ? arch.relationships.filter(
        (rel) =>
          rel.fromComponentId === selectedComponentId ||
          rel.toComponentId === selectedComponentId,
      )
    : arch.relationships;

  const depSearch = dependencyFilter.trim().toLowerCase();
  const visibleDependencies = depSearch
    ? arch.dependencies.filter(
        (dep) =>
          dep.name.toLowerCase().includes(depSearch) ||
          dep.ecosystem.toLowerCase().includes(depSearch) ||
          dep.scope.toLowerCase().includes(depSearch),
      )
    : arch.dependencies;

  const isAnalyzed = arch.analysisStatus === 'ANALYZED' && arch.components.length > 0;

  return (
    <div className="space-y-5">
      <PageHeader
        title="Architecture"
        description={`Real structural model for ${arch.projectName} — diagrams and dependencies reflect Backend analysis only.`}
        actions={
          <>
            <select
              aria-label="Select project for architecture"
              value={selectedProjectId}
              onChange={(event) => {
                setSelectedComponentId(null);
                setActiveProjectId(event.target.value || null);
              }}
              className="h-8 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] px-2.5 text-[12px] text-[var(--dg-text-primary)]"
            >
              {projects.map((project) => (
                <option key={project.id} value={project.id}>
                  {project.name}
                </option>
              ))}
            </select>
            <Button
              size="sm"
              variant="secondary"
              onClick={() => void architectureQuery.refetch()}
              disabled={architectureQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${architectureQuery.isFetching ? 'animate-spin' : ''}`}
              />
              Refresh
            </Button>
          </>
        }
      />

      {/* Analysis status banner */}
      <div className="flex flex-wrap items-center justify-between gap-3 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-4 py-3 text-[12px]">
        <div className="flex flex-wrap items-center gap-2">
          <Badge
            tone={
              arch.analysisStatus === 'ANALYZED'
                ? 'success'
                : arch.analysisStatus === 'ANALYZING'
                  ? 'info'
                  : arch.analysisStatus === 'FAILED'
                    ? 'danger'
                    : 'neutral'
            }
            mono
          >
            {arch.analysisStatus}
          </Badge>
          <span className="text-[var(--dg-text-secondary)]">
            {arch.analyzedAt
              ? `Last analyzed ${formatShortTimestamp(arch.analyzedAt)}`
              : 'Not yet analyzed by DocGen Backend'}
          </span>
        </div>
        <Link
          to={`/projects/${arch.projectId}`}
          className="font-mono text-[11px] text-[var(--dg-accent)] hover:underline"
        >
          Open project context →
        </Link>
      </div>

      {!isAnalyzed ? (
        <EmptyState
          title="Architecture data not available yet"
          description={`Project "${arch.projectName}" has analysis status ${arch.analysisStatus}. DocGen never invents components, modules, or dependencies — run codebase analysis via the CLI or Tasks workflow to populate this view.`}
        />
      ) : (
        <>
          {arch.summary && (
            <Panel title="Architectural Summary">
              <p className="text-[13px] leading-6 text-[var(--dg-text-secondary)]">
                {arch.summary}
              </p>
              {arch.technologies.length > 0 && (
                <div className="mt-3 flex flex-wrap gap-1.5">
                  {arch.technologies.map((tech) => (
                    <Badge key={tech} tone="info">
                      {tech}
                    </Badge>
                  ))}
                </div>
              )}
            </Panel>
          )}

          {/* Components & Relationships Map */}
          <div className="grid grid-cols-1 gap-4 xl:grid-cols-12">
            <Panel
              className="xl:col-span-7"
              title="Components"
              subtitle="Select a component to inspect its incoming and outgoing relationships"
              action={<Boxes aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
            >
              <div className="grid grid-cols-1 gap-2.5 md:grid-cols-2">
                {arch.components.map((component) => {
                  const isSelected = selectedComponentId === component.id;
                  return (
                    <button
                      key={component.id}
                      type="button"
                      aria-pressed={isSelected}
                      onClick={() =>
                        setSelectedComponentId(isSelected ? null : component.id)
                      }
                      className={`rounded-[var(--dg-radius-md)] border p-3 text-left transition-colors cursor-pointer ${
                        isSelected
                          ? 'border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)]'
                          : 'border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] hover:border-[var(--dg-border-default)]'
                      }`}
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="text-[13px] font-semibold text-[var(--dg-text-primary)]">
                          {component.name}
                        </span>
                        <Badge tone="neutral" mono>
                          {component.kind}
                        </Badge>
                      </div>
                      <p className="mt-1 font-mono text-[11px] text-[var(--dg-text-muted)]">
                        {component.modulePath}
                      </p>
                      <p className="mt-1.5 text-[12px] text-[var(--dg-text-secondary)]">
                        {component.responsibility}
                      </p>
                      <div className="mt-2 flex flex-wrap gap-1">
                        {component.technologies.map((tech) => (
                          <Badge key={tech} tone="neutral">
                            {tech}
                          </Badge>
                        ))}
                      </div>
                    </button>
                  );
                })}
              </div>
            </Panel>

            <Panel
              className="xl:col-span-5"
              title="Relationships"
              subtitle={
                selectedComponentId
                  ? `Filtered to ${componentMap.get(selectedComponentId)?.name ?? selectedComponentId}`
                  : `${arch.relationships.length} verified component edge(s)`
              }
              action={
                selectedComponentId ? (
                  <Button
                    size="sm"
                    variant="ghost"
                    onClick={() => setSelectedComponentId(null)}
                  >
                    Show all
                  </Button>
                ) : (
                  <GitBranch aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />
                )
              }
            >
              {visibleRelationships.length === 0 ? (
                <EmptyState
                  title="No relationships recorded"
                  description="No verified edges connect this component."
                />
              ) : (
                <ul className="space-y-2.5" aria-label="Component relationships">
                  {visibleRelationships.map((rel) => {
                    const fromName = componentMap.get(rel.fromComponentId)?.name ?? rel.fromComponentId;
                    const toName = componentMap.get(rel.toComponentId)?.name ?? rel.toComponentId;
                    return (
                      <li
                        key={rel.id}
                        className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]"
                      >
                        <div className="flex flex-wrap items-center gap-1.5 font-medium text-[var(--dg-text-primary)]">
                          <span>{fromName}</span>
                          <ArrowRight aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-accent)]" />
                          <span>{toName}</span>
                        </div>
                        <div className="mt-1 flex flex-wrap items-center gap-1.5">
                          <Badge tone="accent" mono>
                            {rel.kind}
                          </Badge>
                          {rel.protocol && (
                            <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                              {rel.protocol}
                            </span>
                          )}
                        </div>
                        <p className="mt-1.5 text-[var(--dg-text-secondary)]">{rel.description}</p>
                      </li>
                    );
                  })}
                </ul>
              )}
            </Panel>
          </div>

          {/* Modules & Dependencies */}
          <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
            <Panel
              title="Modules"
              subtitle="Analyzed internal module boundaries"
              action={<Layers aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
            >
              <div className="overflow-x-auto">
                <table className="w-full border-collapse text-left text-[12px]">
                  <thead>
                    <tr className="border-b border-[var(--dg-border-subtle)] text-[11px] uppercase tracking-wider text-[var(--dg-text-muted)]">
                      <th className="py-2 pr-3 font-medium">Module</th>
                      <th className="py-2 pr-3 font-medium">Layer</th>
                      <th className="py-2 text-right font-medium">Files</th>
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                    {arch.modules.map((mod) => (
                      <tr key={mod.path}>
                        <td className="py-2.5 pr-3">
                          <div className="font-mono text-[var(--dg-text-primary)]">{mod.path}</div>
                          <div className="mt-0.5 text-[11px] text-[var(--dg-text-muted)]">
                            {mod.description}
                          </div>
                        </td>
                        <td className="py-2.5 pr-3 align-top">
                          <Badge tone="neutral" mono>
                            {mod.layer}
                          </Badge>
                        </td>
                        <td className="py-2.5 align-top text-right font-mono tabular-nums text-[var(--dg-text-secondary)]">
                          {mod.fileCount ?? '—'}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </Panel>

            <Panel
              title="Dependencies"
              subtitle="Declared manifest dependencies detected during analysis"
              action={<Package aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
            >
              <div className="mb-3">
                <Input
                  type="search"
                  aria-label="Filter dependencies"
                  placeholder="Filter by dependency, ecosystem, or scope…"
                  value={dependencyFilter}
                  onChange={(event) => setDependencyFilter(event.target.value)}
                />
              </div>
              {visibleDependencies.length === 0 ? (
                <EmptyState
                  title="No matching dependencies"
                  description="No detected dependencies match the current filter."
                />
              ) : (
                <div className="overflow-x-auto">
                  <table className="w-full border-collapse text-left text-[12px]">
                    <thead>
                      <tr className="border-b border-[var(--dg-border-subtle)] text-[11px] uppercase tracking-wider text-[var(--dg-text-muted)]">
                        <th className="py-2 pr-3 font-medium">Package</th>
                        <th className="py-2 pr-3 font-medium">Version</th>
                        <th className="py-2 pr-3 font-medium">Ecosystem</th>
                        <th className="py-2 text-right font-medium">Scope</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                      {visibleDependencies.map((dep) => (
                        <tr key={dep.id}>
                          <td className="py-2 pr-3 font-mono text-[var(--dg-text-primary)]">
                            {dep.name}
                          </td>
                          <td className="py-2 pr-3 font-mono tabular-nums text-[var(--dg-text-secondary)]">
                            {dep.version ?? '—'}
                          </td>
                          <td className="py-2 pr-3 text-[var(--dg-text-secondary)]">
                            {dep.ecosystem}
                          </td>
                          <td className="py-2 text-right">
                            <Badge tone="neutral" mono>
                              {dep.scope}
                            </Badge>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </Panel>
          </div>
        </>
      )}

      {/* Repository Structure (available even before deep architectural analysis) */}
      {arch.structure.length > 0 && (
        <Panel
          title="Repository Structure"
          subtitle="Top-level directory tree indexed by Backend"
        >
          <ul className="divide-y divide-[var(--dg-border-subtle)] text-[12px]">
            {arch.structure.map((node) => (
              <li key={node.path} className="flex items-start gap-2.5 py-2 first:pt-0 last:pb-0">
                {node.kind === 'DIRECTORY' ? (
                  <Folder aria-hidden="true" className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--dg-accent)]" />
                ) : (
                  <FileCode aria-hidden="true" className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--dg-text-muted)]" />
                )}
                <div className="min-w-0 flex-1">
                  <span className="font-mono text-[var(--dg-text-primary)]">{node.path}</span>
                  {node.summary && (
                    <p className="mt-0.5 text-[11px] text-[var(--dg-text-muted)]">{node.summary}</p>
                  )}
                </div>
              </li>
            ))}
          </ul>
        </Panel>
      )}
    </div>
  );
}
