import * as Dialog from '@radix-ui/react-dialog';
import { AlertCircle, FolderPlus, X } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useRegisterProject } from '@/hooks/useProjects';
import { RegisterProjectInputSchema, type ProjectDetail } from '@/types/domain';

export interface RegisterProjectDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  onRegistered?: (project: ProjectDetail) => void;
}

interface FieldErrors {
  name?: string;
  repositoryPath?: string;
}

/**
 * Modal form to register an existing local repository with the DocGen Backend.
 * Performs client-side schema pre-validation via Zod while leaving canonical path
 * resolution, symlink checks, and sensitivity rules strictly to the Backend.
 */
export function RegisterProjectDialog({
  open,
  onOpenChange,
  onRegistered,
}: RegisterProjectDialogProps) {
  const registerMutation = useRegisterProject();
  const [name, setName] = useState('');
  const [repositoryPath, setRepositoryPath] = useState('');
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});

  function resetForm() {
    setName('');
    setRepositoryPath('');
    setFieldErrors({});
    registerMutation.reset();
  }

  function handleOpenChange(nextOpen: boolean) {
    if (!nextOpen) {
      resetForm();
    }
    onOpenChange(nextOpen);
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFieldErrors({});

    const parsed = RegisterProjectInputSchema.safeParse({ name, repositoryPath });
    if (!parsed.success) {
      const nextErrors: FieldErrors = {};
      for (const issue of parsed.error.issues) {
        const key = issue.path[0];
        if (key === 'name' && !nextErrors.name) {
          nextErrors.name = issue.message;
        }
        if (key === 'repositoryPath' && !nextErrors.repositoryPath) {
          nextErrors.repositoryPath = issue.message;
        }
      }
      setFieldErrors(nextErrors);
      return;
    }

    try {
      const result = await registerMutation.mutateAsync(parsed.data);
      resetForm();
      onOpenChange(false);
      onRegistered?.(result.data);
    } catch {
      // Mutation error state is surfaced cleanly inline below.
    }
  }

  return (
    <Dialog.Root open={open} onOpenChange={handleOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-black/65" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-50 max-h-[90vh] w-[calc(100vw-2rem)] max-w-lg -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] p-5 shadow-[var(--dg-shadow-overlay)]">
          <div className="flex items-start justify-between gap-3">
            <div className="flex items-start gap-2.5">
              <FolderPlus
                aria-hidden="true"
                className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-accent)]"
              />
              <div>
                <Dialog.Title className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                  Register Local Project
                </Dialog.Title>
                <Dialog.Description className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
                  Link a local repository directory to DocGen. Files are read only when an analysis
                  or task requests context, and repository writes remain disabled by default.
                </Dialog.Description>
              </div>
            </div>
            <Dialog.Close asChild>
              <button
                type="button"
                aria-label="Close registration dialog"
                className="rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]"
              >
                <X className="h-4 w-4" />
              </button>
            </Dialog.Close>
          </div>

          <form onSubmit={(event) => void handleSubmit(event)} noValidate className="mt-4 space-y-4">
            <div>
              <label
                htmlFor="project-name-input"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                Project Name
              </label>
              <Input
                id="project-name-input"
                name="name"
                value={name}
                onChange={(event) => setName(event.target.value)}
                placeholder="e.g. docgen-core"
                hasError={Boolean(fieldErrors.name)}
                aria-invalid={Boolean(fieldErrors.name)}
                aria-describedby={fieldErrors.name ? 'project-name-error' : undefined}
              />
              {fieldErrors.name && (
                <p id="project-name-error" className="mt-1 text-[12px] text-[var(--dg-danger)]">
                  {fieldErrors.name}
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="project-path-input"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                Repository Path
              </label>
              <Input
                id="project-path-input"
                name="repositoryPath"
                value={repositoryPath}
                onChange={(event) => setRepositoryPath(event.target.value)}
                placeholder="/workspace/org/repository"
                className="font-mono text-[12px]"
                hasError={Boolean(fieldErrors.repositoryPath)}
                aria-invalid={Boolean(fieldErrors.repositoryPath)}
                aria-describedby={
                  fieldErrors.repositoryPath ? 'project-path-error' : 'project-path-hint'
                }
              />
              {fieldErrors.repositoryPath ? (
                <p id="project-path-error" className="mt-1 text-[12px] text-[var(--dg-danger)]">
                  {fieldErrors.repositoryPath}
                </p>
              ) : (
                <div id="project-path-hint" className="mt-1 space-y-1 text-[11px] text-[var(--dg-text-muted)]">
                  <p>
                    Provide the absolute local directory path. Browsers cannot browse arbitrary
                    host directories natively; canonical containment and sensitivity rules are
                    verified by the Backend.
                  </p>
                  <p className="font-mono">
                    Windows: C:\Users\name\projects\repo · Linux: /home/name/projects/repo · macOS:
                    /Users/name/projects/repo
                  </p>
                </div>
              )}
            </div>

            {registerMutation.isError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] p-3 text-[12px] text-[var(--dg-text-primary)]"
              >
                <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
                <span>
                  {registerMutation.error instanceof Error
                    ? registerMutation.error.message
                    : 'Unable to register project.'}
                </span>
              </div>
            )}

            <div className="flex justify-end gap-2 pt-2">
              <Dialog.Close asChild>
                <Button variant="secondary" disabled={registerMutation.isPending}>
                  Cancel
                </Button>
              </Dialog.Close>
              <Button type="submit" variant="primary" disabled={registerMutation.isPending}>
                {registerMutation.isPending ? 'Registering…' : 'Register Project'}
              </Button>
            </div>
          </form>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
