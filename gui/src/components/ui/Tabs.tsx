import type { ReactNode } from 'react';
import { cn } from '@/lib/cn';

export interface TabOption<T extends string = string> {
  id: T;
  label: string;
  badge?: ReactNode;
  icon?: ReactNode;
}

export interface TabsProps<T extends string = string> {
  tabs: ReadonlyArray<TabOption<T>>;
  activeTab: T;
  onChange: (id: T) => void;
  ariaLabel: string;
  className?: string;
}

export function Tabs<T extends string = string>({
  tabs,
  activeTab,
  onChange,
  ariaLabel,
  className,
}: TabsProps<T>) {
  return (
    <div
      role="tablist"
      aria-label={ariaLabel}
      className={cn(
        'inline-flex max-w-full flex-wrap items-center gap-1 rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] p-1',
        className,
      )}
    >
      {tabs.map((tab) => {
        const selected = tab.id === activeTab;
        return (
          <button
            key={tab.id}
            type="button"
            role="tab"
            aria-selected={selected}
            onClick={() => onChange(tab.id)}
            className={cn(
              'inline-flex items-center gap-1.5 rounded-[var(--dg-radius-md)] px-3 py-1.5 text-[12px] font-medium transition-colors cursor-pointer',
              selected
                ? 'border border-[var(--dg-accent-border)] bg-[var(--dg-accent-bg)] text-[var(--dg-text-primary)]'
                : 'border border-transparent text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]',
            )}
          >
            {tab.icon}
            <span>{tab.label}</span>
            {tab.badge}
          </button>
        );
      })}
    </div>
  );
}
