export type DiffLineKind = 'header' | 'hunk' | 'context' | 'add' | 'remove' | 'meta';

export interface ParsedDiffLine {
  kind: DiffLineKind;
  content: string;
  oldLine: number | null;
  newLine: number | null;
}

export interface SideBySideRow {
  kind: 'span' | 'pair';
  spanLine?: ParsedDiffLine;
  left?: ParsedDiffLine | null;
  right?: ParsedDiffLine | null;
}

const HUNK_HEADER_RE = /^@@\s+-(\d+)(?:,(\d+))?\s+\+(\d+)(?:,(\d+))?\s+@@/;

/**
 * Parses unified diff text into typed lines with exact old/new line numbers derived
 * strictly from `@@` hunk headers. Never fabricates lines or executes/interprets content.
 */
export function parseUnifiedDiff(rawDiff: string): ParsedDiffLine[] {
  if (!rawDiff || rawDiff.trim().length === 0) {
    return [];
  }

  const rawLines = rawDiff.replace(/\r\n/g, '\n').split('\n');
  const parsed: ParsedDiffLine[] = [];
  let oldLine: number | null = null;
  let newLine: number | null = null;
  let inHunk = false;

  for (const line of rawLines) {
    const hunkMatch = HUNK_HEADER_RE.exec(line);
    if (hunkMatch) {
      oldLine = Number.parseInt(hunkMatch[1] ?? '0', 10);
      newLine = Number.parseInt(hunkMatch[3] ?? '0', 10);
      inHunk = true;
      parsed.push({
        kind: 'hunk',
        content: line,
        oldLine: null,
        newLine: null,
      });
      continue;
    }

    if (
      line.startsWith('diff --git ') ||
      line.startsWith('index ') ||
      line.startsWith('--- ') ||
      line.startsWith('+++ ')
    ) {
      inHunk = false;
      oldLine = null;
      newLine = null;
      parsed.push({
        kind: 'header',
        content: line,
        oldLine: null,
        newLine: null,
      });
      continue;
    }

    if (line.startsWith('\\ ')) {
      parsed.push({
        kind: 'meta',
        content: line,
        oldLine: null,
        newLine: null,
      });
      continue;
    }

    if (inHunk) {
      if (line.startsWith('+')) {
        parsed.push({
          kind: 'add',
          content: line,
          oldLine: null,
          newLine,
        });
        if (newLine !== null) newLine += 1;
        continue;
      }
      if (line.startsWith('-')) {
        parsed.push({
          kind: 'remove',
          content: line,
          oldLine,
          newLine: null,
        });
        if (oldLine !== null) oldLine += 1;
        continue;
      }
      if (line.startsWith(' ') || line === '') {
        parsed.push({
          kind: 'context',
          content: line,
          oldLine,
          newLine,
        });
        if (oldLine !== null) oldLine += 1;
        if (newLine !== null) newLine += 1;
        continue;
      }
    }

    // Fallback for hunkless or non-standard lines: render faithfully without throwing.
    const fallbackKind: DiffLineKind = line.startsWith('+')
      ? 'add'
      : line.startsWith('-')
        ? 'remove'
        : 'meta';
    parsed.push({
      kind: fallbackKind,
      content: line,
      oldLine: null,
      newLine: null,
    });
  }

  return parsed;
}

/**
 * Projects parsed unified diff lines into side-by-side comparison rows by pairing
 * contiguous removal/addition blocks without inventing missing context lines.
 */
export function buildSideBySideRows(lines: ParsedDiffLine[]): SideBySideRow[] {
  const rows: SideBySideRow[] = [];
  let i = 0;

  while (i < lines.length) {
    const line = lines[i];
    if (!line) break;

    if (line.kind === 'header' || line.kind === 'hunk' || line.kind === 'meta') {
      rows.push({ kind: 'span', spanLine: line });
      i += 1;
      continue;
    }

    if (line.kind === 'context') {
      rows.push({ kind: 'pair', left: line, right: line });
      i += 1;
      continue;
    }

    // Pair contiguous blocks of removals followed by additions.
    const removals: ParsedDiffLine[] = [];
    const additions: ParsedDiffLine[] = [];
    while (i < lines.length && lines[i]?.kind === 'remove') {
      removals.push(lines[i]!);
      i += 1;
    }
    while (i < lines.length && lines[i]?.kind === 'add') {
      additions.push(lines[i]!);
      i += 1;
    }

    const pairCount = Math.max(removals.length, additions.length);
    for (let idx = 0; idx < pairCount; idx += 1) {
      rows.push({
        kind: 'pair',
        left: removals[idx] ?? null,
        right: additions[idx] ?? null,
      });
    }
  }

  return rows;
}
