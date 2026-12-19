import {
  Ban,
  Check,
  CheckCircle2,
  Circle,
  Clock,
  Eye,
  FileSearch,
  ListChecks,
  Play,
  ShieldCheck,
  XCircle,
  type LucideIcon,
} from 'lucide-react';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import type { TaskStatus } from '@/types/domain';

interface TaskStateMeta {
  tone: NonNullable<BadgeProps['tone']>;
  icon: LucideIcon;
}

const TASK_STATE_META: Record<TaskStatus, TaskStateMeta> = {
  CREATED: { tone: 'neutral', icon: Circle },
  ANALYZING: { tone: 'info', icon: FileSearch },
  PLANNING: { tone: 'info', icon: ListChecks },
  WAITING_APPROVAL: { tone: 'warning', icon: Clock },
  APPROVED: { tone: 'success', icon: Check },
  EXECUTING: { tone: 'info', icon: Play },
  VALIDATING: { tone: 'info', icon: ShieldCheck },
  REVIEWING: { tone: 'accent', icon: Eye },
  COMPLETED: { tone: 'success', icon: CheckCircle2 },
  FAILED: { tone: 'danger', icon: XCircle },
  CANCELLED: { tone: 'neutral', icon: Ban },
};

export interface TaskStateBadgeProps {
  status: TaskStatus;
  className?: string;
}

export function TaskStateBadge({ status, className }: TaskStateBadgeProps) {
  const { tone, icon: Icon } = TASK_STATE_META[status];
  return (
    <Badge tone={tone} mono className={className} data-task-status={status}>
      <Icon aria-hidden="true" className="h-3 w-3 shrink-0" />
      <span>{status}</span>
    </Badge>
  );
}
