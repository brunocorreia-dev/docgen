import {
  BookOpen,
  FileText,
  HelpCircle,
  Link2,
  Lock,
  RefreshCw,
  Search,
  Sparkles,
} from 'lucide-react';
import { useMemo, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { SafeMarkdown } from '@/components/shared/SafeMarkdown';
import { Alert } from '@/components/ui/Alert';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { Tabs } from '@/components/ui/Tabs';
import { useDocumentDetail, useDocuments } from '@/hooks/useDocumentation';
import { useProjects } from '@/hooks/useProjects';
import { formatShortTimestamp } from '@/lib/format';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import { isApiError } from '@/services/api/errors';
import { DocumentKindSchema, type DocumentKind } from '@/types/domain';
import { HELP_GUIDES } from './helpGuides';

const DOC_KINDS: DocumentKind[] = ['README', 'ARCHITECTURE', 'ADR', 'GUIDE', 'API', 'OTHER'];

function parseKind(raw: string | null): DocumentKind | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = DocumentKindSchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

/**
 * Integrated Documentation & Help Center (/documentation and /documentation/:documentId).
 * Combines offline built-in DocGen Help & Guides (14 bilingual guides, zero external requests)
 * with Backend Project Documentation (GET /api/v1/documents). Handles 404 gracefully while
 * project docs await Backend phase B8. Renders Markdown strictly via SafeMarkdown (D-13).
 */
export function DocumentationPage() {
  const { documentId: routeDocumentId } = useParams<{ documentId?: string }>();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const { activeProjectId, baseUrl } = useWorkspace();
  const { locale, setOnboardingOpen, t } = useUiPreferences();

  const projectsQuery = useProjects();
  const kindFilter = parseKind(searchParams.get('kind'));
  const urlProjectId = searchParams.get('projectId');
  const effectiveProjectId = urlProjectId ?? activeProjectId ?? null;
  const [searchInput, setSearchInput] = useState(searchParams.get('q') ?? '');

  const [tabOverride, setTabOverride] = useState<'project' | 'help' | null>(
    searchParams.get('tab') === 'help' ? 'help' : null,
  );
  const [guideSearch, setGuideSearch] = useState('');
  const [selectedGuideId, setSelectedGuideId] = useState<string>(HELP_GUIDES[0]!.id);

  const documentsQuery = useDocuments({
    projectId: effectiveProjectId,
    kind: kindFilter,
    query: searchInput,
  });

  const isDocumentsNotFound =
    documentsQuery.isError &&
    isApiError(documentsQuery.error) &&
    documentsQuery.error.kind === 'NOT_FOUND';

  const activeTab: 'project' | 'help' =
    tabOverride ?? (isDocumentsNotFound ? 'help' : 'project');

  const documents = documentsQuery.data?.data ?? [];
  const activeDocumentId = routeDocumentId ?? documents[0]?.id ?? null;
  const detailQuery = useDocumentDetail(activeTab === 'project' ? activeDocumentId : null);

  const filteredGuides = useMemo(() => {
    const q = guideSearch.trim().toLowerCase();
    if (!q) return HELP_GUIDES;
    return HELP_GUIDES.filter(
      (guide) =>
        guide.title[locale].toLowerCase().includes(q) ||
        guide.summary[locale].toLowerCase().includes(q) ||
        guide.markdown[locale].toLowerCase().includes(q),
    );
  }, [guideSearch, locale]);

  const activeGuide =
    filteredGuides.find((g) => g.id === selectedGuideId) ?? filteredGuides[0] ?? HELP_GUIDES[0]!;

  function updateParam(key: string, value: string | null) {
    const next = new URLSearchParams(searchParams);
    if (!value || value === 'ALL') {
      next.delete(key);
    } else {
      next.set(key, value);
    }
    setSearchParams(next, { replace: true });
  }

  const projects = projectsQuery.data?.data ?? [];

  return (
    <div className="space-y-5">
      <PageHeader
        title="Documentation"
        description="Browse built-in local DocGen guides and repository Markdown documentation safely."
        actions={
          <div className="flex flex-wrap items-center gap-2">
            <Button size="sm" variant="ghost" onClick={() => setOnboardingOpen(true)}>
              <Sparkles aria-hidden="true" className="h-3.5 w-3.5" />
              {t('settings.reopenOnboarding')}
            </Button>
            {activeTab === 'project' && (
              <Button
                size="sm"
                variant="secondary"
                onClick={() => {
                  void documentsQuery.refetch();
                  void detailQuery.refetch();
                }}
                disabled={documentsQuery.isFetching || detailQuery.isFetching}
              >
                <RefreshCw
                  aria-hidden="true"
                  className={`h-3.5 w-3.5 ${documentsQuery.isFetching ? 'animate-spin' : ''}`}
                />
                Refresh
              </Button>
            )}
          </div>
        }
      />

      <Tabs<'project' | 'help'>
        ariaLabel="Documentation sections"
        activeTab={activeTab}
        onChange={setTabOverride}
        tabs={[
          {
            id: 'project',
            label: t('docs.tabProject'),
            icon: <FileText aria-hidden="true" className="h-3.5 w-3.5" />,
            badge:
              !documentsQuery.isError && documents.length > 0 ? (
                <Badge tone="neutral" mono>
                  {documents.length}
                </Badge>
              ) : undefined,
          },
          {
            id: 'help',
            label: t('docs.tabHelp'),
            icon: <HelpCircle aria-hidden="true" className="h-3.5 w-3.5" />,
            badge: (
              <Badge tone="info" mono>
                {HELP_GUIDES.length}
              </Badge>
            ),
          },
        ]}
      />

      {activeTab === 'help' ? (
        <div className="space-y-4">
          {isDocumentsNotFound && (
            <Alert tone="info" title={t('docs.futureNoticeTitle')}>
              {t('docs.futureNoticeBody')}
            </Alert>
          )}

          <div className="relative max-w-md">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-[var(--dg-text-muted)]"
            />
            <Input
              type="search"
              aria-label="Search built-in help guides"
              placeholder={
                locale === 'pt-BR'
                  ? 'Buscar nos guias locais do DocGen…'
                  : 'Search built-in DocGen guides…'
              }
              value={guideSearch}
              onChange={(event) => setGuideSearch(event.target.value)}
              className="pl-8"
            />
          </div>

          <div className="grid grid-cols-1 gap-4 xl:grid-cols-12">
            <Panel
              className="xl:col-span-4"
              title={t('docs.tabHelp')}
              subtitle={`${filteredGuides.length} offline guide(s) · zero external network calls`}
              action={<BookOpen aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
            >
              {filteredGuides.length === 0 ? (
                <EmptyState
                  title="No matching guides"
                  description="Try a different keyword or clear the search box."
                />
              ) : (
                <ul className="divide-y divide-[var(--dg-border-subtle)]" aria-label="Built-in guides">
                  {filteredGuides.map((guide) => {
                    const selected = guide.id === activeGuide.id;
                    return (
                      <li key={guide.id} className="py-1.5 first:pt-0 last:pb-0">
                        <button
                          type="button"
                          aria-current={selected ? 'page' : undefined}
                          onClick={() => setSelectedGuideId(guide.id)}
                          className={`w-full rounded-[var(--dg-radius-md)] border p-2.5 text-left transition-colors cursor-pointer ${
                            selected
                              ? 'border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)]'
                              : 'border-transparent hover:border-[var(--dg-border-subtle)] hover:bg-[var(--dg-bg-canvas)]'
                          }`}
                        >
                          <div className="flex items-center justify-between gap-2">
                            <span className="text-[13px] font-medium text-[var(--dg-text-primary)]">
                              {guide.title[locale]}
                            </span>
                            <Badge tone="neutral" mono>
                              {guide.category}
                            </Badge>
                          </div>
                          <p className="mt-1 text-[11px] text-[var(--dg-text-secondary)]">
                            {guide.summary[locale]}
                          </p>
                        </button>
                      </li>
                    );
                  })}
                </ul>
              )}
            </Panel>

            <div className="xl:col-span-8">
              <Panel
                title={activeGuide.title[locale]}
                subtitle={activeGuide.summary[locale]}
                action={
                  <Badge tone="info" mono>
                    OFFLINE GUIDE
                  </Badge>
                }
              >
                <SafeMarkdown content={activeGuide.markdown[locale]} />
              </Panel>
            </div>
          </div>
        </div>
      ) : documentsQuery.isPending ? (
        <LoadingState label="Loading documentation index…" />
      ) : isDocumentsNotFound ? (
        <Alert
          tone="info"
          title={t('docs.futureNoticeTitle')}
          action={
            <Button size="sm" variant="primary" onClick={() => setTabOverride('help')}>
              {t('docs.tabHelp')}
            </Button>
          }
        >
          {t('docs.futureNoticeBody')}
        </Alert>
      ) : documentsQuery.isError ? (
        isApiError(documentsQuery.error) &&
        documentsQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={documentsQuery.error.message}
            onRetry={() => void documentsQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load documentation"
            error={documentsQuery.error}
            onRetry={() => void documentsQuery.refetch()}
          />
        )
      ) : (
        <>
          {/* Search & filter bar */}
          <div className="flex flex-wrap items-end gap-3 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3">
            <div className="min-w-[220px] flex-1">
              <label
                htmlFor="docs-search-input"
                className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
              >
                Search Documents
              </label>
              <div className="relative">
                <Search
                  aria-hidden="true"
                  className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-[var(--dg-text-muted)]"
                />
                <Input
                  id="docs-search-input"
                  type="search"
                  placeholder="Title, repository path, or content…"
                  value={searchInput}
                  onChange={(event) => {
                    setSearchInput(event.target.value);
                    updateParam('q', event.target.value || null);
                  }}
                  className="pl-8"
                />
              </div>
            </div>

            <div className="w-full sm:w-44">
              <label
                htmlFor="docs-kind-filter"
                className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
              >
                Category
              </label>
              <select
                id="docs-kind-filter"
                aria-label="Filter by document kind"
                value={kindFilter}
                onChange={(event) => updateParam('kind', event.target.value)}
                className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
              >
                <option value="ALL">ALL KINDS</option>
                {DOC_KINDS.map((kind) => (
                  <option key={kind} value={kind}>
                    {kind}
                  </option>
                ))}
              </select>
            </div>

            <div className="w-full sm:w-52">
              <label
                htmlFor="docs-project-filter"
                className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
              >
                Project Scope
              </label>
              <select
                id="docs-project-filter"
                aria-label="Filter documents by project"
                value={effectiveProjectId ?? ''}
                onChange={(event) => updateParam('projectId', event.target.value || null)}
                className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 text-[12px] text-[var(--dg-text-primary)]"
              >
                <option value="">All workspace projects</option>
                {projects.map((project) => (
                  <option key={project.id} value={project.id}>
                    {project.name}
                  </option>
                ))}
              </select>
            </div>
          </div>

          {documents.length === 0 ? (
            <EmptyState
              title="No documents found"
              description="No generated or indexed Markdown documents match the active search and project scope."
            />
          ) : (
            <div className="grid grid-cols-1 gap-4 xl:grid-cols-12">
              {/* Document Index List */}
              <Panel
                className="xl:col-span-4"
                title="Documents"
                subtitle={`${documents.length} document(s)`}
                action={<BookOpen aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
              >
                <ul className="divide-y divide-[var(--dg-border-subtle)]" aria-label="Document list">
                  {documents.map((doc) => {
                    const isSelected = doc.id === activeDocumentId;
                    return (
                      <li key={doc.id} className="py-1.5 first:pt-0 last:pb-0">
                        <button
                          type="button"
                          aria-current={isSelected ? 'page' : undefined}
                          onClick={() => navigate(`/documentation/${doc.id}`)}
                          className={`w-full rounded-[var(--dg-radius-md)] border p-2.5 text-left transition-colors cursor-pointer ${
                            isSelected
                              ? 'border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)]'
                              : 'border-transparent hover:border-[var(--dg-border-subtle)] hover:bg-[var(--dg-bg-canvas)]'
                          }`}
                        >
                          <div className="flex items-center justify-between gap-2">
                            <span className="truncate text-[13px] font-medium text-[var(--dg-text-primary)]">
                              {doc.title}
                            </span>
                            <Badge tone="neutral" mono>
                              {doc.kind}
                            </Badge>
                          </div>
                          <p className="mt-1 truncate font-mono text-[11px] text-[var(--dg-text-muted)]">
                            {doc.path}
                          </p>
                          <div className="mt-1.5 flex items-center justify-between gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                            <span>{doc.projectName}</span>
                            <span className="tabular-nums">{formatShortTimestamp(doc.updatedAt)}</span>
                          </div>
                        </button>
                      </li>
                    );
                  })}
                </ul>
              </Panel>

              {/* Document SafeMarkdown Reader + References */}
              <div className="space-y-4 xl:col-span-8">
                {detailQuery.isPending ? (
                  <LoadingState label="Loading document content…" />
                ) : detailQuery.isError ? (
                  <ErrorState
                    title="Could not load document"
                    error={detailQuery.error}
                    onRetry={() => void detailQuery.refetch()}
                  />
                ) : detailQuery.data ? (
                  <>
                    <Panel
                      title={detailQuery.data.data.title}
                      subtitle={detailQuery.data.data.path}
                      action={
                        <div className="flex flex-wrap items-center gap-1.5">
                          <Badge tone="info" mono>
                            {detailQuery.data.data.source}
                          </Badge>
                          {!detailQuery.data.data.writable && (
                            <Badge tone="neutral" mono>
                              <Lock aria-hidden="true" className="h-3 w-3" />
                              READ_ONLY
                            </Badge>
                          )}
                        </div>
                      }
                    >
                      <div className="mb-4 flex flex-wrap items-center gap-3 border-b border-[var(--dg-border-subtle)] pb-3 font-mono text-[11px] text-[var(--dg-text-muted)]">
                        <Link
                          to={`/projects/${detailQuery.data.data.projectId}`}
                          className="text-[var(--dg-accent)] hover:underline"
                        >
                          project: {detailQuery.data.data.projectName}
                        </Link>
                        <span>·</span>
                        <span>updated: {formatShortTimestamp(detailQuery.data.data.updatedAt)}</span>
                        {detailQuery.data.data.generatedBy && (
                          <>
                            <span>·</span>
                            <span>agent: {detailQuery.data.data.generatedBy}</span>
                          </>
                        )}
                      </div>

                      <SafeMarkdown content={detailQuery.data.data.content} />
                    </Panel>

                    <Panel
                      title="References"
                      subtitle="Related contracts, ADRs, and repository files"
                      action={<Link2 aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
                    >
                      {detailQuery.data.data.references.length === 0 ? (
                        <p className="text-[12px] text-[var(--dg-text-muted)]">
                          No explicit references recorded for this document.
                        </p>
                      ) : (
                        <ul className="divide-y divide-[var(--dg-border-subtle)] text-[12px]">
                          {detailQuery.data.data.references.map((ref) => (
                            <li
                              key={`${ref.kind}-${ref.targetPath}`}
                              className="flex flex-wrap items-center justify-between gap-2 py-2 first:pt-0 last:pb-0"
                            >
                              <div className="flex items-center gap-2">
                                <FileText
                                  aria-hidden="true"
                                  className="h-3.5 w-3.5 shrink-0 text-[var(--dg-text-muted)]"
                                />
                                <span className="text-[var(--dg-text-primary)]">{ref.label}</span>
                              </div>
                              <div className="flex items-center gap-2">
                                <Badge tone="neutral" mono>
                                  {ref.kind}
                                </Badge>
                                <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                                  {ref.targetPath}
                                </span>
                              </div>
                            </li>
                          ))}
                        </ul>
                      )}
                    </Panel>
                  </>
                ) : null}
              </div>
            </div>
          )}
        </>
      )}
    </div>
  );
}
