import { Ban, CheckCircle2, Clock, Play, XCircle, type LucideIcon } from 'lucide-react';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import type { ExecutionStatus } from '@/types/domain';

interface ExecutionStateMeta {
  tone: NonNullable<BadgeProps['tone']>;
  icon: LucideIcon;
}

const EXECUTION_STATE_META: Record<ExecutionStatus, ExecutionStateMeta> = {
  PENDING: { tone: 'neutral', icon: Clock },
  RUNNING: { tone: 'info', icon: Play },
  COMPLETED: { tone: 'success', icon: CheckCircle2 },
  FAILED: { tone: 'danger', icon: XCircle },
  CANCELLED: { tone: 'neutral', icon: Ban },
};

export interface ExecutionStatusBadgeProps {
  status: ExecutionStatus;
  className?: string;
}

export function ExecutionStatusBadge({ status, className }: ExecutionStatusBadgeProps) {
  const { tone, icon: Icon } = EXECUTION_STATE_META[status];
  return (
    <Badge tone={tone} mono className={className} data-execution-status={status}>
      <Icon aria-hidden="true" className="h-3 w-3 shrink-0" />
      <span>{status}</span>
    </Badge>
  );
}
