import * as Dialog from '@radix-ui/react-dialog';
import { AlertCircle, Plus, X } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useCreateTask } from '@/hooks/useTasks';
import { isApiError } from '@/services/api/errors';
import { CreateTaskInputSchema, type ProjectSummary } from '@/types/domain';

export interface CreateTaskDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  projects: ProjectSummary[];
  defaultProjectId: string | null;
  onCreated?: (taskId: string) => void;
}

/**
 * Dialog for creating a new natural-language task (`POST /api/v1/tasks`, OpenAPI 0.5.0-draft B7.1).
 * The task starts in `CREATED` and Orchestrator + Planner run asynchronously in the background.
 * When Backend responds `409 MODEL_NOT_CHOSEN`, prompts the user to specify a local model name
 * and retry without losing their request text (docs/api/frontend-integration.md §4).
 */
export function CreateTaskDialog({
  open,
  onOpenChange,
  projects,
  defaultProjectId,
  onCreated,
}: CreateTaskDialogProps) {
  const createMutation = useCreateTask();
  const [projectId, setProjectId] = useState(defaultProjectId ?? projects[0]?.id ?? '');
  const [request, setRequest] = useState('');
  const [model, setModel] = useState('');
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const effectiveProjectId =
    projects.some((project) => project.id === projectId)
      ? projectId
      : (defaultProjectId ?? projects[0]?.id ?? '');

  const needsModelExplicitly =
    isApiError(createMutation.error) && createMutation.error.code === 'MODEL_NOT_CHOSEN';

  function reset() {
    setProjectId(defaultProjectId ?? projects[0]?.id ?? '');
    setRequest('');
    setModel('');
    setFieldErrors({});
    createMutation.reset();
  }

  function handleOpenChange(nextOpen: boolean) {
    if (!nextOpen) reset();
    onOpenChange(nextOpen);
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFieldErrors({});

    const parsed = CreateTaskInputSchema.safeParse({
      projectId: effectiveProjectId,
      request,
      ...(model.trim() ? { model: model.trim() } : {}),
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
      const taskId = envelope.data.id;
      reset();
      onOpenChange(false);
      onCreated?.(taskId);
    } catch {
      // Mutation error rendered inline below (including 409 MODEL_NOT_CHOSEN).
    }
  }

  return (
    <Dialog.Root open={open} onOpenChange={handleOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-black/65" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-50 max-h-[90vh] w-[calc(100vw-2rem)] max-w-xl -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] p-5 shadow-[var(--dg-shadow-overlay)]">
          <div className="flex items-start justify-between gap-3">
            <div className="flex items-start gap-2.5">
              <Plus aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-accent)]" />
              <div>
                <Dialog.Title className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                  Create Engineering Task
                </Dialog.Title>
                <Dialog.Description className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
                  Submits a natural-language request to the local Orchestrator and Planner. Agents
                  analyze the project in read-only mode and stop at{' '}
                  <code className="font-mono">WAITING_APPROVAL</code> for your review.
                </Dialog.Description>
              </div>
            </div>
            <Dialog.Close asChild>
              <button
                type="button"
                aria-label="Close create task dialog"
                className="rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]"
              >
                <X className="h-4 w-4" />
              </button>
            </Dialog.Close>
          </div>

          <form onSubmit={(event) => void handleSubmit(event)} noValidate className="mt-4 space-y-4">
            <div>
              <label
                htmlFor="create-task-project"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                Target Project
              </label>
              <select
                id="create-task-project"
                value={effectiveProjectId}
                onChange={(event) => setProjectId(event.target.value)}
                aria-invalid={Boolean(fieldErrors.projectId)}
                className="h-8 w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-2 text-[12px] text-[var(--dg-text-primary)]"
              >
                {projects.length === 0 ? (
                  <option value="">No registered projects</option>
                ) : (
                  projects.map((project) => (
                    <option key={project.id} value={project.id}>
                      {project.name}
                    </option>
                  ))
                )}
              </select>
              {fieldErrors.projectId && (
                <p role="alert" className="mt-1 text-[11px] text-[var(--dg-danger)]">
                  {fieldErrors.projectId}
                </p>
              )}
            </div>

            <div>
              <div className="mb-1 flex items-center justify-between gap-2">
                <label
                  htmlFor="create-task-request"
                  className="block text-[12px] font-medium text-[var(--dg-text-primary)]"
                >
                  Task Request
                </label>
                <span className="font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                  {request.length} chars
                </span>
              </div>

              <div className="mb-2 space-y-1">
                <p className="text-[11px] text-[var(--dg-text-muted)]">
                  Editable prompt suggestions (clicking fills the box for editing — never auto-submitted):
                </p>
                <div className="flex flex-wrap gap-1.5">
                  {[
                    {
                      label: 'Explain architecture',
                      prompt:
                        'Analyze the repository architecture, key modules, and entry points, and produce a concise technical summary with concrete file references.',
                    },
                    {
                      label: 'Add unit tests',
                      prompt:
                        'Identify untested edge cases in the core business logic and propose targeted unit tests without changing public APIs.',
                    },
                    {
                      label: 'Refactor module',
                      prompt:
                        'Propose a safe, incremental refactoring to improve readability and reduce coupling while preserving existing behavior and tests.',
                    },
                    {
                      label: 'Fix failing test / bug',
                      prompt:
                        'Investigate the root cause of the reported failure, propose a minimal fix with regression tests, and list verification commands.',
                    },
                    {
                      label: 'Review code & risks',
                      prompt:
                        'Review recent changes for correctness, security boundaries, error handling, and missing test coverage.',
                    },
                    {
                      label: 'Update documentation',
                      prompt:
                        'Inspect the current implementation and update technical documentation so setup instructions and API contracts stay accurate.',
                    },
                  ].map((template) => (
                    <button
                      key={template.label}
                      type="button"
                      onClick={() => setRequest(template.prompt)}
                      className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] px-2 py-0.5 text-[11px] text-[var(--dg-text-secondary)] hover:border-[var(--dg-accent)] hover:text-[var(--dg-text-primary)]"
                    >
                      {template.label}
                    </button>
                  ))}
                </div>
              </div>

              <textarea
                id="create-task-request"
                rows={5}
                value={request}
                onChange={(event) => setRequest(event.target.value)}
                placeholder="e.g., Design JWT session refresh flow with unit tests and OpenAPI documentation"
                aria-invalid={Boolean(fieldErrors.request)}
                className="w-full rounded-[var(--dg-radius-md)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] p-3 text-[12px] text-[var(--dg-text-primary)]"
              />
              {fieldErrors.request && (
                <p role="alert" className="mt-1 text-[11px] text-[var(--dg-danger)]">
                  {fieldErrors.request}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="create-task-model"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                Local Model {needsModelExplicitly ? '(required — no default configured)' : '(optional)'}
              </label>
              <Input
                id="create-task-model"
                value={model}
                onChange={(event) => setModel(event.target.value)}
                placeholder="e.g., qwen2.5-coder:7b (leave blank to use DocGen default)"
                className="font-mono text-[12px]"
                hasError={Boolean(fieldErrors.model || needsModelExplicitly)}
                aria-invalid={Boolean(fieldErrors.model || needsModelExplicitly)}
              />
              {fieldErrors.model ? (
                <p role="alert" className="mt-1 text-[11px] text-[var(--dg-danger)]">
                  {fieldErrors.model}
                </p>
              ) : (
                <p className="mt-1 text-[11px] text-[var(--dg-text-muted)]">
                  Uses the model configured in DocGen settings when omitted.
                </p>
              )}
            </div>

            {createMutation.isError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] p-3 text-[12px] text-[var(--dg-text-primary)]"
              >
                <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
                <div>
                  <p>
                    {createMutation.error instanceof Error
                      ? createMutation.error.message
                      : 'Unable to create task.'}
                  </p>
                  {needsModelExplicitly && (
                    <p className="mt-1 text-[11px] text-[var(--dg-text-secondary)]">
                      Enter an installed local model name above (for example{' '}
                      <code className="font-mono">qwen2.5-coder:7b</code>) and submit again.
                    </p>
                  )}
                </div>
              </div>
            )}

            <div className="flex justify-end gap-2 pt-2">
              <Dialog.Close asChild>
                <Button variant="secondary" disabled={createMutation.isPending}>
                  Cancel
                </Button>
              </Dialog.Close>
              <Button
                type="submit"
                variant="primary"
                disabled={createMutation.isPending || projects.length === 0}
              >
                {createMutation.isPending ? 'Creating…' : 'Create Task'}
              </Button>
            </div>
          </form>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
