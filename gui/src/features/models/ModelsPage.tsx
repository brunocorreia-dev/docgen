import {
  AlertTriangle,
  Check,
  Cpu,
  HardDrive,
  RefreshCw,
  Server,
  ShieldCheck,
} from 'lucide-react';
import { useWorkspace } from '@/app/providers/AppProviders';
import {
  BackendUnavailableState,
  EmptyState,
  ErrorState,
  LoadingState,
} from '@/components/feedback/StateViews';
import { PageHeader } from '@/components/shared/PageHeader';
import { StatusDot, type StatusDotTone } from '@/components/shared/StatusDot';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Panel } from '@/components/ui/Panel';
import { useModelProviders, useSelectModel } from '@/hooks/useModels';
import { formatBytes, formatShortTimestamp } from '@/lib/format';
import { isApiError } from '@/services/api/errors';
import type { ModelProviderDetail } from '@/types/domain';

function providerTone(status: ModelProviderDetail['status']): NonNullable<BadgeProps['tone']> {
  switch (status) {
    case 'AVAILABLE':
      return 'success';
    case 'DEGRADED':
      return 'warning';
    case 'UNAVAILABLE':
      return 'danger';
  }
}

function connectionDotTone(state: ModelProviderDetail['connectionState']): StatusDotTone {
  switch (state) {
    case 'CONNECTED':
      return 'success';
    case 'DISCONNECTED':
      return 'warning';
    case 'ERROR':
      return 'danger';
  }
}

/**
 * Local AI Models and Providers workspace (/models).
 * All provider discovery, health checks, and model selection are mediated exclusively
 * through the local DocGen Backend — the browser NEVER calls Ollama directly.
 */
export function ModelsPage() {
  const { baseUrl } = useWorkspace();
  const providersQuery = useModelProviders();
  const selectModelMutation = useSelectModel();

  if (providersQuery.isPending) {
    return (
      <div>
        <PageHeader
          title="Models"
          description="Local AI runtime providers and installed models managed through DocGen Backend."
        />
        <LoadingState label="Loading AI providers and installed models…" />
      </div>
    );
  }

  if (providersQuery.isError) {
    return (
      <div>
        <PageHeader
          title="Models"
          description="Local AI runtime providers and installed models managed through DocGen Backend."
        />
        {isApiError(providersQuery.error) &&
        providersQuery.error.kind === 'BACKEND_UNAVAILABLE' ? (
          <BackendUnavailableState
            baseUrl={baseUrl}
            message={providersQuery.error.message}
            onRetry={() => void providersQuery.refetch()}
          />
        ) : (
          <ErrorState
            title="Could not load AI providers"
            error={providersQuery.error}
            onRetry={() => void providersQuery.refetch()}
          />
        )}
      </div>
    );
  }

  const providers = providersQuery.data.data;

  return (
    <div className="space-y-5">
      <PageHeader
        title="Models"
        description="Local AI runtime providers and installed models managed exclusively through DocGen Backend."
        actions={
          <Button
            size="sm"
            variant="secondary"
            onClick={() => void providersQuery.refetch()}
            disabled={providersQuery.isFetching}
          >
            <RefreshCw
              aria-hidden="true"
              className={`h-3.5 w-3.5 ${providersQuery.isFetching ? 'animate-spin' : ''}`}
            />
            Refresh
          </Button>
        }
      />

      {/* Explicit architecture boundary notice */}
      <div className="flex items-center gap-2 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-4 py-2.5 text-[12px] text-[var(--dg-text-secondary)]">
        <ShieldCheck aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-accent)]" />
        <span>
          Local-first mediation: the Web GUI never connects directly to Ollama. Every model query
          and inference request flows through the local DocGen Backend and Python Engine.
        </span>
      </div>

      {selectModelMutation.isError && (
        <ErrorState title="Could not switch active model" error={selectModelMutation.error} />
      )}

      {providers.length === 0 ? (
        <EmptyState
          title="No AI providers configured"
          description="The Backend reported no local AI providers."
        />
      ) : (
        <div className="space-y-5">
          {providers.map((provider) => {
            const unavailable = provider.status === 'UNAVAILABLE';
            return (
              <div key={provider.id} className="space-y-4">
                <div className="grid grid-cols-1 gap-4 xl:grid-cols-3">
                  {/* Provider Availability & Connection State */}
                  <Panel
                    title={provider.provider}
                    subtitle={`Checked ${formatShortTimestamp(provider.checkedAt)}`}
                    action={<Cpu aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
                  >
                    <dl className="space-y-2.5 text-[12px]">
                      <div className="flex items-center justify-between gap-2">
                        <dt className="text-[var(--dg-text-muted)]">Availability</dt>
                        <dd>
                          <Badge tone={providerTone(provider.status)} mono>
                            {provider.status}
                          </Badge>
                        </dd>
                      </div>
                      <div className="flex items-center justify-between gap-2">
                        <dt className="text-[var(--dg-text-muted)]">Connection state</dt>
                        <dd className="inline-flex items-center gap-1.5 font-mono text-[var(--dg-text-primary)]">
                          <StatusDot tone={connectionDotTone(provider.connectionState)} />
                          {provider.connectionState}
                        </dd>
                      </div>
                      <div className="flex items-center justify-between gap-2">
                        <dt className="text-[var(--dg-text-muted)]">Selected model</dt>
                        <dd className="truncate font-mono text-[var(--dg-text-primary)]">
                          {provider.selectedModel ?? 'None selected'}
                        </dd>
                      </div>
                      {provider.message && (
                        <p className="border-t border-[var(--dg-border-subtle)] pt-2 text-[11px] text-[var(--dg-text-secondary)]">
                          {provider.message}
                        </p>
                      )}
                    </dl>
                  </Panel>

                  {/* Runtime Configuration */}
                  <Panel
                    className="xl:col-span-2"
                    title="Provider Configuration"
                    subtitle="Runtime policy enforced by Backend and Python Engine"
                    action={<Server aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
                  >
                    <dl className="grid grid-cols-1 gap-3 text-[12px] sm:grid-cols-2">
                      <div>
                        <dt className="text-[var(--dg-text-muted)]">Communication path</dt>
                        <dd className="mt-0.5 font-mono text-[var(--dg-text-primary)]">
                          {provider.configuration.runtimeEndpointDisplay}
                        </dd>
                      </div>
                      <div>
                        <dt className="text-[var(--dg-text-muted)]">Active context window</dt>
                        <dd className="mt-0.5 font-mono tabular-nums text-[var(--dg-text-primary)]">
                          {provider.configuration.contextWindow.toLocaleString('en-US')} tokens
                        </dd>
                      </div>
                      <div>
                        <dt className="text-[var(--dg-text-muted)]">Concurrency limit</dt>
                        <dd className="mt-0.5 font-mono tabular-nums text-[var(--dg-text-primary)]">
                          {provider.configuration.maxConcurrentInferences} inference(s) at a time
                        </dd>
                      </div>
                      <div>
                        <dt className="text-[var(--dg-text-muted)]">Inactivity timeout</dt>
                        <dd className="mt-0.5 font-mono tabular-nums text-[var(--dg-text-primary)]">
                          {provider.configuration.requestTimeoutSeconds}s
                        </dd>
                      </div>
                    </dl>
                  </Panel>
                </div>

                {/* Unavailable notice without breaking the rest of the workspace */}
                {unavailable && (
                  <div
                    role="alert"
                    className="flex items-start gap-2.5 rounded-[var(--dg-radius-lg)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] p-4 text-[12px]"
                  >
                    <AlertTriangle
                      aria-hidden="true"
                      className="mt-0.5 h-4 w-4 shrink-0 text-[var(--dg-warning)]"
                    />
                    <div>
                      <p className="font-semibold text-[var(--dg-text-primary)]">
                        {provider.provider} is currently unavailable
                      </p>
                      <p className="mt-1 text-[var(--dg-text-secondary)]">
                        Start Ollama locally so the Backend engine can reach it. Non-AI DocGen
                        features (Projects, Tasks history, Documentation, and H2 Memory) continue
                        operating normally.
                      </p>
                    </div>
                  </div>
                )}

                {/* Installed Models Table */}
                <Panel
                  title="Available Models"
                  subtitle={`${provider.availableModels.length} local model(s) reported by Backend`}
                  action={<HardDrive aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
                >
                  {provider.availableModels.length === 0 ? (
                    <EmptyState
                      title="No models installed"
                      description="No installed local models were reported by the Backend for this provider."
                    />
                  ) : (
                    <div className="overflow-x-auto">
                      <table className="w-full border-collapse text-left text-[12px]">
                        <thead>
                          <tr className="border-b border-[var(--dg-border-subtle)] text-[11px] uppercase tracking-wider text-[var(--dg-text-muted)]">
                            <th className="py-2 pr-3 font-medium">Model</th>
                            <th className="py-2 pr-3 font-medium">Family</th>
                            <th className="py-2 pr-3 font-medium">Parameters</th>
                            <th className="py-2 pr-3 font-medium">Quantization</th>
                            <th className="py-2 pr-3 font-medium">Size</th>
                            <th className="py-2 pr-3 font-medium">Context</th>
                            <th className="py-2 text-right font-medium">Selection</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                          {provider.availableModels.map((model) => {
                            const isSelected = provider.selectedModel === model.name;
                            return (
                              <tr key={model.name} className="hover:bg-[var(--dg-bg-subtle)]/50">
                                <td className="py-2.5 pr-3 font-mono font-medium text-[var(--dg-text-primary)]">
                                  {model.name}
                                </td>
                                <td className="py-2.5 pr-3 font-mono text-[var(--dg-text-secondary)]">
                                  {model.family ?? '—'}
                                </td>
                                <td className="py-2.5 pr-3 font-mono tabular-nums text-[var(--dg-text-secondary)]">
                                  {model.parameterSize ?? '—'}
                                </td>
                                <td className="py-2.5 pr-3 font-mono text-[var(--dg-text-secondary)]">
                                  {model.quantization ?? '—'}
                                </td>
                                <td className="py-2.5 pr-3 font-mono tabular-nums text-[var(--dg-text-secondary)]">
                                  {formatBytes(model.sizeBytes)}
                                </td>
                                <td className="py-2.5 pr-3 font-mono tabular-nums text-[var(--dg-text-secondary)]">
                                  {model.contextWindow
                                    ? model.contextWindow.toLocaleString('en-US')
                                    : '—'}
                                </td>
                                <td className="py-2.5 text-right">
                                  {isSelected ? (
                                    <Badge tone="success" mono>
                                      <Check aria-hidden="true" className="h-3 w-3" />
                                      SELECTED
                                    </Badge>
                                  ) : (
                                    <Button
                                      size="sm"
                                      variant="secondary"
                                      disabled={unavailable || selectModelMutation.isPending}
                                      onClick={() =>
                                        selectModelMutation.mutate({
                                          providerId: provider.id,
                                          modelName: model.name,
                                        })
                                      }
                                    >
                                      Select
                                    </Button>
                                  )}
                                </td>
                              </tr>
                            );
                          })}
                        </tbody>
                      </table>
                    </div>
                  )}
                </Panel>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}
