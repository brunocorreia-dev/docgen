import { cva, type VariantProps } from 'class-variance-authority';
import type { HTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

const badgeVariants = cva(
  'inline-flex items-center gap-1.5 rounded-[var(--dg-radius-sm)] border px-1.5 py-0.5 text-[11px] font-medium leading-4 whitespace-nowrap',
  {
    variants: {
      tone: {
        neutral:
          'bg-[var(--dg-neutral-bg)] text-[var(--dg-neutral)] border-[var(--dg-neutral-border)]',
        accent:
          'bg-[var(--dg-accent-bg)] text-[var(--dg-accent)] border-[var(--dg-accent-border)]',
        info: 'bg-[var(--dg-info-bg)] text-[var(--dg-info)] border-[var(--dg-info-border)]',
        success:
          'bg-[var(--dg-success-bg)] text-[var(--dg-success)] border-[var(--dg-success-border)]',
        warning:
          'bg-[var(--dg-warning-bg)] text-[var(--dg-warning)] border-[var(--dg-warning-border)]',
        danger:
          'bg-[var(--dg-danger-bg)] text-[var(--dg-danger)] border-[var(--dg-danger-border)]',
      },
      mono: {
        true: 'font-mono tracking-tight',
        false: '',
      },
    },
    defaultVariants: {
      tone: 'neutral',
      mono: false,
    },
  },
);

export interface BadgeProps
  extends HTMLAttributes<HTMLSpanElement>,
    VariantProps<typeof badgeVariants> {}

export function Badge({ className, tone, mono, ...props }: BadgeProps) {
  return <span className={cn(badgeVariants({ tone, mono }), className)} {...props} />;
}
