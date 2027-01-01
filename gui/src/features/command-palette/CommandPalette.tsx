import * as Dialog from '@radix-ui/react-dialog';
import {
  BookOpen,
  CheckSquare,
  FolderKanban,
  Globe,
  Palette,
  Search,
  Sparkles,
  Stethoscope,
  type LucideIcon,
} from 'lucide-react';
import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { useNavigate } from 'react-router-dom';
import { useWorkspace } from '@/app/providers/AppProviders';
import { ALL_NAV_ITEMS } from '@/app/router/navigation';
import { useOverview } from '@/hooks/useOverview';
import { useUiPreferences } from '@/preferences/useUiPreferences';

interface PaletteItem {
  id: string;
  group: 'navigation' | 'projects' | 'tasks' | 'actions';
  label: string;
  subtitle?: string;
  keywords: string;
  icon: LucideIcon;
  onSelect: () => void;
}

export interface CommandPaletteProps {
  open: boolean;
  onOpenChange: (open: boolean) => void;
}

/**
 * Keyboard-first Command Palette (Ctrl+K / Cmd+K).
 * Security guarantee (AC12-43 / AC12-44): strictly limited to navigation and safe UI actions.
 * Never triggers shell execution, approvals, deletions, or irreversible mutations.
 */
export function CommandPalette({ open, onOpenChange }: CommandPaletteProps) {
  const navigate = useNavigate();
  const { setActiveProjectId } = useWorkspace();
  const {
    cycleTheme,
    recordRecentProject,
    setOnboardingOpen,
    t,
    toggleLocale,
  } = useUiPreferences();
  const overviewQuery = useOverview();

  const [query, setQuery] = useState('');
  const [activeIndex, setActiveIndex] = useState(0);
  const inputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    if (open) {
      setQuery('');
      setActiveIndex(0);
    }
  }, [open]);

  const items = useMemo<PaletteItem[]>(() => {
    const result: PaletteItem[] = [];

    // 1. Navigation items
    for (const nav of ALL_NAV_ITEMS) {
      const label = t(nav.labelKey);
      result.push({
        id: `nav:${nav.path}`,
        group: 'navigation',
        label,
        subtitle: nav.path,
        keywords: `${label} ${nav.label} ${nav.path} ${nav.group}`.toLowerCase(),
        icon: nav.icon,
        onSelect: () => {
          onOpenChange(false);
          navigate(nav.path);
        },
      });
    }

    // 2. Loaded projects
    const projects = overviewQuery.data?.data.projects ?? [];
    for (const project of projects) {
      result.push({
        id: `project:${project.id}`,
        group: 'projects',
        label: project.name,
        subtitle: project.detectedStack.slice(0, 3).join(' · ') || project.repositoryStatus,
        keywords: `${project.name} ${project.id} ${project.detectedStack.join(' ')}`.toLowerCase(),
        icon: FolderKanban,
        onSelect: () => {
          setActiveProjectId(project.id);
          recordRecentProject(project.id);
          onOpenChange(false);
          navigate(`/projects/${project.id}`);
        },
      });
    }

    // 3. Loaded tasks
    const tasks = overviewQuery.data?.data.recentTasks ?? [];
    for (const task of tasks) {
      result.push({
        id: `task:${task.id}`,
        group: 'tasks',
        label: task.title,
        subtitle: `${task.status} · ${task.projectName}`,
        keywords: `${task.title} ${task.status} ${task.projectName} ${task.id}`.toLowerCase(),
        icon: CheckSquare,
        onSelect: () => {
          onOpenChange(false);
          navigate(`/tasks/${task.id}`);
        },
      });
    }

    // 4. Safe workspace actions (zero destructive mutations or approvals)
    result.push(
      {
        id: 'action:toggle-theme',
        group: 'actions',
        label: t('palette.action.toggleTheme'),
        keywords: 'theme dark light system tema escuro claro sistema',
        icon: Palette,
        onSelect: () => {
          cycleTheme();
          onOpenChange(false);
        },
      },
      {
        id: 'action:toggle-locale',
        group: 'actions',
        label: t('palette.action.toggleLocale'),
        keywords: 'language locale portuguese english idioma portugues ingles pt en',
        icon: Globe,
        onSelect: () => {
          toggleLocale();
          onOpenChange(false);
        },
      },
      {
        id: 'action:open-onboarding',
        group: 'actions',
        label: t('palette.action.openOnboarding'),
        keywords: 'onboarding wizard first run guide guia inicial configuracao',
        icon: Sparkles,
        onSelect: () => {
          onOpenChange(false);
          setOnboardingOpen(true);
        },
      },
      {
        id: 'action:open-diagnostics',
        group: 'actions',
        label: t('palette.action.openDiagnostics'),
        keywords: 'diagnostics health status doctor diagnostico ambiente',
        icon: Stethoscope,
        onSelect: () => {
          onOpenChange(false);
          navigate('/diagnostics');
        },
      },
      {
        id: 'action:open-help',
        group: 'actions',
        label: t('palette.action.openHelp'),
        keywords: 'help documentation guides ajuda documentacao guias',
        icon: BookOpen,
        onSelect: () => {
          onOpenChange(false);
          navigate('/documentation');
        },
      },
    );

    return result;
  }, [
    cycleTheme,
    navigate,
    onOpenChange,
    overviewQuery.data,
    recordRecentProject,
    setActiveProjectId,
    setOnboardingOpen,
    t,
    toggleLocale,
  ]);

  const filtered = useMemo(() => {
    const normalized = query.trim().toLowerCase();
    if (!normalized) return items.slice(0, 20);
    return items.filter(
      (item) =>
        item.label.toLowerCase().includes(normalized) || item.keywords.includes(normalized),
    );
  }, [items, query]);

  const safeActiveIndex = filtered.length > 0 ? Math.min(activeIndex, filtered.length - 1) : 0;

  function handleKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === 'ArrowDown') {
      event.preventDefault();
      setActiveIndex((idx) => (filtered.length > 0 ? (idx + 1) % filtered.length : 0));
    } else if (event.key === 'ArrowUp') {
      event.preventDefault();
      setActiveIndex((idx) =>
        filtered.length > 0 ? (idx - 1 + filtered.length) % filtered.length : 0,
      );
    } else if (event.key === 'Enter') {
      event.preventDefault();
      filtered[safeActiveIndex]?.onSelect();
    }
  }

  return (
    <Dialog.Root open={open} onOpenChange={onOpenChange}>
      <Dialog.Portal>
        <Dialog.Overlay className="fixed inset-0 z-50 bg-[var(--dg-backdrop)]" />
        <Dialog.Content
          aria-label={t('palette.ariaLabel')}
          onOpenAutoFocus={(event) => {
            event.preventDefault();
            inputRef.current?.focus();
          }}
          className="fixed left-1/2 top-[15vh] z-50 flex max-h-[70vh] w-[calc(100vw-2rem)] max-w-xl -translate-x-1/2 flex-col overflow-hidden rounded-[var(--dg-radius-lg)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-elevated)] shadow-[var(--dg-shadow-overlay)]"
        >
          <Dialog.Title className="sr-only">{t('palette.ariaLabel')}</Dialog.Title>
          <Dialog.Description className="sr-only">{t('palette.footerHint')}</Dialog.Description>

          <div className="flex items-center gap-2 border-b border-[var(--dg-border-subtle)] px-3.5 py-2.5">
            <Search aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-text-muted)]" />
            <input
              ref={inputRef}
              type="text"
              role="combobox"
              aria-expanded="true"
              aria-controls="command-palette-listbox"
              aria-activedescendant={
                filtered[safeActiveIndex] ? `palette-item-${filtered[safeActiveIndex].id}` : undefined
              }
              value={query}
              onChange={(event) => {
                setQuery(event.target.value);
                setActiveIndex(0);
              }}
              onKeyDown={handleKeyDown}
              placeholder={t('palette.placeholder')}
              className="w-full bg-transparent text-[13px] text-[var(--dg-text-primary)] placeholder:text-[var(--dg-text-muted)] focus:outline-none"
            />
            <kbd className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] px-1.5 py-0.5 font-mono text-[10px] text-[var(--dg-text-muted)]">
              ESC
            </kbd>
          </div>

          <div
            id="command-palette-listbox"
            role="listbox"
            aria-label={t('palette.ariaLabel')}
            className="flex-1 overflow-y-auto p-2"
          >
            {filtered.length === 0 ? (
              <p className="py-8 text-center text-[12px] text-[var(--dg-text-muted)]">
                {t('palette.empty')}
              </p>
            ) : (
              <ul className="space-y-0.5">
                {filtered.map((item, index) => {
                  const Icon = item.icon;
                  const active = index === safeActiveIndex;
                  return (
                    <li
                      key={item.id}
                      id={`palette-item-${item.id}`}
                      role="option"
                      aria-selected={active}
                    >
                      <button
                        type="button"
                        onMouseEnter={() => setActiveIndex(index)}
                        onClick={item.onSelect}
                        className={`flex w-full items-center justify-between gap-3 rounded-[var(--dg-radius-md)] px-2.5 py-2 text-left text-[12px] transition-colors ${
                          active
                            ? 'bg-[var(--dg-accent-muted)] text-[var(--dg-text-primary)]'
                            : 'text-[var(--dg-text-secondary)] hover:bg-[var(--dg-bg-subtle)]'
                        }`}
                      >
                        <span className="flex min-w-0 items-center gap-2.5">
                          <Icon
                            aria-hidden="true"
                            className="h-4 w-4 shrink-0 text-[var(--dg-accent)]"
                          />
                          <span className="truncate font-medium text-[var(--dg-text-primary)]">
                            {item.label}
                          </span>
                        </span>
                        <span className="shrink-0 font-mono text-[10px] text-[var(--dg-text-muted)]">
                          {item.subtitle ?? t(`palette.group.${item.group}`)}
                        </span>
                      </button>
                    </li>
                  );
                })}
              </ul>
            )}
          </div>

          <div className="border-t border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-3.5 py-2 text-[10px] text-[var(--dg-text-muted)]">
            {t('palette.footerHint')}
          </div>
        </Dialog.Content>
      </Dialog.Portal>
    </Dialog.Root>
  );
}
