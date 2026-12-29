import { AlertCircle, AlertTriangle, CheckCircle2, Info } from 'lucide-react';
import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';

export type AlertTone = 'info' | 'success' | 'warning' | 'danger';

export interface AlertProps {
  tone?: AlertTone;
  title?: string;
  children: ReactNode;
  action?: ReactNode;
  className?: string;
  role?: 'alert' | 'status';
}

const TONE_STYLES: Record<AlertTone, { box: string; icon: string; Icon: typeof Info }> = {
  info: {
    box: 'border-[var(--dg-info-border)] bg-[var(--dg-info-bg)]',
    icon: 'text-[var(--dg-info)]',
    Icon: Info,
  },
  success: {
    box: 'border-[var(--dg-success-border)] bg-[var(--dg-success-bg)]',
    icon: 'text-[var(--dg-success)]',
    Icon: CheckCircle2,
  },
  warning: {
    box: 'border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)]',
    icon: 'text-[var(--dg-warning)]',
    Icon: AlertTriangle,
  },
  danger: {
    box: 'border-[var(--dg-danger-border)] bg-[var(--dg-danger-bg)]',
    icon: 'text-[var(--dg-danger)]',
    Icon: AlertCircle,
  },
};

export function Alert({
  tone = 'info',
  title,
  children,
  action,
  className,
  role,
}: AlertProps) {
  const style = TONE_STYLES[tone];
  const Icon = style.Icon;
  const resolvedRole = role ?? (tone === 'danger' || tone === 'warning' ? 'alert' : 'status');

  return (
    <div
      role={resolvedRole}
      className={cn(
        'flex flex-wrap items-start justify-between gap-3 rounded-[var(--dg-radius-lg)] border p-3.5 text-[12px]',
        style.box,
        className,
      )}
    >
      <div className="flex min-w-0 flex-1 items-start gap-2.5">
        <Icon aria-hidden="true" className={cn('mt-0.5 h-4 w-4 shrink-0', style.icon)} />
        <div className="min-w-0 flex-1 space-y-1">
          {title && <p className="font-semibold text-[var(--dg-text-primary)]">{title}</p>}
          <div className="text-[var(--dg-text-secondary)]">{children}</div>
        </div>
      </div>
      {action && <div className="flex shrink-0 items-center gap-2">{action}</div>}
    </div>
  );
}
