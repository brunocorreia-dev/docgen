import {
  AlertTriangle,
  ArrowRight,
  Boxes,
  Code2,
  Cpu,
  FileCode,
  Folder,
  GitBranch,
  Layers,
  Package,
  Play,
  RefreshCw,
  Search,
} from 'lucide-react';
import { useState, type FormEvent } from 'react';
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
import {
  useProjectArchitecture,
  useProjectDependencies,
  useProjectSnippets,
  useRefreshProjectArchitecture,
} from '@/hooks/useArchitecture';
import { useProjects } from '@/hooks/useProjects';
import { formatBytes, formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import { ModuleDependencyGraph } from './ModuleDependencyGraph';
import { ProjectAnalysesSection } from './ProjectAnalysesSection';

/**
 * Project Architecture view (/architecture).
 * Aligned to OpenAPI 0.4.0-draft (B6 Knowledge Engine): renders the deterministic repository map
 * (modules, internal edges, languages, technologies, entry points, documentation, manifest
 * dependencies), latest AI analysis summary (when available), and BM25 code snippet search.
 * Strictly refuses to fabricate diagrams or dependencies for unanalyzed repositories.
 */
export function ArchitecturePage() {
  const { activeProjectId, setActiveProjectId, baseUrl } = useWorkspace();
  const projectsQuery = useProjects();
  const projects = projectsQuery.data?.data ?? [];

  const selectedProjectId = activeProjectId ?? projects[0]?.id ?? null;
  const architectureQuery = useProjectArchitecture(selectedProjectId);
  const refreshMapMutation = useRefreshProjectArchitecture(selectedProjectId);

  const [selectedComponentId, setSelectedComponentId] = useState<string | null>(null);
  const [dependencyFilter, setDependencyFilter] = useState('');
  const [snippetInput, setSnippetInput] = useState('');
  const [submittedSnippetQuery, setSubmittedSnippetQuery] = useState('');

  const archData = architectureQuery.data?.data ?? null;
  const selectedModuleManifest =
    archData?.modules.find((mod) => mod.manifest === selectedComponentId)?.manifest ?? null;
  const moduleDepsQuery = useProjectDependencies(selectedProjectId, selectedModuleManifest);
  const snippetsQuery = useProjectSnippets(
    selectedProjectId,
    submittedSnippetQuery ? { query: submittedSnippetQuery, limit: 10, maxTokens: 4000 } : null,
  );

  function handleSnippetSearch(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setSubmittedSnippetQuery(snippetInput.trim());
  }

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

  if (projects.length === 0 || !selectedProjectId || !archData) {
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

  const arch = archData;
  const componentMap = new Map(arch.components.map((comp) => [comp.id, comp]));

  const visibleRelationships = selectedComponentId
    ? arch.relationships.filter(
        (rel) =>
          rel.fromComponentId === selectedComponentId ||
          rel.toComponentId === selectedComponentId,
      )
    : arch.relationships;

  const activeDependencies =
    selectedModuleManifest && moduleDepsQuery.data
      ? moduleDepsQuery.data.data
      : arch.dependencies;

  const depSearch = dependencyFilter.trim().toLowerCase();
  const visibleDependencies = depSearch
    ? activeDependencies.filter(
        (dep) =>
          dep.name.toLowerCase().includes(depSearch) ||
          dep.ecosystem.toLowerCase().includes(depSearch) ||
          dep.scope.toLowerCase().includes(depSearch) ||
          (dep.module?.toLowerCase().includes(depSearch) ?? false),
      )
    : activeDependencies;

  const isAnalyzed = arch.analysisStatus === 'ANALYZED';

  return (
    <div className="space-y-5">
      <PageHeader
        title="Architecture"
        description={`Real structural model for ${arch.projectName} — diagrams, dependencies, and snippets reflect Backend analysis only.`}
        actions={
          <>
            <select
              aria-label="Select project for architecture"
              value={selectedProjectId}
              onChange={(event) => {
                setSelectedComponentId(null);
                setSubmittedSnippetQuery('');
                setSnippetInput('');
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
              onClick={() => void refreshMapMutation.mutateAsync()}
              disabled={refreshMapMutation.isPending || architectureQuery.isFetching}
            >
              <RefreshCw
                aria-hidden="true"
                className={`h-3.5 w-3.5 ${refreshMapMutation.isPending ? 'animate-spin' : ''}`}
              />
              Recompute Map
            </Button>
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

      {refreshMapMutation.isError && (
        <ErrorState title="Could not recompute repository map" error={refreshMapMutation.error} />
      )}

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
          {arch.stale && (
            <Badge tone="warning" mono>
              STALE
            </Badge>
          )}
          {arch.truncated && (
            <Badge tone="warning" mono>
              TRUNCATED
            </Badge>
          )}
          <span className="text-[var(--dg-text-secondary)]">
            {arch.analyzedAt
              ? `Map generated ${formatShortTimestamp(arch.analyzedAt)}`
              : 'Not yet analyzed by DocGen Backend'}
          </span>
          {arch.filesCount !== undefined && arch.bytesCount !== undefined && (
            <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
              · {arch.filesCount} files ({formatBytes(arch.bytesCount)})
            </span>
          )}
        </div>
        <Link
          to={`/projects/${arch.projectId}`}
          className="font-mono text-[11px] text-[var(--dg-accent)] hover:underline"
        >
          Open project context →
        </Link>
      </div>

      {arch.stale && (
        <div
          role="status"
          className="flex items-start gap-2 rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] px-4 py-3 text-[12px] text-[var(--dg-text-primary)]"
        >
          <AlertTriangle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-warning)]" />
          <span>
            The project directory is currently unreachable on disk. Showing the last stored
            repository map — code snippet search requires the repository to be accessible.
          </span>
        </div>
      )}

      {/* Server-initiated AI Architectural Analyses (OpenAPI 0.7.0-draft) */}
      <ProjectAnalysesSection projectId={selectedProjectId} />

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

          {/* Latest AI Analysis Summary (B6 AnalysisSummary — explicit when null) */}
          {arch.aiAnalysis !== undefined && (
            <Panel
              title="AI Architectural Analysis"
              subtitle={
                arch.aiAnalysis
                  ? `Model: ${arch.aiAnalysis.model} · analyzed ${formatShortTimestamp(arch.aiAnalysis.createdAt)}`
                  : 'Generated via `docgen analyze` (independent from deterministic map)'
              }
              action={<Cpu aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
            >
              {!arch.aiAnalysis ? (
                <p className="text-[12px] text-[var(--dg-text-secondary)]">
                  No AI architectural analysis has been recorded yet for this project. Run{' '}
                  <code className="font-mono text-[var(--dg-text-primary)]">docgen analyze</code>{' '}
                  to generate a model-assisted architectural summary alongside the deterministic map.
                </p>
              ) : (
                <div className="space-y-3 text-[12px]">
                  <p className="leading-6 text-[var(--dg-text-primary)]">
                    {arch.aiAnalysis.architecture}
                  </p>
                  {arch.aiAnalysis.components.length > 0 && (
                    <div className="grid grid-cols-1 gap-2 md:grid-cols-2">
                      {arch.aiAnalysis.components.map((comp) => (
                        <div
                          key={comp.name}
                          className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-2.5"
                        >
                          <div className="font-semibold text-[var(--dg-text-primary)]">
                            {comp.name}
                          </div>
                          <p className="mt-1 text-[var(--dg-text-secondary)]">{comp.description}</p>
                          {comp.paths.length > 0 && (
                            <p className="mt-1 font-mono text-[11px] text-[var(--dg-text-muted)]">
                              {comp.paths.join(', ')}
                            </p>
                          )}
                        </div>
                      ))}
                    </div>
                  )}
                  {arch.aiAnalysis.observations.length > 0 && (
                    <ul className="list-disc space-y-1 pl-5 text-[var(--dg-text-secondary)]">
                      {arch.aiAnalysis.observations.map((obs, idx) => (
                        <li key={idx}>{obs}</li>
                      ))}
                    </ul>
                  )}
                </div>
              )}
            </Panel>
          )}

          {/* Languages & Entry Points (B6 deterministic metadata) */}
          {((arch.languages && arch.languages.length > 0) ||
            (arch.entryPoints && arch.entryPoints.length > 0)) && (
            <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
              {arch.languages && arch.languages.length > 0 && (
                <Panel
                  title="Languages"
                  subtitle="Readable source files grouped by language"
                  action={<Code2 aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
                >
                  <div className="flex flex-wrap gap-2">
                    {arch.languages.map((lang) => (
                      <div
                        key={lang.name}
                        className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-3 py-1.5 text-[12px]"
                      >
                        <span className="font-medium text-[var(--dg-text-primary)]">
                          {lang.name}
                        </span>
                        <span className="ml-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                          {lang.files} files · {formatBytes(lang.bytes)}
                        </span>
                      </div>
                    ))}
                  </div>
                </Panel>
              )}

              {arch.entryPoints && arch.entryPoints.length > 0 && (
                <Panel
                  title="Entry Points"
                  subtitle="Detected main files, CLI commands, containers, and web pages"
                  action={<Play aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
                >
                  <ul className="divide-y divide-[var(--dg-border-subtle)] text-[12px]">
                    {arch.entryPoints.map((ep) => (
                      <li key={`${ep.kind}-${ep.path}`} className="flex items-start justify-between gap-2 py-2 first:pt-0 last:pb-0">
                        <div className="min-w-0">
                          <div className="font-medium text-[var(--dg-text-primary)]">{ep.name}</div>
                          <div className="truncate font-mono text-[11px] text-[var(--dg-text-muted)]">
                            {ep.path}
                          </div>
                        </div>
                        <Badge tone="neutral" mono>
                          {ep.kind}
                        </Badge>
                      </li>
                    ))}
                  </ul>
                </Panel>
              )}
            </div>
          )}

          {/* Interactive Module Dependency Graph (verified Backend edges only) */}
          {arch.components.length > 0 && (
            <ModuleDependencyGraph
              components={arch.components}
              relationships={arch.relationships}
              selectedComponentId={selectedComponentId}
              onSelectComponent={setSelectedComponentId}
            />
          )}

          {/* Components / Modules Graph & Relationships */}
          {arch.components.length === 0 ? (
            <EmptyState
              title="No build manifests detected in this repository"
              description="No Maven, Gradle, npm, or Python manifests were found. Languages, entry points, documentation, and snippet search remain available above and below."
            />
          ) : (
            <div className="grid grid-cols-1 gap-4 xl:grid-cols-12">
              <Panel
                className="xl:col-span-7"
                title="Components"
                subtitle="Select a component or module to inspect its relationships and dependencies"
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
          )}

          {/* Modules & Dependencies */}
          <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
            <Panel
              title="Modules"
              subtitle="Analyzed internal module boundaries"
              action={<Layers aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
            >
              {arch.modules.length === 0 ? (
                <EmptyState
                  title="No modules detected"
                  description="No recognized build manifests were discovered in this repository."
                />
              ) : (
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
                            <div className="flex flex-wrap items-center gap-1.5">
                              <span className="font-mono text-[var(--dg-text-primary)]">
                                {mod.path}
                              </span>
                              {mod.partial && (
                                <Badge tone="warning" mono>
                                  PARTIAL
                                </Badge>
                              )}
                              {mod.error && (
                                <Badge tone="danger" mono>
                                  ERROR
                                </Badge>
                              )}
                            </div>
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
              )}
            </Panel>

            <Panel
              title="Dependencies"
              subtitle={
                selectedModuleManifest
                  ? `Manifest dependencies declared by ${selectedModuleManifest}`
                  : 'Declared manifest dependencies detected during analysis'
              }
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
              {selectedModuleManifest && moduleDepsQuery.isPending ? (
                <LoadingState label="Loading module dependencies…" />
              ) : selectedModuleManifest && moduleDepsQuery.isError ? (
                <ErrorState
                  title="Could not load module dependencies"
                  error={moduleDepsQuery.error}
                />
              ) : visibleDependencies.length === 0 ? (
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

          {/* Code Snippet Search (B6 GET /projects/{projectId}/snippets) */}
          <Panel
            title="Code Snippet Search"
            subtitle="BM25 lexical search over readable project files (exact context agents receive; secrets redacted)"
            action={<Search aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
          >
            <form onSubmit={handleSnippetSearch} className="mb-3 flex flex-wrap gap-2">
              <div className="min-w-[220px] flex-1">
                <Input
                  type="search"
                  aria-label="Search project code snippets"
                  placeholder="Search symbols, identifiers, or requests (e.g. path policy)…"
                  value={snippetInput}
                  onChange={(event) => setSnippetInput(event.target.value)}
                />
              </div>
              <Button type="submit" size="md" variant="primary" disabled={!snippetInput.trim()}>
                Search Snippets
              </Button>
            </form>

            {!submittedSnippetQuery ? (
              <p className="text-[12px] text-[var(--dg-text-muted)]">
                Enter keywords or code symbols to inspect the exact BM25 snippets DocGen selects
                within the agent token budget.
              </p>
            ) : snippetsQuery.isPending ? (
              <LoadingState label="Searching repository snippets…" />
            ) : snippetsQuery.isError ? (
              <ErrorState
                title="Could not search project snippets"
                error={snippetsQuery.error}
                onRetry={() => void snippetsQuery.refetch()}
              />
            ) : snippetsQuery.data.data.snippets.length === 0 ? (
              <EmptyState
                title="No matching snippets"
                description={`No readable repository files matched "${submittedSnippetQuery}".`}
              />
            ) : (
              <div className="space-y-3">
                <div className="flex flex-wrap items-center gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                  <span>{snippetsQuery.data.data.snippets.length} snippet(s)</span>
                  <span>·</span>
                  <span>~{snippetsQuery.data.data.tokens} tokens</span>
                  {snippetsQuery.data.data.terms.length > 0 && (
                    <>
                      <span>·</span>
                      <span>terms: {snippetsQuery.data.data.terms.join(', ')}</span>
                    </>
                  )}
                  {snippetsQuery.data.data.partial && (
                    <Badge tone="warning" mono>
                      PARTIAL_SEARCH
                    </Badge>
                  )}
                </div>
                <ul className="space-y-2.5" aria-label="Matched code snippets">
                  {snippetsQuery.data.data.snippets.map((snippet, idx) => (
                    <li
                      key={`${snippet.path}:${snippet.startLine}-${snippet.endLine}-${idx}`}
                      className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3"
                    >
                      <div className="flex flex-wrap items-center justify-between gap-2 text-[11px]">
                        <span className="font-mono font-medium text-[var(--dg-text-primary)]">
                          {snippet.path}:{snippet.startLine}–{snippet.endLine}
                        </span>
                        <div className="flex items-center gap-1.5 font-mono text-[var(--dg-text-muted)]">
                          {snippet.language && <Badge tone="neutral">{snippet.language}</Badge>}
                          <span>score {snippet.score.toFixed(2)}</span>
                          <span>·</span>
                          <span>{snippet.tokens} tok</span>
                        </div>
                      </div>
                      {snippet.label && (
                        <div className="mt-1 font-mono text-[11px] text-[var(--dg-accent)]">
                          {snippet.label}
                        </div>
                      )}
                      <pre className="mt-2 overflow-x-auto rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-2.5 font-mono text-[11px] leading-5 text-[var(--dg-text-secondary)]">
                        <code>{snippet.text}</code>
                      </pre>
                    </li>
                  ))}
                </ul>
              </div>
            )}
          </Panel>
        </>
      )}

      {/* Repository Structure / Indexed Documentation */}
      {arch.structure.length > 0 && (
        <Panel
          title="Repository Structure"
          subtitle="Top-level structure and documentation files indexed by Backend"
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
