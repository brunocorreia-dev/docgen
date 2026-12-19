import type { InputHTMLAttributes } from 'react';
import { cn } from '@/lib/cn';

export interface InputProps extends InputHTMLAttributes<HTMLInputElement> {
  hasError?: boolean;
}

export function Input({ className, hasError = false, ...props }: InputProps) {
  return (
    <input
      className={cn(
        'h-8 w-full rounded-[var(--dg-radius-md)] border bg-[var(--dg-bg-canvas)] px-2.5 text-[13px] text-[var(--dg-text-primary)] placeholder:text-[var(--dg-text-muted)] transition-colors disabled:cursor-not-allowed disabled:opacity-50',
        hasError
          ? 'border-[var(--dg-danger)]'
          : 'border-[var(--dg-border-default)] hover:border-[var(--dg-border-strong)]',
        className,
      )}
      {...props}
    />
  );
}
