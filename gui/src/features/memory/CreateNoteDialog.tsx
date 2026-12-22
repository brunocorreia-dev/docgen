import * as Dialog from '@radix-ui/react-dialog';
import { AlertCircle, FilePlus2, X } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useCreateMemoryNote } from '@/hooks/useMemory';
import {
  CreateMemoryNoteInputSchema,
  GLOBAL_ONLY_MEMORY_CATEGORIES,
  MEMORY_CATEGORIES,
  PROJECT_REQUIRED_MEMORY_CATEGORIES,
  type MemoryCategory,
  type ProjectSummary,
} from '@/types/domain';

export interface CreateNoteDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  projects: ProjectSummary[];
  defaultProjectId: string | null;
  onCreated?: (noteId: string) => void;
}

/**
 * Dialog to create a user-authored persistent memory note (`POST /api/v1/memory/notes`, B5).
 * Enforces OpenAPI 0.3.0-draft category/project scope rules before submission:
 * - Global-only: PREFERENCE, PRINCIPLE, CONVENTION, AGENT (`projectId: null`).
 * - Project-required: OBJECTIVE, STACK, ARCHITECTURE, CONTEXT, DECISION.
 * - Operational (project optional): PROGRESS, PROBLEM, SESSION.
 */
export function CreateNoteDialog({
  open,
  onOpenChange,
  projects,
  defaultProjectId,
  onCreated,
}: CreateNoteDialogProps) {
  const createMutation = useCreateMemoryNote();
  const [category, setCategory] = useState<MemoryCategory>('CONVENTION');
  const [projectId, setProjectId] = useState<string>(defaultProjectId ?? '');
  const [title, setTitle] = useState('');
  const [body, setBody] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const isGlobalOnly = GLOBAL_ONLY_MEMORY_CATEGORIES.has(category);
  const isProjectRequired = PROJECT_REQUIRED_MEMORY_CATEGORIES.has(category);

  function reset() {
    setCategory('CONVENTION');
    setProjectId(defaultProjectId ?? '');
    setTitle('');
    setBody('');
    setFieldErrors({});
    createMutation.reset();
  }

  function handleOpenChange(nextOpen: boolean) {
    if (!nextOpen) reset();
    onOpenChange(nextOpen);
  }

  function handleCategoryChange(nextCategory: MemoryCategory) {
    setCategory(nextCategory);
    if (GLOBAL_ONLY_MEMORY_CATEGORIES.has(nextCategory)) {
      setProjectId('');
    } else if (PROJECT_REQUIRED_MEMORY_CATEGORIES.has(nextCategory) && !projectId) {
      setProjectId(defaultProjectId ?? projects[0]?.id ?? '');
    }
    setFieldErrors((prev) => {
      const next = { ...prev };
      delete next.projectId;
      return next;
    });
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFieldErrors({});

    const parsed = CreateMemoryNoteInputSchema.safeParse({
      category,
      projectId: isGlobalOnly ? null : projectId.trim() ? projectId.trim() : null,
      title,
      body,
    });

    if (!parsed.success) {
      const nextErrors: Record<string, string> = {};
      for (const issue of parsed.error.issues) {
        const key = String(issue.path[0] ?? 'form');
        if (!nextErrors[key]) {
          nextErrors[key] = issue.message;
        }
      }
      setFieldErrors(nextErrors);
      return;
    }

    try {
      const envelope = await createMutation.mutateAsync(parsed.data);
      const createdId = envelope.data.id;
      reset();
      onOpenChange(false);
      onCreated?.(createdId);
    } catch {
      // Mutation error rendered inline below.
    }
  }

  return (
    <Dialog.Root open={open} onOpenChange={handleOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-black/65" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-50 max-h-[90vh] w-[calc(100vw-2rem)] max-w-xl -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] p-5 shadow-[var(--dg-shadow-overlay)]">
          <div className="flex items-start justify-between gap-3">
            <div className="flex items-start gap-2.5">
              <FilePlus2
                aria-hidden="true"
                className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-accent)]"
              />
              <div>
                <Dialog.Title className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                  New Memory Note
                </Dialog.Title>
                <Dialog.Description className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
                  Creates an active user note immediately. Stored in your connected Obsidian vault
                  under <code className="font-mono">DocGen/</code>, or in DocGen&apos;s encrypted H2
                  database when no vault is connected.
                </Dialog.Description>
              </div>
            </div>
            <Dialog.Close asChild>
              <button
                type="button"
                aria-label="Close new note dialog"
                className="rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]"
              >
                <X className="h-4 w-4" />
              </button>
            </Dialog.Close>
          </div>

          <form onSubmit={(event) => void handleSubmit(event)} noValidate className="mt-4 space-y-4">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div>
                <label
                  htmlFor="create-note-category"
                  className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
                >
                  Category
                </label>
                <select
                  id="create-note-category"
                  value={category}
                  onChange={(event) => handleCategoryChange(event.target.value as MemoryCategory)}
                  className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 font-mono text-[12px] text-[var(--dg-text-primary)]"
                >
                  {MEMORY_CATEGORIES.map((cat) => (
                    <option key={cat} value={cat}>
                      {cat}
                    </option>
                  ))}
                </select>
                <p className="mt-1 text-[11px] text-[var(--dg-text-muted)]">
                  {isGlobalOnly
                    ? 'Global category (applies to all projects).'
                    : isProjectRequired
                      ? 'Project category (requires selecting a project).'
                      : 'Operational category (project optional).'}
                </p>
              </div>

              <div>
                <label
                  htmlFor="create-note-project"
                  className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
                >
                  Project {isProjectRequired ? '(required)' : isGlobalOnly ? '(global only)' : '(optional)'}
                </label>
                <select
                  id="create-note-project"
                  value={isGlobalOnly ? '' : projectId}
                  onChange={(event) => setProjectId(event.target.value)}
                  disabled={isGlobalOnly}
                  aria-invalid={Boolean(fieldErrors.projectId)}
                  className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 text-[12px] text-[var(--dg-text-primary)] disabled:opacity-50"
                >
                  <option value="">
                    {isGlobalOnly ? 'None (global note)' : 'No project (global operational)'}
                  </option>
                  {projects.map((project) => (
                    <option key={project.id} value={project.id}>
                      {project.name}
                    </option>
                  ))}
                </select>
                {fieldErrors.projectId && (
                  <p role="alert" className="mt-1 text-[11px] text-[var(--dg-danger)]">
                    {fieldErrors.projectId}
                  </p>
                )}
              </div>
            </div>

            <div>
              <label
                htmlFor="create-note-title"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                Title
              </label>
              <Input
                id="create-note-title"
                value={title}
                onChange={(event) => setTitle(event.target.value)}
                placeholder="e.g., Conventional Commits in English"
                hasError={Boolean(fieldErrors.title)}
                aria-invalid={Boolean(fieldErrors.title)}
              />
              {fieldErrors.title && (
                <p role="alert" className="mt-1 text-[11px] text-[var(--dg-danger)]">
                  {fieldErrors.title}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="create-note-body"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                Markdown Body
              </label>
              <textarea
                id="create-note-body"
                rows={7}
                value={body}
                onChange={(event) => setBody(event.target.value)}
                placeholder="Write factual decisions, conventions, or operational notes in Markdown…"
                aria-invalid={Boolean(fieldErrors.body)}
                className="w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] p-3 font-mono text-[12px] text-[var(--dg-text-primary)]"
              />
              {fieldErrors.body && (
                <p role="alert" className="mt-1 text-[11px] text-[var(--dg-danger)]">
                  {fieldErrors.body}
                </p>
              )}
            </div>

            {createMutation.isError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] p-3 text-[12px] text-[var(--dg-text-primary)]"
              >
                <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
                <span>
                  {createMutation.error instanceof Error
                    ? createMutation.error.message
                    : 'Unable to create memory note.'}
                </span>
              </div>
            )}

            <div className="flex justify-end gap-2 pt-2">
              <Dialog.Close asChild>
                <Button variant="secondary" disabled={createMutation.isPending}>
                  Cancel
                </Button>
              </Dialog.Close>
              <Button type="submit" variant="primary" disabled={createMutation.isPending}>
                {createMutation.isPending ? 'Creating…' : 'Create Note'}
              </Button>
            </div>
          </form>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
