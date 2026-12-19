import { FileCode2, Layers } from 'lucide-react';
import { PageHeader } from '@/components/shared/PageHeader';
import { Badge } from '@/components/ui/Badge';
import { Panel } from '@/components/ui/Panel';
import type { NavItemConfig } from '@/app/router/navigation';

export function PlannedSectionPage({ section }: { section: NavItemConfig }) {
  return (
    <div className="space-y-4">
      <PageHeader
        title={section.label}
        description={section.summary}
        actions={
          <Badge tone="neutral" mono>
            Roadmap Stage {section.implementedInStage}
          </Badge>
        }
      />

      <Panel
        title="Incremental Delivery Status"
        subtitle="Waiting for scheduled implementation stage and official OpenAPI contract"
        action={<Layers aria-hidden="true" className="h-4 w-4 text-[var(--dg-text-muted)]" />}
      >
        <div className="space-y-3 text-[13px] text-[var(--dg-text-secondary)]">
          <p>
            This area is scheduled for <strong className="text-[var(--dg-text-primary)]">Stage {section.implementedInStage}</strong>{' '}
            of <code className="font-mono text-[var(--dg-text-primary)]">docs/frontend/implementation-roadmap.md</code>.
            Placeholder widgets or fabricated metrics are intentionally omitted.
          </p>
          <div>
            <p className="mb-2 flex items-center gap-1.5 text-[12px] font-medium text-[var(--dg-text-primary)]">
              <FileCode2 aria-hidden="true" className="h-3.5 w-3.5 text-[var(--dg-text-muted)]" />
              Proposed Backend endpoints pending definition in{' '}
              <code className="font-mono">docs/api/openapi.yaml</code>:
            </p>
            <ul className="space-y-1">
              {section.proposedEndpoints.map((endpoint) => (
                <li
                  key={endpoint}
                  className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-2.5 py-1.5 font-mono text-[12px] text-[var(--dg-text-primary)]"
                >
                  {endpoint}
                </li>
              ))}
            </ul>
          </div>
        </div>
      </Panel>
    </div>
  );
}
