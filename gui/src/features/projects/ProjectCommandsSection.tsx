import { Shield, Terminal } from 'lucide-react';
import { EmptyState, ErrorState, LoadingState } from '@/components/feedback/StateViews';
import { Badge } from '@/components/ui/Badge';
import { Panel } from '@/components/ui/Panel';
import { useProjectCommands } from '@/hooks/useProjects';
import { formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';

/**
 * Read-only viewer for `GET /api/v1/projects/{projectId}/commands` (OpenAPI 0.6.0/0.7.0-draft,
 * docs/api/frontend-integration.md §11).
 *
 * SECURITY INVARIANT:
 * Declaring, enabling, disabling, or removing project commands is strictly CLI-only
 * (`403 TOKEN_REQUIRED` for any browser request). This component intentionally provides
 * zero write controls.
 */
export function ProjectCommandsSection({ projectId }: { projectId: string }) {
  const commandsQuery = useProjectCommands(projectId);
  const isUnsupportedEndpoint =
    commandsQuery.isError &&
    isApiError(commandsQuery.error) &&
    (commandsQuery.error.kind === 'NOT_FOUND' || commandsQuery.error.status === 405);

  const policy = commandsQuery.data?.data ?? null;

  return (
    <Panel
      title="Declared Commands (Read-Only)"
      subtitle="Commands an agent may request to run for this project (configured via CLI only)"
      action={
        policy ? (
          <Badge tone={policy.enabled ? 'success' : 'neutral'} mono>
            {policy.enabled ? 'COMMANDS ENABLED' : 'COMMANDS DISABLED'}
          </Badge>
        ) : (
          <Terminal aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />
        )
      }
    >
      <div className="space-y-3">
        <div className="flex items-start gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-3 py-2 text-[11px] text-[var(--dg-text-secondary)]">
          <Shield aria-hidden="true" className="mt-0.5 h-3.5 w-3.5 shrink-0 text-[var(--dg-text-muted)]" />
          <span>
            Commands are managed exclusively from the local CLI (browser write requests always
            return <code className="font-mono">403 TOKEN_REQUIRED</code>). Each run asks for
            individual approval unless marked <code className="font-mono">preapproved</code> in the
            project policy.
          </span>
        </div>

        {commandsQuery.isPending ? (
          <LoadingState label="Loading project command policy…" />
        ) : isUnsupportedEndpoint ? (
          <EmptyState
            title="Project commands endpoint unavailable on this Backend version"
            description="Inspecting declared commands (GET /api/v1/projects/{projectId}/commands) requires DocGen API 0.6.0-draft or newer."
          />
        ) : commandsQuery.isError ? (
          <ErrorState
            title="Could not load project commands"
            error={commandsQuery.error}
            onRetry={() => void commandsQuery.refetch()}
          />
        ) : !policy || policy.commands.length === 0 ? (
          <EmptyState
            title="No commands declared for this project"
            description="Agents cannot run commands until you declare and enable them via the DocGen CLI."
          />
        ) : (
          <ul className="space-y-2.5" aria-label="Declared project commands">
            {policy.commands.map((cmd) => (
              <li
                key={cmd.name}
                className="rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] p-3 text-[12px]"
              >
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div className="flex flex-wrap items-center gap-1.5">
                    <span className="font-mono font-semibold text-[var(--dg-text-primary)]">
                      {cmd.name}
                    </span>
                    {cmd.verification && (
                      <Badge tone="info" mono>
                        VERIFICATION
                      </Badge>
                    )}
                    <Badge tone={cmd.preapproved ? 'warning' : 'neutral'} mono>
                      {cmd.preapproved ? 'PRE-APPROVED' : 'REQUIRES APPROVAL'}
                    </Badge>
                  </div>
                  <div className="flex items-center gap-2 font-mono text-[11px] tabular-nums text-[var(--dg-text-muted)]">
                    <span>timeout: {cmd.timeoutSeconds}s</span>
                    <span>·</span>
                    <span>updated {formatShortTimestamp(cmd.updatedAt)}</span>
                  </div>
                </div>
                <pre className="mt-2 overflow-x-auto rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-2.5 py-1.5 font-mono text-[11px] text-[var(--dg-text-primary)]">
                  {cmd.line.join(' ')}
                </pre>
              </li>
            ))}
          </ul>
        )}
      </div>
    </Panel>
  );
}
