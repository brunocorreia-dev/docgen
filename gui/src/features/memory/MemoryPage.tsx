import {
  BookMarked,
  Database,
  Edit3,
  FolderSync,
  Globe,
  History,
  Link2Off,
  Lock,
  RefreshCw,
  Save,
  Search,
  Trash2,
  X,
} from 'lucide-react';
import { useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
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
import { ConfirmDialog } from '@/components/ui/ConfirmDialog';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import {
  useDeleteMemoryEntry,
  useDisconnectObsidianVault,
  useMemoryEntries,
  useMemoryEntryDetail,
  useMemoryOverview,
  useUpdateMemoryEntry,
} from '@/hooks/useMemory';
import { useProjects } from '@/hooks/useProjects';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import {
  MEMORY_CATEGORIES,
  MemoryCategorySchema,
  MemoryScopeSchema,
  MemorySourceSchema,
  type MemoryCategory,
  type MemoryScope,
  type MemorySource,
} from '@/types/domain';
import { ConnectVaultDialog } from './ConnectVaultDialog';

function parseSource(raw: string | null): MemorySource | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = MemorySourceSchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

function parseScope(raw: string | null): MemoryScope | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = MemoryScopeSchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

function parseCategory(raw: string | null): MemoryCategory | 'ALL' {
  if (!raw) return 'ALL';
  const parsed = MemoryCategorySchema.safeParse(raw);
  return parsed.success ? parsed.data : 'ALL';
}

function MemorySourceBadge({ source }: { source: MemorySource }) {
  return source === 'H2' ? (
    <Badge tone="info" mono>
      H2 · Operational
    </Badge>
  ) : (
    <Badge tone="accent" mono>
      Vault · Markdown
    </Badge>
  );
}

/**
 * Persistent Memory workspace (/memory).
 * Clearly distinguishes authoritative operational H2 memory from external Markdown notes
 * in an optional Obsidian vault. Edit and delete actions are rendered strictly when the
 * Backend advertises `writable` / `deletable` on the selected entry.
 */
export function MemoryPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const { activeProjectId, baseUrl } = useWorkspace();

  const projectsQuery = useProjects();
  const overviewQuery = useMemoryOverview();

  const sourceFilter = parseSource(searchParams.get('source'));
  const scopeFilter = parseScope(searchParams.get('scope'));
  const categoryFilter = parseCategory(searchParams.get('category'));
  const urlProjectId = searchParams.get('projectId');
  const effectiveProjectId = urlProjectId ?? activeProjectId ?? null;
  const [searchInput, setSearchInput] = useState(searchParams.get('q') ?? '');

  const entriesQuery = useMemoryEntries({
    source: sourceFilter,
    scope: scopeFilter,
    category: categoryFilter,
    projectId: scopeFilter === 'GLOBAL' ? null : effectiveProjectId,
    query: searchInput,
  });

  const entries = entriesQuery.data?.data ?? [];
  const [selectedEntryId, setSelectedEntryId] = useState<string | null>(null);
  const activeEntryId =
    entries.find((e) => e.id === selectedEntryId)?.id ?? entries[0]?.id ?? null;
  const detailQuery = useMemoryEntryDetail(activeEntryId);

  const [connectOpen, setConnectOpen] = useState(false);
  const [disconnectOpen, setDisconnectOpen] = useState(false);
  const [deleteTargetId, setDeleteTargetId] = useState<string | null>(null);
  const [editing, setEditing] = useState(false);
  const [draftContent, setDraftContent] = useState('');

  const disconnectMutation = useDisconnectObsidianVault();
  const updateMutation = useUpdateMemoryEntry();
  const deleteMutation = useDeleteMemoryEntry();

  function updateParam(key: string, value: string | null) {
    const next = new URLSearchParams(searchParams);
    if (!value || value === 'ALL') {
      next.delete(key);
    } else {
      next.set(key, value);
    }
    setSearchParams(next, { replace: true });
  }

  function clearFilters() {
    setSearchInput('');
    setSearchParams({}, { replace: true });
  }

  if (overviewQuery.isPending || entriesQuery.isPending) {
    return (
      <div>
        <PageHeader
          title="Memory"
          description="Persistent operational knowledge in H2 and optional external Obsidian Markdown vault."
        />
        <LoadingState label="Loading persistent memory…" />
      </div>
    );
  }

  const primaryError = overviewQuery.error ?? entriesQuery.error;
  if (primaryError || !overviewQuery.data) {
    return (
      <div>
        <PageHeader
          title="Memory"
          description="Persistent operational knowledge in H2 and optional external Obsidian Markdown vault."
        />
        {isApiError(primaryError) && primaryError.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={primaryError.message}
            onRetry={() => {
              void overviewQuery.refetch();
              void entriesQuery.refetch();
            }}
          />
        ) : (
          <ErrorState
            title="Could not load memory workspace"
            error={primaryError}
            onRetry={() => {
              void overviewQuery.refetch();
              void entriesQuery.refetch();
            }}
          />
        )}
      </div>
    );
  }

  const overview = overviewQuery.data.data;
  const { operationalH2, obsidianVault } = overview.status;
  const projects = projectsQuery.data?.data ?? [];
  const selectedDetail = detailQuery.data?.data ?? null;

  const hasActiveFilter =
    sourceFilter !== 'ALL' ||
    scopeFilter !== 'ALL' ||
    categoryFilter !== 'ALL' ||
    Boolean(urlProjectId) ||
    Boolean(searchInput.trim());

  async function handleSaveEdit() {
    if (!selectedDetail) return;
    try {
      await updateMutation.mutateAsync({ entryId: selectedDetail.id, content: draftContent });
      setEditing(false);
    } catch {
      // Mutation error rendered inline below.
    }
  }

  async function handleConfirmDelete() {
    if (!deleteTargetId) return;
    try {
      await deleteMutation.mutateAsync(deleteTargetId);
      setDeleteTargetId(null);
      setSelectedEntryId(null);
      setEditing(false);
    } catch {
      setDeleteTargetId(null);
    }
  }

  async function handleConfirmDisconnect() {
    try {
      await disconnectMutation.mutateAsync();
      setDisconnectOpen(false);
    } catch {
      setDisconnectOpen(false);
    }
  }

  return (
    <div className="space-y-5">
      <PageHeader
        title="Memory"
        description="Operational H2 knowledge store and optional Obsidian Markdown vault integration."
        actions={
          <Button
            size="sm"
            variant="secondary"
            onClick={() => {
              void overviewQuery.refetch();
              void entriesQuery.refetch();
            }}
            disabled={overviewQuery.isFetching || entriesQuery.isFetching}
          >
            <RefreshCw
              aria-hidden="true"
              className={`h-3.5 w-3.5 ${overviewQuery.isFetching ? 'animate-spin' : ''}`}
            />
            Refresh
          </Button>
        }
      />

      {/* Top row: Clear separation of Operational H2 vs Optional Obsidian Markdown Vault */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-2">
        <Panel
          title="Operational Memory (H2)"
          subtitle="Built-in local database — always active independently of Obsidian"
          action={<Database aria-hidden="true" className="h-4 w-4 text-[var(--dg-info)]" />}
        >
          <div className="space-y-3 text-[12px]">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2">
                <MemorySourceBadge source="H2" />
                <Badge
                  tone={operationalH2.status === 'HEALTHY' ? 'success' : 'danger'}
                  mono
                >
                  {operationalH2.status}
                </Badge>
              </div>
              <span className="font-mono tabular-nums text-[var(--dg-text-primary)]">
                {operationalH2.entryCount} entry(ies)
              </span>
            </div>
            <p className="text-[var(--dg-text-secondary)]">
              Stores authoritative task decisions, troubleshooting notes, and project context
              encrypted at rest inside DocGen&apos;s local data directory.
            </p>
            <div className="font-mono text-[11px] text-[var(--dg-text-muted)]">
              Last updated: {formatShortTimestamp(operationalH2.lastUpdatedAt)}
            </div>
          </div>
        </Panel>

        <Panel
          title="External Markdown Vault (Obsidian · Optional)"
          subtitle="Optional knowledge base indexed locally via Backend"
          action={<FolderSync aria-hidden="true" className="h-4 w-4 text-[var(--dg-accent)]" />}
        >
          <div className="space-y-3 text-[12px]">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="flex flex-wrap items-center gap-2">
                <MemorySourceBadge source="OBSIDIAN" />
                <Badge tone={obsidianVault.connected ? 'success' : 'neutral'} mono>
                  {obsidianVault.connected ? 'CONNECTED' : 'DISCONNECTED'}
                </Badge>
                <Badge tone="neutral" mono>
                  index: {obsidianVault.indexStatus}
                </Badge>
              </div>
              {obsidianVault.connected ? (
                <Button
                  size="sm"
                  variant="danger"
                  onClick={() => setDisconnectOpen(true)}
                >
                  <Link2Off aria-hidden="true" className="h-3.5 w-3.5" />
                  Disconnect Vault
                </Button>
              ) : (
                <Button size="sm" variant="primary" onClick={() => setConnectOpen(true)}>
                  <FolderSync aria-hidden="true" className="h-3.5 w-3.5" />
                  Connect Vault
                </Button>
              )}
            </div>

            {obsidianVault.connected ? (
              <div className="space-y-1">
                <p className="font-mono text-[11px] text-[var(--dg-text-primary)]">
                  Vault path: {obsidianVault.vaultPath}
                </p>
                <p className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                  Indexed Markdown notes: {obsidianVault.noteCount ?? 0}
                </p>
              </div>
            ) : (
              <p className="text-[var(--dg-text-secondary)]">
                Obsidian is optional and not required to use DocGen. Connect a local vault directory
                if you want agents and search to reference your personal Markdown notes.
              </p>
            )}
          </div>
        </Panel>
      </div>

      {/* Category quick filters (highlighting Technical Decisions) */}
      <div className="flex flex-wrap items-center gap-1.5" role="group" aria-label="Memory categories">
        <Button
          size="sm"
          variant={categoryFilter === 'ALL' ? 'primary' : 'secondary'}
          onClick={() => updateParam('category', 'ALL')}
        >
          All Categories
        </Button>
        {overview.categories.map((cat) => (
          <Button
            key={cat.category}
            size="sm"
            variant={categoryFilter === cat.category ? 'primary' : 'secondary'}
            onClick={() => updateParam('category', cat.category)}
          >
            <span className="font-mono text-[11px]">{cat.category}</span>
            <span className="font-mono text-[11px] opacity-75">({cat.count})</span>
          </Button>
        ))}
      </div>

      {/* Search & Filter Toolbar */}
      <div className="flex flex-wrap items-end gap-3 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-3">
        <div className="min-w-[200px] flex-1">
          <label
            htmlFor="memory-search-input"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Search Knowledge
          </label>
          <div className="relative">
            <Search
              aria-hidden="true"
              className="pointer-events-none absolute left-2.5 top-2 h-4 w-4 text-[var(--dg-text-muted)]"
            />
            <Input
              id="memory-search-input"
              type="search"
              placeholder="Decisions, tags, conventions, notes…"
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
            htmlFor="memory-source-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Storage Origin
          </label>
          <select
            id="memory-source-filter"
            aria-label="Filter by memory source"
            value={sourceFilter}
            onChange={(event) => updateParam('source', event.target.value)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
          >
            <option value="ALL">ALL SOURCES</option>
            <option value="H2">H2 (Operational)</option>
            <option value="OBSIDIAN">OBSIDIAN (Vault)</option>
          </select>
        </div>

        <div className="w-full sm:w-40">
          <label
            htmlFor="memory-scope-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Scope
          </label>
          <select
            id="memory-scope-filter"
            aria-label="Filter by memory scope"
            value={scopeFilter}
            onChange={(event) => updateParam('scope', event.target.value)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
          >
            <option value="ALL">GLOBAL + PROJECT</option>
            <option value="GLOBAL">GLOBAL ONLY</option>
            <option value="PROJECT">PROJECT ONLY</option>
          </select>
        </div>

        <div className="w-full sm:w-48">
          <label
            htmlFor="memory-project-filter"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Project
          </label>
          <select
            id="memory-project-filter"
            aria-label="Filter memory by project"
            value={effectiveProjectId ?? ''}
            onChange={(event) => updateParam('projectId', event.target.value || null)}
            disabled={scopeFilter === 'GLOBAL'}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 text-[12px] text-[var(--dg-text-primary)] disabled:opacity-50"
          >
            <option value="">All workspace projects</option>
            {projects.map((project) => (
              <option key={project.id} value={project.id}>
                {project.name}
              </option>
            ))}
          </select>
        </div>

        <div className="w-full sm:w-48">
          <label
            htmlFor="memory-category-select"
            className="mb-1 block text-[11px] font-semibold uppercase tracking-[0.06em] text-[var(--dg-text-muted)]"
          >
            Category
          </label>
          <select
            id="memory-category-select"
            aria-label="Filter by memory category"
            value={categoryFilter}
            onChange={(event) => updateParam('category', event.target.value)}
            className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
          >
            <option value="ALL">ALL CATEGORIES</option>
            {MEMORY_CATEGORIES.map((category) => (
              <option key={category} value={category}>
                {category}
              </option>
            ))}
          </select>
        </div>

        {hasActiveFilter && (
          <Button size="md" variant="ghost" onClick={clearFilters}>
            <X aria-hidden="true" className="h-3.5 w-3.5" />
            Reset
          </Button>
        )}
      </div>

      {/* Main Master-Detail Knowledge Explorer */}
      {entries.length === 0 ? (
        <EmptyState
          title="No memory entries match this filter"
          description={
            sourceFilter === 'OBSIDIAN' && !obsidianVault.connected
              ? 'No Obsidian vault is currently connected. Connect an optional vault above or switch to H2 operational memory.'
              : 'Adjust search or category filters to browse recorded decisions and notes.'
          }
          action={
            hasActiveFilter ? (
              <Button size="sm" variant="secondary" onClick={clearFilters}>
                Reset filters
              </Button>
            ) : undefined
          }
        />
      ) : (
        <div className="grid grid-cols-1 gap-4 xl:grid-cols-12">
          {/* Entries list */}
          <Panel
            className="xl:col-span-5"
            title="Knowledge Entries"
            subtitle={`${entries.length} entry(ies) matching current filters`}
            action={<BookMarked aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
          >
            <ul className="divide-y divide-[var(--dg-border-subtle)]" aria-label="Memory entries">
              {entries.map((entry) => {
                const isSelected = entry.id === activeEntryId;
                return (
                  <li key={entry.id} className="py-1.5 first:pt-0 last:pb-0">
                    <button
                      type="button"
                      aria-pressed={isSelected}
                      onClick={() => {
                        setSelectedEntryId(entry.id);
                        setEditing(false);
                        updateMutation.reset();
                      }}
                      className={`w-full rounded-[var(--dg-radius-md)] border p-3 text-left transition-colors cursor-pointer ${
                        isSelected
                          ? 'border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)]'
                          : 'border-transparent hover:border-[var(--dg-border-subtle)] hover:bg-[var(--dg-bg-canvas)]'
                      }`}
                    >
                      <div className="flex flex-wrap items-center gap-1.5">
                        <MemorySourceBadge source={entry.source} />
                        <Badge tone="neutral" mono>
                          {entry.category}
                        </Badge>
                        {entry.scope === 'GLOBAL' ? (
                          <Badge tone="neutral" mono>
                            <Globe aria-hidden="true" className="h-3 w-3" />
                            GLOBAL
                          </Badge>
                        ) : (
                          <Badge tone="neutral" mono>
                            {entry.projectName ?? 'PROJECT'}
                          </Badge>
                        )}
                      </div>

                      <p className="mt-1.5 text-[13px] font-medium text-[var(--dg-text-primary)]">
                        {entry.title}
                      </p>
                      <p className="mt-1 line-clamp-2 text-[12px] text-[var(--dg-text-secondary)]">
                        {entry.summary}
                      </p>
                      <div className="mt-2 flex items-center justify-between gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                        <span>{entry.tags.slice(0, 3).join(' · ') || entry.id}</span>
                        <span className="tabular-nums">{formatShortTimestamp(entry.updatedAt)}</span>
                      </div>
                    </button>
                  </li>
                );
              })}
            </ul>
          </Panel>

          {/* Note Reader / Authorized Editor */}
          <div className="space-y-4 xl:col-span-7">
            {detailQuery.isPending ? (
              <LoadingState label="Loading memory note…" />
            ) : detailQuery.isError ? (
              <ErrorState
                title="Could not load memory note"
                error={detailQuery.error}
                onRetry={() => void detailQuery.refetch()}
              />
            ) : selectedDetail ? (
              <Panel
                title={selectedDetail.title}
                subtitle={
                  selectedDetail.filePath
                    ? `Vault note: ${selectedDetail.filePath}`
                    : `Operational H2 entry ${selectedDetail.id}`
                }
                action={
                  <div className="flex flex-wrap items-center gap-1.5">
                    <MemorySourceBadge source={selectedDetail.source} />
                    {!selectedDetail.writable && (
                      <Badge tone="neutral" mono>
                        <Lock aria-hidden="true" className="h-3 w-3" />
                        READ_ONLY
                      </Badge>
                    )}
                    {selectedDetail.writable && !editing && (
                      <Button
                        size="sm"
                        variant="secondary"
                        onClick={() => {
                          setDraftContent(selectedDetail.content);
                          setEditing(true);
                        }}
                      >
                        <Edit3 aria-hidden="true" className="h-3.5 w-3.5" />
                        Edit
                      </Button>
                    )}
                    {selectedDetail.deletable && (
                      <Button
                        size="sm"
                        variant="danger"
                        onClick={() => setDeleteTargetId(selectedDetail.id)}
                      >
                        <Trash2 aria-hidden="true" className="h-3.5 w-3.5" />
                        Delete
                      </Button>
                    )}
                  </div>
                }
              >
                <div className="mb-4 flex flex-wrap items-center gap-2 border-b border-[var(--dg-border-subtle)] pb-3 font-mono text-[11px] text-[var(--dg-text-muted)]">
                  <span>category: {selectedDetail.category}</span>
                  <span>·</span>
                  <span>scope: {selectedDetail.scope}</span>
                  {selectedDetail.projectId && selectedDetail.projectName && (
                    <>
                      <span>·</span>
                      <Link
                        to={`/projects/${selectedDetail.projectId}`}
                        className="text-[var(--dg-accent)] hover:underline"
                      >
                        project: {selectedDetail.projectName}
                      </Link>
                    </>
                  )}
                  <span>·</span>
                  <span>by: {selectedDetail.recordedBy}</span>
                </div>

                {updateMutation.isError && (
                  <div className="mb-3">
                    <ErrorState title="Could not save memory note" error={updateMutation.error} />
                  </div>
                )}

                {deleteMutation.isError && (
                  <div className="mb-3">
                    <ErrorState title="Could not delete memory entry" error={deleteMutation.error} />
                  </div>
                )}

                {editing ? (
                  <div className="space-y-3">
                    <label
                      htmlFor="memory-note-editor"
                      className="block text-[12px] font-medium text-[var(--dg-text-primary)]"
                    >
                      Markdown Content (authorized Backend edit)
                    </label>
                    <textarea
                      id="memory-note-editor"
                      rows={10}
                      value={draftContent}
                      onChange={(event) => setDraftContent(event.target.value)}
                      className="w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] p-3 font-mono text-[12px] text-[var(--dg-text-primary)]"
                    />
                    <div className="flex justify-end gap-2">
                      <Button
                        size="sm"
                        variant="secondary"
                        onClick={() => setEditing(false)}
                        disabled={updateMutation.isPending}
                      >
                        Cancel
                      </Button>
                      <Button
                        size="sm"
                        variant="primary"
                        onClick={() => void handleSaveEdit()}
                        disabled={updateMutation.isPending}
                      >
                        <Save aria-hidden="true" className="h-3.5 w-3.5" />
                        {updateMutation.isPending ? 'Saving…' : 'Save Changes'}
                      </Button>
                    </div>
                  </div>
                ) : (
                  <SafeMarkdown content={selectedDetail.content} />
                )}

                {selectedDetail.tags.length > 0 && (
                  <div className="mt-4 flex flex-wrap gap-1.5 border-t border-[var(--dg-border-subtle)] pt-3">
                    {selectedDetail.tags.map((tag) => (
                      <Badge key={tag} tone="neutral" mono>
                        #{tag}
                      </Badge>
                    ))}
                  </div>
                )}
              </Panel>
            ) : null}
          </div>
        </div>
      )}

      {/* Memory History */}
      <Panel
        title="Memory History"
        subtitle="Audit log of H2 operational entries and optional Obsidian vault events"
        action={<History aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
      >
        {overview.history.length === 0 ? (
          <EmptyState
            title="No memory history recorded"
            description="Recorded decisions, updates, and vault connection changes appear here."
          />
        ) : (
          <ul className="space-y-2.5">
            {overview.history.map((item) => (
              <li
                key={item.id}
                className="border-l-2 border-[var(--dg-border-default)] pl-3 text-[12px]"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <MemorySourceBadge source={item.source} />
                    <Badge tone="neutral" mono>
                      {item.action}
                    </Badge>
                    <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
                      {item.actor}
                    </span>
                  </div>
                  <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                    {formatShortTimestamp(item.timestamp)}
                  </span>
                </div>
                <p className="mt-1 text-[var(--dg-text-secondary)]">{item.summary}</p>
              </li>
            ))}
          </ul>
        )}
      </Panel>

      {/* Modals */}
      <ConnectVaultDialog open={connectOpen} onOpenChange={setConnectOpen} />

      <ConfirmDialog
        open={disconnectOpen}
        onOpenChange={setDisconnectOpen}
        title="Disconnect Obsidian vault?"
        description="DocGen will stop indexing notes from this Obsidian directory. Your Markdown files on disk are never modified or deleted, and H2 operational memory continues working normally."
        confirmLabel="Disconnect Vault"
        destructive
        pending={disconnectMutation.isPending}
        onConfirm={() => void handleConfirmDisconnect()}
      />

      <ConfirmDialog
        open={Boolean(deleteTargetId)}
        onOpenChange={(open) => {
          if (!open) setDeleteTargetId(null);
        }}
        title="Delete operational memory entry?"
        description="This permanently removes the selected memory record from DocGen's operational store via the Backend."
        confirmLabel="Delete Entry"
        destructive
        pending={deleteMutation.isPending}
        onConfirm={() => void handleConfirmDelete()}
      />
    </div>
  );
}
