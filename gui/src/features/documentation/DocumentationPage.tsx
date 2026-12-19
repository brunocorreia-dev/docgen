import {
  BookOpen,
  FileText,
  Link2,
  Lock,
  RefreshCw,
  Search,
} from 'lucide-react';
import { useState } from 'react';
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
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import { useDocumentDetail, useDocuments } from '@/hooks/useDocumentation';
import { useProjects } from '@/hooks/useProjects';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import { DocumentKindSchema, type DocumentKind } from '@/types/domain';

const DOC_KINDS: DocumentKind[] = ['README', 'ARCHITECTURE', 'ADR', 'GUIDE', 'API', 'OTHER'];

function parseKind(raw: string | null): DocumentKind | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = DocumentKindSchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

/**
 * Read-only engineering Documentation workspace (/documentation and /documentation/:documentId).
 * Renders Markdown strictly through SafeMarkdown (D-13) and never offers direct editing
 * unless the Backend explicitly advertises a supported write operation.
 */
export function DocumentationPage() {
  const { documentId: routeDocumentId } = useParams<{ documentId?: string }>();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const { activeProjectId, baseUrl } = useWorkspace();

  const projectsQuery = useProjects();
  const kindFilter = parseKind(searchParams.get('kind'));
  const urlProjectId = searchParams.get('projectId');
  const effectiveProjectId = urlProjectId ?? activeProjectId ?? null;
  const [searchInput, setSearchInput] = useState(searchParams.get('q') ?? '');

  const documentsQuery = useDocuments({
    projectId: effectiveProjectId,
    kind: kindFilter,
    query: searchInput,
  });

  const documents = documentsQuery.data?.data ?? [];
  const activeDocumentId = routeDocumentId ?? documents[0]?.id ?? null;
  const detailQuery = useDocumentDetail(activeDocumentId);

  function updateParam(key: string, value: string | null) {
    const next = new URLSearchParams(searchParams);
    if (!value || value === 'ALL') {
      next.delete(key);
    } else {
      next.set(key, value);
    }
    setSearchParams(next, { replace: true });
  }

  if (documentsQuery.isPending) {
    return (
      <div>
        <PageHeader
          title="Documentation"
          description="Browse and search generated and repository Markdown documentation safely."
        />
        <LoadingState label="Loading documentation index…" />
      </div>
    );
  }

  if (documentsQuery.isError) {
    return (
      <div>
        <PageHeader
          title="Documentation"
          description="Browse and search generated and repository Markdown documentation safely."
        />
        {isApiError(documentsQuery.error) &&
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
        )}
      </div>
    );
  }

  const projects = projectsQuery.data?.data ?? [];

  return (
    <div className="space-y-5">
      <PageHeader
        title="Documentation"
        description="Browse and search generated and repository Markdown documentation safely."
        actions={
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
        }
      />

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
    </div>
  );
}
