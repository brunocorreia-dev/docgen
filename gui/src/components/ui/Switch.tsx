import { cn } from '@/lib/cn';

export interface SwitchProps {
  id?: string;
  checked: boolean;
  onChange: (checked: boolean) => void;
  disabled?: boolean;
  ariaLabel?: string;
  label?: string;
}

export function Switch({ id, checked, onChange, disabled = false, ariaLabel, label }: SwitchProps) {
  return (
    <button
      id={id}
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label={ariaLabel ?? label}
      disabled={disabled}
      onClick={() => onChange(!checked)}
      className={cn(
        'inline-flex items-center gap-2 rounded-full transition-colors cursor-pointer disabled:cursor-not-allowed disabled:opacity-50',
      )}
    >
      <span
        className={cn(
          'relative inline-flex h-5 w-9 shrink-0 items-center rounded-full border transition-colors',
          checked
            ? 'border-[var(--dg-accent)] bg-[var(--dg-accent)]'
            : 'border-[var(--dg-border-strong)] bg-[var(--dg-bg-subtle)]',
        )}
      >
        <span
          className={cn(
            'inline-block h-3.5 w-3.5 rounded-full bg-white transition-transform',
            checked ? 'translate-x-4' : 'translate-x-0.5',
          )}
        />
      </span>
      {label && <span className="text-[12px] text-[var(--dg-text-primary)]">{label}</span>}
    </button>
  );
}
