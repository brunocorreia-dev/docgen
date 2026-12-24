import {
  Activity,
  ArrowLeft,
  Boxes,
  Check,
  CheckSquare,
  FileCode,
  FileSearch,
  Folder,
  Lock,
  Pencil,
  ShieldAlert,
  Trash2,
} from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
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
import { ConfirmDialog } from '@/components/ui/ConfirmDialog';
import { Input } from '@/components/ui/Input';
import { Panel } from '@/components/ui/Panel';
import {
  useProjectDetail,
  useRemoveProject,
  useUpdateProject,
} from '@/hooks/useProjects';
import { formatBytes, formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import { UpdateProjectInputSchema } from '@/types/domain';
import { ProjectCommandsSection } from './ProjectCommandsSection';

/**
 * Dedicated context page for a single registered repository.
 * Presents factual metadata, File Guardian inspection counts, detected stack, directory structure,
 * architectural components, and B4 CRUD controls (rename, write policy toggle, remove registration).
 */
export function ProjectDetailPage() {
  const { projectId } = useParams<{ projectId: string }>();
  const navigate = useNavigate();
  const { activeProjectId, setActiveProjectId, baseUrl } = useWorkspace();
  const projectQuery = useProjectDetail(projectId);
  const updateMutation = useUpdateProject(projectId ?? '');
  const removeMutation = useRemoveProject();

  const [renaming, setRenaming] = useState(false);
  const [draftName, setDraftName] = useState('');
  const [renameError, setRenameError] = useState<string | null>(null);
  const [confirmWriteToggleOpen, setConfirmWriteToggleOpen] = useState(false);
  const [confirmRemoveOpen, setConfirmRemoveOpen] = useState(false);

  if (projectQuery.isPending) {
    return (
      <div>
        <PageHeader title="Project Context" description="Loading repository context…" />
        <LoadingState label="Loading project details…" />
      </div>
    );
  }

  if (projectQuery.isError) {
    return (
      <div className="space-y-4">
        <Link
          to="/projects"
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Projects
        </Link>
        {isApiError(projectQuery.error) &&
        projectQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={projectQuery.error.message}
            onRetry={() => void projectQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load project context"
            error={projectQuery.error}
            onRetry={() => void projectQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const project = projectQuery.data.data;
  const isActive = activeProjectId === project.id;

  async function handleRenameSubmit(event: FormEvent) {
    event.preventDefault();
    const parsed = UpdateProjectInputSchema.safeParse({ name: draftName });
    if (!parsed.success) {
      setRenameError(parsed.error.issues[0]?.message ?? 'Invalid project name.');
      return;
    }
    setRenameError(null);
    try {
      await updateMutation.mutateAsync({ name: parsed.data.name });
      setRenaming(false);
    } catch {
      // Mutation error rendered in inline alert.
    }
  }

  async function handleConfirmWriteToggle() {
    try {
      await updateMutation.mutateAsync({
        repositoryWriteAllowed: !project.repositoryWriteAllowed,
      });
      setConfirmWriteToggleOpen(false);
    } catch {
      setConfirmWriteToggleOpen(false);
    }
  }

  async function handleConfirmRemove() {
    try {
      await removeMutation.mutateAsync(project.id);
      setConfirmRemoveOpen(false);
      navigate('/projects');
    } catch {
      setConfirmRemoveOpen(false);
    }
  }

  const mutationError = updateMutation.error ?? removeMutation.error;

  return (
    <div className="space-y-5">
      <div>
        <Link
          to="/projects"
          className="inline-flex items-center gap-1.5 text-[12px] text-[var(--dg-text-secondary)] hover:text-[var(--dg-text-primary)]"
        >
          <ArrowLeft aria-hidden="true" className="h-3.5 w-3.5" />
          Back to Projects
        </Link>
      </div>

      <PageHeader
        title={project.name}
        description={project.description ?? project.repositoryPath}
        actions={
          <>
            <Button
              size="sm"
              variant={isActive ? 'secondary' : 'primary'}
              onClick={() => setActiveProjectId(isActive ? null : project.id)}
            >
              {isActive && <Check aria-hidden="true" className="h-3.5 w-3.5" />}
              {isActive ? 'Active Workspace Project' : 'Set as Active Project'}
            </Button>
            <Button
              size="sm"
              variant="secondary"
              onClick={() => {
                updateMutation.reset();
                removeMutation.reset();
                setRenameError(null);
                setDraftName(project.name);
                setRenaming((open) => !open);
              }}
            >
              <Pencil aria-hidden="true" className="h-3.5 w-3.5" />
              Rename
            </Button>
            <Link
              to={`/tasks?projectId=${encodeURIComponent(project.id)}`}
              className="inline-flex h-7 items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] px-2.5 text-[12px] font-medium text-[var(--dg-text-primary)] hover:border-[var(--dg-border-strong)] hover:bg-[var(--dg-bg-subtle)]"
            >
              <CheckSquare aria-hidden="true" className="h-3.5 w-3.5" />
              Project Tasks ({project.taskCount})
            </Link>
            <Button
              size="sm"
              variant="danger"
              onClick={() => {
                updateMutation.reset();
                removeMutation.reset();
                setConfirmRemoveOpen(true);
              }}
            >
              <Trash2 aria-hidden="true" className="h-3.5 w-3.5" />
              Remove
            </Button>
          </>
        }
      />

      {mutationError && (
        <ErrorState title="Project operation rejected by Backend" error={mutationError} />
      )}

      {renaming && (
        <Panel title="Rename Project" subtitle="Updates display name in DocGen without touching repository files">
          <form onSubmit={(event) => void handleRenameSubmit(event)} className="flex flex-wrap items-end gap-3">
            <div className="min-w-[240px] flex-1">
              <label
                htmlFor="rename-project-input"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                New Project Name
              </label>
              <Input
                id="rename-project-input"
                value={draftName}
                onChange={(event) => {
                  setDraftName(event.target.value);
                  if (renameError) setRenameError(null);
                }}
                aria-invalid={Boolean(renameError)}
              />
              {renameError && (
                <p role="alert" className="mt-1 text-[11px] text-[var(--dg-danger)]">
                  {renameError}
                </p>
              )}
            </div>
            <div className="flex items-center gap-2">
              <Button
                type="button"
                size="sm"
                variant="secondary"
                onClick={() => setRenaming(false)}
                disabled={updateMutation.isPending}
              >
                Cancel
              </Button>
              <Button type="submit" size="sm" variant="primary" disabled={updateMutation.isPending}>
                Save Name
              </Button>
            </div>
          </form>
        </Panel>
      )}

      {/* Repository policy, analysis state, and stack */}
      <div className="grid grid-cols-1 gap-4 lg:grid-cols-3">
        <Panel title="Repository Metadata" subtitle="Authoritative state from Backend">
          <dl className="space-y-2.5 text-[12px]">
            <div>
              <dt className="text-[var(--dg-text-muted)]">Path</dt>
              <dd className="mt-0.5 break-all font-mono text-[var(--dg-text-primary)]">
                {project.repositoryPath}
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Repository status</dt>
              <dd>
                <Badge
                  tone={project.repositoryStatus === 'AVAILABLE' ? 'success' : 'danger'}
                  mono
                >
                  {project.repositoryStatus}
                </Badge>
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Write policy</dt>
              <dd className="flex items-center gap-2">
                <Badge tone={project.repositoryWriteAllowed ? 'warning' : 'neutral'} mono>
                  {project.repositoryWriteAllowed ? (
                    <ShieldAlert aria-hidden="true" className="h-3 w-3" />
                  ) : (
                    <Lock aria-hidden="true" className="h-3 w-3" />
                  )}
                  {project.repositoryWriteAllowed ? 'WRITE_ALLOWED' : 'READ_ONLY'}
                </Badge>
                <Button
                  size="sm"
                  variant="ghost"
                  onClick={() => {
                    updateMutation.reset();
                    removeMutation.reset();
                    setConfirmWriteToggleOpen(true);
                  }}
                >
                  {project.repositoryWriteAllowed ? 'Lock' : 'Allow Writes'}
                </Button>
              </dd>
            </div>
            <div className="flex items-center justify-between gap-2">
              <dt className="text-[var(--dg-text-muted)]">Updated</dt>
              <dd className="font-mono tabular-nums text-[var(--dg-text-secondary)]">
                {formatShortTimestamp(project.updatedAt)}
              </dd>
            </div>
          </dl>
        </Panel>

        <Panel title="Analysis State" subtitle="Codebase understanding status">
          <div className="space-y-3 text-[12px]">
            <div className="flex items-center justify-between gap-2">
              <span className="text-[var(--dg-text-muted)]">Current status</span>
              <Badge
                tone={
                  project.analysisStatus === 'ANALYZED'
                    ? 'success'
                    : project.analysisStatus === 'ANALYZING'
                      ? 'info'
                      : project.analysisStatus === 'FAILED'
                        ? 'danger'
                        : 'neutral'
                }
                mono
              >
                {project.analysisStatus}
              </Badge>
            </div>
            <div className="flex items-center justify-between gap-2">
              <span className="text-[var(--dg-text-muted)]">Registered tasks</span>
              <span className="font-mono tabular-nums text-[var(--dg-text-primary)]">
                {project.taskCount} total · {project.activeTaskCount} active
              </span>
            </div>
            <p className="text-[11px] text-[var(--dg-text-muted)]">
              {project.analysisStatus === 'ANALYZED'
                ? 'Repository metrics and structure below reflect the latest Backend inspection.'
                : 'Run a codebase analysis via the CLI or Tasks workflow to populate detected stack and architectural components.'}
            </p>
          </div>
        </Panel>

        <Panel title="Detected Stack" subtitle="Technologies identified in repository">
          {project.detectedStack.length === 0 ? (
            <EmptyState
              title="No stack detected yet"
              description="Stack detection runs during project analysis."
            />
          ) : (
            <div className="flex flex-wrap gap-1.5">
              {project.detectedStack.map((tech) => (
                <Badge key={tech} tone="info">
                  {tech}
                </Badge>
              ))}
            </div>
          )}
        </Panel>
      </div>

      {/* File Guardian Inspection Summary (OpenAPI 0.2.0-draft GET /projects/{id}/inspection) */}
      {project.inspection && (
        <Panel
          title="File Guardian Inspection"
          subtitle={`Inspected at ${formatShortTimestamp(project.inspection.inspectedAt)} · read-only repository walk`}
          action={<FileSearch aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          <div className="grid grid-cols-1 gap-4 md:grid-cols-3">
            <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
              <div className="text-[11px] uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                Included Files
              </div>
              <div className="mt-1 font-mono text-[16px] font-semibold tabular-nums text-[var(--dg-text-primary)]">
                {project.inspection.includedFiles}
              </div>
              <div className="mt-0.5 font-mono text-[11px] text-[var(--dg-text-muted)]">
                {formatBytes(project.inspection.includedBytes)} readable
              </div>
            </div>

            <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
              <div className="text-[11px] uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                Excluded Paths
              </div>
              <div className="mt-1 font-mono text-[16px] font-semibold tabular-nums text-[var(--dg-text-primary)]">
                {project.inspection.excludedPathsTotal}
              </div>
              <div className="mt-0.5 text-[11px] text-[var(--dg-text-muted)]">
                Excluded directories count once per path
              </div>
            </div>

            <div className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3">
              <div className="text-[11px] uppercase tracking-[0.06em] text-[var(--dg-text-muted)]">
                Walk Status
              </div>
              <div className="mt-1">
                <Badge tone={project.inspection.truncated ? 'warning' : 'success'} mono>
                  {project.inspection.truncated ? 'TRUNCATED_AT_LIMIT' : 'COMPLETE'}
                </Badge>
              </div>
              <div className="mt-1 flex flex-wrap gap-1">
                {Object.entries(project.inspection.excludedByReason).map(([reason, count]) => (
                  <Badge key={reason} tone="neutral" mono>
                    {reason}: {count}
                  </Badge>
                ))}
              </div>
            </div>
          </div>
        </Panel>
      )}

      {/* Read-only Declared Commands (OpenAPI 0.6.0/0.7.0-draft GET /projects/{id}/commands) */}
      <ProjectCommandsSection projectId={project.id} />

      <ConfirmDialog
        open={confirmWriteToggleOpen}
        onOpenChange={setConfirmWriteToggleOpen}
        title={
          project.repositoryWriteAllowed
            ? 'Set project back to READ_ONLY?'
            : 'Allow approved writes to this repository?'
        }
        description={
          project.repositoryWriteAllowed
            ? 'DocGen will block any future file modifications in this repository until writes are explicitly re-enabled.'
            : 'Enabling repositoryWriteAllowed authorizes DocGen to write human-approved changes inside this repository root.'
        }
        confirmLabel={project.repositoryWriteAllowed ? 'Lock to Read-Only' : 'Enable Writes'}
        destructive={!project.repositoryWriteAllowed}
        pending={updateMutation.isPending}
        onConfirm={() => void handleConfirmWriteToggle()}
      />

      <ConfirmDialog
        open={confirmRemoveOpen}
        onOpenChange={setConfirmRemoveOpen}
        title={`Remove project "${project.name}"?`}
        description="Removes this project registration and its DocGen metadata from the local H2 database. No files inside the repository on disk are ever deleted."
        confirmLabel="Remove Project"
        destructive
        pending={removeMutation.isPending}
        onConfirm={() => void handleConfirmRemove()}
      />

      {/* Structure and Architectural Context */}
      <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
        <Panel title="Project Structure" subtitle="Top-level modules and files indexed by Backend">
          {project.structure.length === 0 ? (
            <EmptyState
              title="No structure indexed"
              description="Repository inventory will appear once the Backend scans this directory."
            />
          ) : (
            <ul className="divide-y divide-[var(--dg-border-subtle)] text-[12px]">
              {project.structure.map((node) => (
                <li key={node.path} className="flex items-start gap-2.5 py-2 first:pt-0 last:pb-0">
                  {node.kind === 'DIRECTORY' ? (
                    <Folder aria-hidden="true" className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--dg-accent)]" />
                  ) : (
                    <FileCode aria-hidden="true" className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--dg-text-muted)]" />
                  )}
                  <div className="min-w-0 flex-1">
                    <div className="font-mono text-[var(--dg-text-primary)]">{node.path}</div>
                    {node.summary && (
                      <p className="mt-0.5 text-[11px] text-[var(--dg-text-muted)]">
                        {node.summary}
                      </p>
                    )}
                  </div>
                </li>
              ))}
            </ul>
          )}
        </Panel>

        <Panel
          title="Architectural Context"
          subtitle="Real components identified during project analysis"
          action={<Boxes aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
        >
          {!project.architecture ? (
            <EmptyState
              title="Architecture not analyzed yet"
              description="DocGen never fabricates components or dependencies. Run project analysis to populate architectural context."
            />
          ) : (
            <div className="space-y-3">
              <p className="text-[12px] text-[var(--dg-text-secondary)]">
                {project.architecture.summary}
              </p>
              <ul className="space-y-2">
                {project.architecture.components.map((component) => (
                  <li
                    key={component.name}
                    className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <span className="font-medium text-[var(--dg-text-primary)]">
                        {component.name}
                      </span>
                      <div className="flex items-center gap-1.5">
                        <Badge tone="neutral" mono>
                          {component.kind}
                        </Badge>
                        {component.modulePath && (
                          <Badge tone="accent" mono>
                            {component.modulePath}
                          </Badge>
                        )}
                      </div>
                    </div>
                    <p className="mt-1 text-[11px] text-[var(--dg-text-secondary)]">
                      {component.responsibility}
                    </p>
                  </li>
                ))}
              </ul>
            </div>
          )}
        </Panel>
      </div>

      {/* Project Activity History */}
      <Panel
        title="Activity History"
        subtitle="Chronological operational events scoped to this project"
        action={<Activity aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
      >
        {project.recentActivity.length === 0 ? (
          <EmptyState
            title="No project activity recorded"
            description="Task transitions, executions, reviews, and memory updates for this repository will be logged here."
          />
        ) : (
          <ul className="space-y-2.5">
            {project.recentActivity.map((item) => (
              <li
                key={item.id}
                className="border-l-2 border-[var(--dg-border-default)] pl-3 text-[12px]"
              >
                <div className="flex items-center justify-between gap-2 font-mono text-[11px] text-[var(--dg-text-muted)]">
                  <span>
                    {item.category} · {item.actor}
                  </span>
                  <span className="tabular-nums">{formatShortTimestamp(item.timestamp)}</span>
                </div>
                <p className="mt-0.5 text-[var(--dg-text-secondary)]">{item.message}</p>
              </li>
            ))}
          </ul>
        )}
      </Panel>
    </div>
  );
}
