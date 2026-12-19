import { cva, type VariantProps } from 'class-variance-authority';
import type { ButtonHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

const buttonVariants = cva(
  'inline-flex items-center justify-center gap-1.5 rounded-[var(--dg-radius-md)] font-medium transition-colors cursor-pointer disabled:pointer-events-none disabled:opacity-45 select-none',
  {
    variants: {
      variant: {
        primary:
          'bg-[var(--dg-accent)] text-white hover:bg-[var(--dg-accent-hover)] border border-transparent',
        secondary:
          'bg-[var(--dg-bg-elevated)] text-[var(--dg-text-primary)] border border-[var(--dg-border-default)] hover:border-[var(--dg-border-strong)] hover:bg-[var(--dg-bg-subtle)]',
        ghost:
          'bg-transparent text-[var(--dg-text-secondary)] border border-transparent hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]',
        danger:
          'bg-[var(--dg-danger-bg)] text-[var(--dg-danger)] border border-[var(--dg-danger-border)] hover:bg-[rgba(248,113,113,0.2)]',
      },
      size: {
        sm: 'h-7 px-2.5 text-[12px]',
        md: 'h-8 px-3 text-[13px]',
      },
    },
    defaultVariants: {
      variant: 'secondary',
      size: 'md',
    },
  },
);

export interface ButtonProps
  extends ButtonHTMLAttributes<HTMLButtonElement>,
    VariantProps<typeof buttonVariants> {}

export function Button({ className, variant, size, type = 'button', ...props }: ButtonProps) {
  return (
    <button
      type={type}
      className={cn(buttonVariants({ variant, size }), className)}
      {...props}
    />
  );
}
