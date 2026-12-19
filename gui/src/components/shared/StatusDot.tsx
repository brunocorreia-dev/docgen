import { cn } from '@/lib/cn';

export type StatusDotTone = 'neutral' | 'info' | 'success' | 'warning' | 'danger' | 'accent';

const TONE_CLASS: Record<StatusDotTone, string> = {
  neutral: 'bg-[var(--dg-neutral)]',
  info: 'bg-[var(--dg-info)]',
  success: 'bg-[var(--dg-success)]',
  warning: 'bg-[var(--dg-warning)]',
  danger: 'bg-[var(--dg-danger)]',
  accent: 'bg-[var(--dg-accent)]',
};

export interface StatusDotProps {
  tone: StatusDotTone;
  active?: boolean;
  className?: string;
}

export function StatusDot({ tone, active = false, className }: StatusDotProps) {
  return (
    <span
      aria-hidden="true"
      className={cn(
        'inline-block h-2 w-2 shrink-0 rounded-full',
        TONE_CLASS[tone],
        active && 'animate-pulse',
        className,
      )}
    />
  );
}
