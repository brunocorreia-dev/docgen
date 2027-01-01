import {
  AlertTriangle,
  ChevronDown,
  ChevronRight,
  Columns2,
  Rows3,
} from 'lucide-react';
import { useMemo, useState } from 'react';
import { Badge, type BadgeProps } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { useUiPreferences } from '@/preferences/useUiPreferences';
import type { FileDiff, OperationFile } from '@/types/domain';
import { buildSideBySideRows, parseUnifiedDiff, type DiffLineKind } from './diffParser';

export interface DiffViewerProps {
  diffs: FileDiff[];
  files?: OperationFile[];
  truncated?: boolean;
  defaultMode?: 'unified' | 'side-by-side';
  showActionBadges?: boolean;
}

function actionTone(action: OperationFile['action']): NonNullable<BadgeProps['tone']> {
  switch (action) {
    case 'CREATE':
      return 'success';
    case 'MODIFY':
      return 'warning';
    case 'DELETE':
      return 'danger';
  }
}

function lineClasses(kind: DiffLineKind): string {
  switch (kind) {
    case 'hunk':
      return 'bg-[var(--dg-info-bg)] text-[var(--dg-info)]';
    case 'header':
      return 'bg-[var(--dg-bg-subtle)]/60 text-[var(--dg-text-muted)]';
    case 'add':
      return 'bg-[var(--dg-success-bg)]/45 text-[var(--dg-success)]';
    case 'remove':
      return 'bg-[var(--dg-danger-bg)]/45 text-[var(--dg-danger)]';
    case 'meta':
      return 'bg-[var(--dg-bg-subtle)]/40 text-[var(--dg-text-muted)] italic';
    case 'context':
    default:
      return 'text-[var(--dg-text-secondary)]';
  }
}

/**
 * Dual-mode (Unified / Side-by-Side) Diff Viewer.
 * Security guarantee (D-13): renders every diff strictly as untrusted plain text
 * without HTML injection, Markdown parsing, linkification, or browser persistence.
 */
export function DiffViewer({
  diffs,
  files = [],
  truncated = false,
  defaultMode = 'unified',
  showActionBadges = true,
}: DiffViewerProps) {
  const { t } = useUiPreferences();
  const [mode, setMode] = useState<'unified' | 'side-by-side'>(defaultMode);
  const [collapsedMap, setCollapsedMap] = useState<Record<string, boolean>>({});

  const fileMetaByIndex = useMemo(() => {
    const map = new Map<number, OperationFile>();
    for (let i = 0; i < diffs.length; i += 1) {
      const candidate = files[i];
      if (candidate && candidate.path === diffs[i]?.path) {
        map.set(i, candidate);
      } else {
        const byPath = files.find((f) => f.path === diffs[i]?.path);
        if (byPath) map.set(i, byPath);
      }
    }
    return map;
  }, [diffs, files]);

  function fileKey(diff: FileDiff, index: number): string {
    return `${diff.path}::${index}`;
  }

  function isCollapsed(key: string): boolean {
    return Boolean(collapsedMap[key]);
  }

  function toggleFile(key: string) {
    setCollapsedMap((prev) => ({ ...prev, [key]: !prev[key] }));
  }

  function collapseAll() {
    const next: Record<string, boolean> = {};
    diffs.forEach((diff, index) => {
      next[fileKey(diff, index)] = true;
    });
    setCollapsedMap(next);
  }

  function expandAll() {
    setCollapsedMap({});
  }

  function jumpToFile(index: number) {
    const diff = diffs[index];
    if (!diff) return;
    const key = fileKey(diff, index);
    setCollapsedMap((prev) => ({ ...prev, [key]: false }));
    const element = document.getElementById(`diff-file-${index}`);
    if (element && typeof element.scrollIntoView === 'function') {
      element.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    }
  }

  return (
    <div className="space-y-3" data-diff-viewer-mode={mode}>
      {/* Controls Toolbar */}
      <div className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-3 py-2">
        <div className="flex flex-wrap items-center gap-1.5" role="group" aria-label="Diff view mode">
          <Button
            size="sm"
            variant={mode === 'unified' ? 'primary' : 'secondary'}
            aria-pressed={mode === 'unified'}
            onClick={() => setMode('unified')}
          >
            <Rows3 aria-hidden="true" className="h-3.5 w-3.5" />
            {t('diff.unified')}
          </Button>
          <Button
            size="sm"
            variant={mode === 'side-by-side' ? 'primary' : 'secondary'}
            aria-pressed={mode === 'side-by-side'}
            onClick={() => setMode('side-by-side')}
          >
            <Columns2 aria-hidden="true" className="h-3.5 w-3.5" />
            {t('diff.sideBySide')}
          </Button>
        </div>

        <div className="flex flex-wrap items-center gap-1.5">
          {diffs.length > 1 && (
            <>
              <Button size="sm" variant="ghost" onClick={expandAll}>
                {t('diff.expandAll')}
              </Button>
              <Button size="sm" variant="ghost" onClick={collapseAll}>
                {t('diff.collapseAll')}
              </Button>
            </>
          )}
        </div>
      </div>

      {truncated && (
        <div
          role="status"
          className="flex items-center gap-2 rounded-[var(--dg-radius-md)] border border-[var(--dg-warning-border)] bg-[var(--dg-warning-bg)] px-3 py-2 text-[12px] text-[var(--dg-text-primary)]"
        >
          <AlertTriangle aria-hidden="true" className="h-4 w-4 shrink-0 text-[var(--dg-warning)]" />
          <span>{t('diff.truncatedNotice')}</span>
        </div>
      )}

      {/* Quick file navigation chips when multiple files are in the diff */}
      {diffs.length > 1 && (
        <nav
          aria-label={t('diff.jumpToFile')}
          className="flex flex-wrap items-center gap-1.5 rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)] px-3 py-2"
        >
          <span className="text-[11px] font-semibold text-[var(--dg-text-muted)]">
            {t('diff.jumpToFile')}:
          </span>
          {diffs.map((diff, index) => {
            const meta = fileMetaByIndex.get(index);
            return (
              <button
                key={fileKey(diff, index)}
                type="button"
                onClick={() => jumpToFile(index)}
                className="inline-flex items-center gap-1 rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-surface)] px-2 py-0.5 font-mono text-[11px] text-[var(--dg-text-primary)] hover:border-[var(--dg-accent)] focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[var(--dg-accent)]"
              >
                {meta && (
                  <span
                    className={
                      meta.action === 'CREATE'
                        ? 'text-[var(--dg-success)]'
                        : meta.action === 'DELETE'
                          ? 'text-[var(--dg-danger)]'
                          : 'text-[var(--dg-warning)]'
                    }
                  >
                    {meta.action[0]}
                  </span>
                )}
                <span className="max-w-[220px] truncate">{diff.path}</span>
              </button>
            );
          })}
        </nav>
      )}

      {/* Per-file diff sections */}
      <div className="space-y-3">
        {diffs.map((diff, index) => {
          const key = fileKey(diff, index);
          const collapsed = isCollapsed(key);
          const meta = fileMetaByIndex.get(index);
          const isEmpty = !diff.diff || diff.diff.trim().length === 0;
          const parsedLines = isEmpty ? [] : parseUnifiedDiff(diff.diff);
          const sideBySideRows =
            !isEmpty && mode === 'side-by-side' ? buildSideBySideRows(parsedLines) : [];

          return (
            <section
              key={key}
              id={`diff-file-${index}`}
              className="overflow-hidden rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)]"
            >
              <header className="flex flex-wrap items-center justify-between gap-2 border-b border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] px-3 py-1.5">
                <div className="flex min-w-0 items-center gap-2">
                  <button
                    type="button"
                    aria-expanded={!collapsed}
                    aria-label={`${collapsed ? t('diff.expand') : t('diff.collapse')} ${diff.path}`}
                    onClick={() => toggleFile(key)}
                    className="rounded-[var(--dg-radius-sm)] p-0.5 text-[var(--dg-text-muted)] hover:bg-[var(--dg-bg-subtle)] hover:text-[var(--dg-text-primary)]"
                  >
                    {collapsed ? (
                      <ChevronRight aria-hidden="true" className="h-3.5 w-3.5" />
                    ) : (
                      <ChevronDown aria-hidden="true" className="h-3.5 w-3.5" />
                    )}
                  </button>
                  {showActionBadges && meta && (
                    <Badge tone={actionTone(meta.action)} mono>
                      {meta.action}
                    </Badge>
                  )}
                  <span className="truncate font-mono text-[11px] font-semibold text-[var(--dg-text-primary)]">
                    {diff.path}
                  </span>
                </div>

                <div className="flex shrink-0 items-center gap-2 font-mono text-[11px] tabular-nums">
                  {meta && (
                    <>
                      <span className="text-[var(--dg-success)]">+{meta.added}</span>
                      <span className="text-[var(--dg-danger)]">-{meta.removed}</span>
                    </>
                  )}
                  {!isEmpty && (
                    <span className="text-[var(--dg-text-muted)]">
                      {t('diff.linesCount', { count: parsedLines.length })}
                    </span>
                  )}
                </div>
              </header>

              {!collapsed && (
                isEmpty ? (
                  <p className="p-3 text-[12px] text-[var(--dg-text-muted)]">
                    {t('diff.emptyFile')}
                  </p>
                ) : mode === 'unified' ? (
                  <div className="max-h-96 overflow-auto font-mono text-[11px] leading-5">
                    <table className="w-full border-collapse">
                      <thead className="sr-only">
                        <tr>
                          <th>{t('diff.oldLine')}</th>
                          <th>{t('diff.newLine')}</th>
                          <th>Content</th>
                        </tr>
                      </thead>
                      <tbody>
                        {parsedLines.map((line, lineIdx) => (
                          <tr key={lineIdx} className={lineClasses(line.kind)}>
                            <td className="w-10 select-none border-r border-[var(--dg-border-subtle)]/60 px-2 text-right tabular-nums text-[var(--dg-text-muted)]">
                              {line.oldLine ?? ''}
                            </td>
                            <td className="w-10 select-none border-r border-[var(--dg-border-subtle)]/60 px-2 text-right tabular-nums text-[var(--dg-text-muted)]">
                              {line.newLine ?? ''}
                            </td>
                            <td className="whitespace-pre px-2.5">{line.content || ' '}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                ) : (
                  <div className="max-h-96 overflow-auto font-mono text-[11px] leading-5">
                    <table className="w-full min-w-[640px] border-collapse table-fixed">
                      <thead className="border-b border-[var(--dg-border-subtle)] bg-[var(--dg-bg-surface)] text-[10px] uppercase text-[var(--dg-text-muted)]">
                        <tr>
                          <th className="w-10 px-2 py-1 text-right">{t('diff.oldLine')}</th>
                          <th className="w-[calc(50%-2.5rem)] border-r border-[var(--dg-border-subtle)] px-2 py-1 text-left">
                            Before
                          </th>
                          <th className="w-10 px-2 py-1 text-right">{t('diff.newLine')}</th>
                          <th className="w-[calc(50%-2.5rem)] px-2 py-1 text-left">After</th>
                        </tr>
                      </thead>
                      <tbody>
                        {sideBySideRows.map((row, rowIdx) =>
                          row.kind === 'span' && row.spanLine ? (
                            <tr key={rowIdx} className={lineClasses(row.spanLine.kind)}>
                              <td colSpan={4} className="whitespace-pre px-2.5 py-0.5">
                                {row.spanLine.content || ' '}
                              </td>
                            </tr>
                          ) : (
                            <tr key={rowIdx}>
                              <td
                                className={`select-none border-r border-[var(--dg-border-subtle)]/50 px-2 text-right tabular-nums text-[var(--dg-text-muted)] ${
                                  row.left ? lineClasses(row.left.kind) : 'bg-[var(--dg-bg-surface)]/40'
                                }`}
                              >
                                {row.left?.oldLine ?? ''}
                              </td>
                              <td
                                className={`overflow-x-auto whitespace-pre border-r border-[var(--dg-border-subtle)] px-2 ${
                                  row.left ? lineClasses(row.left.kind) : 'bg-[var(--dg-bg-surface)]/40'
                                }`}
                              >
                                {row.left ? row.left.content || ' ' : ' '}
                              </td>
                              <td
                                className={`select-none border-r border-[var(--dg-border-subtle)]/50 px-2 text-right tabular-nums text-[var(--dg-text-muted)] ${
                                  row.right ? lineClasses(row.right.kind) : 'bg-[var(--dg-bg-surface)]/40'
                                }`}
                              >
                                {row.right?.newLine ?? ''}
                              </td>
                              <td
                                className={`overflow-x-auto whitespace-pre px-2 ${
                                  row.right ? lineClasses(row.right.kind) : 'bg-[var(--dg-bg-surface)]/40'
                                }`}
                              >
                                {row.right ? row.right.content || ' ' : ' '}
                              </td>
                            </tr>
                          ),
                        )}
                      </tbody>
                    </table>
                  </div>
                )
              )}
            </section>
          );
        })}
      </div>
    </div>
  );
}
