import * as Dialog from '@radix-ui/react-dialog';
import { AlertCircle, FolderSync, X } from 'lucide-react';
import { useState, type FormEvent } from 'react';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { useConnectObsidianVault } from '@/hooks/useMemory';
import { ConnectObsidianVaultInputSchema } from '@/types/domain';

export interface ConnectVaultDialogProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

/**
 * Dialog to connect an optional local Obsidian Markdown vault via the Backend.
 * Performs Zod pre-validation on the path while delegating canonical directory
 * verification, symlink checks, and indexing strictly to the Backend.
 */
export function ConnectVaultDialog({ open, onOpenChange }: ConnectVaultDialogProps) {
  const connectMutation = useConnectObsidianVault();
  const [vaultPath, setVaultPath] = useState('');
  const [includedFoldersRaw, setIncludedFoldersRaw] = useState('');
  const [exportInternalNotes, setExportInternalNotes] = useState(false);
  const [fieldError, setFieldError] = useState<string | null>(null);

  function reset() {
    setVaultPath('');
    setIncludedFoldersRaw('');
    setExportInternalNotes(false);
    setFieldError(null);
    connectMutation.reset();
  }

  function handleOpenChange(nextOpen: boolean) {
    if (!nextOpen) reset();
    onOpenChange(nextOpen);
  }

  async function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setFieldError(null);

    const includedFolders = includedFoldersRaw
      .split(/[\n,]/)
      .map((item) => item.trim())
      .filter(Boolean);

    const parsed = ConnectObsidianVaultInputSchema.safeParse({
      vaultPath,
      ...(includedFolders.length > 0 ? { includedFolders } : {}),
      ...(exportInternalNotes ? { exportInternalNotes: true } : {}),
    });
    if (!parsed.success) {
      setFieldError(parsed.error.issues[0]?.message ?? 'Invalid vault path.');
      return;
    }

    try {
      await connectMutation.mutateAsync(parsed.data);
      reset();
      onOpenChange(false);
    } catch {
      // Mutation error is surfaced inline below.
    }
  }

  return (
    <Dialog.Root open={open} onOpenChange={handleOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-40 bg-black/65" />
        <Dialog.Content className="fixed left-1/2 top-1/2 z-50 max-h-[90vh] w-[calc(100vw-2rem)] max-w-lg -translate-x-1/2 -translate-y-1/2 overflow-y-auto rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] p-5 shadow-[var(--dg-shadow-overlay)]">
          <div className="flex items-start justify-between gap-3">
            <div className="flex items-start gap-2.5">
              <FolderSync
                aria-hidden="true"
                className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-accent)]"
              />
              <div>
                <Dialog.Title className="text-[14px] font-semibold text-[var(--dg-text-primary)]">
                  Connect Optional Obsidian Vault
                </Dialog.Title>
                <Dialog.Description className="mt-1 text-[12px] text-[var(--dg-text-secondary)]">
                  Obsidian is strictly optional — DocGen always maintains operational memory in its
                  local H2 database. DocGen writes only inside <code className="font-mono">DocGen/</code>{' '}
                  and treats additional included folders as read-only.
                </Dialog.Description>
              </div>
            </div>
            <Dialog.Close asChild>
              <button
                type="button"
                aria-label="Close vault dialog"
                className="rounded-[var(--dg-radius-sm)] p-1 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]"
              >
                <X className="h-4 w-4" />
              </button>
            </Dialog.Close>
          </div>

          <form onSubmit={(event) => void handleSubmit(event)} noValidate className="mt-4 space-y-4">
            <div>
              <label
                htmlFor="obsidian-vault-path"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                Vault Directory Path
              </label>
              <Input
                id="obsidian-vault-path"
                value={vaultPath}
                onChange={(event) => setVaultPath(event.target.value)}
                placeholder="/home/user/Documents/ObsidianVault"
                className="font-mono text-[12px]"
                hasError={Boolean(fieldError)}
                aria-invalid={Boolean(fieldError)}
                aria-describedby={fieldError ? 'vault-path-error' : 'vault-path-hint'}
              />
              {fieldError ? (
                <p id="vault-path-error" className="mt-1 text-[12px] text-[var(--dg-danger)]">
                  {fieldError}
                </p>
              ) : (
                <p id="vault-path-hint" className="mt-1 text-[11px] text-[var(--dg-text-muted)]">
                  Absolute local path. The Frontend never reads the filesystem directly; the Backend
                  validates and indexes the vault.
                </p>
              )}
            </div>

            <div>
              <label
                htmlFor="obsidian-included-folders"
                className="mb-1 block text-[12px] font-medium text-[var(--dg-text-primary)]"
              >
                Additional Read-Only Folders (optional)
              </label>
              <Input
                id="obsidian-included-folders"
                value={includedFoldersRaw}
                onChange={(event) => setIncludedFoldersRaw(event.target.value)}
                placeholder="Journal, Work/Notes"
                className="font-mono text-[12px]"
              />
              <p className="mt-1 text-[11px] text-[var(--dg-text-muted)]">
                Comma-separated relative folders outside <code className="font-mono">DocGen/</code>.
                DocGen reads them for context and never modifies them.
              </p>
            </div>

            <label className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px] text-[var(--dg-text-secondary)]">
              <input
                type="checkbox"
                checked={exportInternalNotes}
                onChange={(event) => setExportInternalNotes(event.target.checked)}
                className="mt-0.5 accent-[var(--dg-accent)]"
              />
              <span>
                <strong className="font-medium text-[var(--dg-text-primary)]">
                  Export existing H2 notes to the vault
                </strong>
                <span className="mt-0.5 block text-[11px] text-[var(--dg-text-muted)]">
                  Moves notes currently in DocGen&apos;s encrypted H2 database into{' '}
                  <code className="font-mono">DocGen/</code> as plain Markdown files outside H2
                  encryption. Leave unchecked to keep existing notes encrypted in H2.
                </span>
              </span>
            </label>

            {connectMutation.isError && (
              <div
                role="alert"
                className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)] p-3 text-[12px] text-[var(--dg-text-primary)]"
              >
                <AlertCircle aria-hidden="true" className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-danger)]" />
                <span>
                  {connectMutation.error instanceof Error
                    ? connectMutation.error.message
                    : 'Unable to connect Obsidian vault.'}
                </span>
              </div>
            )}

            <div className="flex justify-end gap-2 pt-2">
              <Dialog.Close asChild>
                <Button variant="secondary" disabled={connectMutation.isPending}>
                  Cancel
                </Button>
              </Dialog.Close>
              <Button type="submit" variant="primary" disabled={connectMutation.isPending}>
                {connectMutation.isPending ? 'Connecting…' : 'Connect Vault'}
              </Button>
            </div>
          </form>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
