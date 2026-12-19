import { Fragment, type ReactNode } from 'react';
import { cn } from '@/lib/cn';

type MarkdownBlock =
  | { type: 'heading'; level: 1 | 2 | 3 | 4 | 5 | 6; text: string }
  | { type: 'paragraph'; text: string }
  | { type: 'code'; language: string | null; content: string }
  | { type: 'blockquote'; lines: string[] }
  | { type: 'list'; ordered: boolean; items: string[] }
  | { type: 'rule' }
  | { type: 'table'; headers: string[]; rows: string[][] };

const UNSAFE_URL_SCHEME = /^\s*(javascript|data|vbscript):/i;

function isTableSeparator(line: string): boolean {
  const trimmed = line.trim();
  if (!trimmed.includes('|')) return false;
  const cells = splitTableRow(trimmed);
  return cells.length > 0 && cells.every((cell) => /^:?-{3,}:?$/.test(cell));
}

function splitTableRow(line: string): string[] {
  const trimmed = line.trim().replace(/^\|/, '').replace(/\|$/, '');
  return trimmed.split('|').map((cell) => cell.trim());
}

function isHorizontalRule(line: string): boolean {
  return /^(\s*[-*_]\s*){3,}$/.test(line);
}

/**
 * Pure block-level Markdown parser that outputs typed AST nodes without ever
 * interpreting raw HTML tags. Preserves DocGen decision D-13 (untrusted AI & repo content).
 */
function parseBlocks(markdown: string): MarkdownBlock[] {
  const lines = markdown.replace(/\r\n?/g, '\n').split('\n');
  const blocks: MarkdownBlock[] = [];
  let i = 0;

  while (i < lines.length) {
    const line = lines[i] ?? '';
    const trimmed = line.trim();

    if (!trimmed) {
      i += 1;
      continue;
    }

    // Fenced code block
    const fenceMatch = trimmed.match(/^```([a-zA-Z0-9_+-]*)\s*$/);
    if (fenceMatch) {
      const language = fenceMatch[1] ? fenceMatch[1] : null;
      const codeLines: string[] = [];
      i += 1;
      while (i < lines.length && !(lines[i] ?? '').trim().startsWith('```')) {
        codeLines.push(lines[i] ?? '');
        i += 1;
      }
      if (i < lines.length) {
        i += 1; // consume closing fence
      }
      blocks.push({ type: 'code', language, content: codeLines.join('\n') });
      continue;
    }

    // Heading (# .. ######)
    const headingMatch = trimmed.match(/^(#{1,6})\s+(.*)$/);
    if (headingMatch) {
      const level = headingMatch[1]!.length as 1 | 2 | 3 | 4 | 5 | 6;
      blocks.push({ type: 'heading', level, text: headingMatch[2]!.trim() });
      i += 1;
      continue;
    }

    // Horizontal rule
    if (isHorizontalRule(trimmed)) {
      blocks.push({ type: 'rule' });
      i += 1;
      continue;
    }

    // GFM pipe table
    if (trimmed.includes('|') && i + 1 < lines.length && isTableSeparator(lines[i + 1] ?? '')) {
      const headers = splitTableRow(trimmed);
      i += 2;
      const rows: string[][] = [];
      while (i < lines.length) {
        const rowLine = (lines[i] ?? '').trim();
        if (!rowLine || !rowLine.includes('|')) break;
        rows.push(splitTableRow(rowLine));
        i += 1;
      }
      blocks.push({ type: 'table', headers, rows });
      continue;
    }

    // Blockquote
    if (trimmed.startsWith('>')) {
      const quoteLines: string[] = [];
      while (i < lines.length && (lines[i] ?? '').trim().startsWith('>')) {
        quoteLines.push((lines[i] ?? '').trim().replace(/^>\s?/, ''));
        i += 1;
      }
      blocks.push({ type: 'blockquote', lines: quoteLines });
      continue;
    }

    // Unordered list
    if (/^[-*+]\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length && /^\s*[-*+]\s+/.test(lines[i] ?? '')) {
        items.push((lines[i] ?? '').replace(/^\s*[-*+]\s+/, '').trim());
        i += 1;
      }
      blocks.push({ type: 'list', ordered: false, items });
      continue;
    }

    // Ordered list
    if (/^\d+\.\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length && /^\s*\d+\.\s+/.test(lines[i] ?? '')) {
        items.push((lines[i] ?? '').replace(/^\s*\d+\.\s+/, '').trim());
        i += 1;
      }
      blocks.push({ type: 'list', ordered: true, items });
      continue;
    }

    // Paragraph (coalesce contiguous plain lines)
    const paragraphLines: string[] = [];
    while (i < lines.length) {
      const nextLine = lines[i] ?? '';
      const nextTrimmed = nextLine.trim();
      if (
        !nextTrimmed ||
        nextTrimmed.startsWith('```') ||
        /^#{1,6}\s+/.test(nextTrimmed) ||
        isHorizontalRule(nextTrimmed) ||
        nextTrimmed.startsWith('>') ||
        /^\s*[-*+]\s+/.test(nextLine) ||
        /^\s*\d+\.\s+/.test(nextLine) ||
        (nextTrimmed.includes('|') && i + 1 < lines.length && isTableSeparator(lines[i + 1] ?? ''))
      ) {
        break;
      }
      paragraphLines.push(nextTrimmed);
      i += 1;
    }
    blocks.push({ type: 'paragraph', text: paragraphLines.join(' ') });
  }

  return blocks;
}

/**
 * Parses inline Markdown spans into safe React nodes.
 * - Inline code is rendered verbatim.
 * - Images NEVER emit `<img>` tags so external URLs cannot leak local context (D-13).
 * - Links NEVER execute unsafe schemes (`javascript:`, `data:`, `vbscript:`) and always
 *   surface the literal destination transparently.
 */
function renderInline(text: string): ReactNode[] {
  const tokens: ReactNode[] = [];
  const pattern =
    /(`[^`]+`)|(!\[([^\]]*)\]\(([^)]+)\))|(\[([^\]]+)\]\(([^)]+)\))|(\*\*([^*]+)\*\*)|(\*([^*]+)\*)/g;

  let lastIndex = 0;
  let match: RegExpExecArray | null;
  let keyIndex = 0;

  while ((match = pattern.exec(text)) !== null) {
    if (match.index > lastIndex) {
      tokens.push(text.slice(lastIndex, match.index));
    }

    const key = `inl-${keyIndex++}`;
    if (match[1]) {
      tokens.push(
        <code
          key={key}
          className="rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-subtle)] px-1 py-0.5 font-mono text-[12px] text-[var(--dg-text-primary)]"
        >
          {match[1].slice(1, -1)}
        </code>,
      );
    } else if (match[2]) {
      const alt = match[3] || 'image';
      const destination = match[4] ?? '';
      tokens.push(
        <span
          key={key}
          data-blocked-image="true"
          className="inline-block rounded-[var(--dg-radius-sm)] border border-[var(--dg-border-default)] bg-[var(--dg-bg-canvas)] px-1.5 py-0.5 font-mono text-[11px] text-[var(--dg-text-muted)]"
        >
          [image not loaded: {alt} &lt;{destination}&gt;]
        </span>,
      );
    } else if (match[5]) {
      const label = match[6] ?? '';
      const destination = (match[7] ?? '').trim();
      if (UNSAFE_URL_SCHEME.test(destination)) {
        tokens.push(
          <span
            key={key}
            data-blocked-link="true"
            className="font-mono text-[11px] text-[var(--dg-warning)]"
          >
            [blocked link: {label}]
          </span>,
        );
      } else {
        tokens.push(
          <span key={key} className="inline-flex flex-wrap items-baseline gap-1">
            <span className="font-medium text-[var(--dg-accent)] underline decoration-[var(--dg-accent-border)]">
              {label}
            </span>
            <span className="font-mono text-[11px] text-[var(--dg-text-muted)]">
              &lt;{destination}&gt;
            </span>
          </span>,
        );
      }
    } else if (match[8]) {
      tokens.push(
        <strong key={key} className="font-semibold text-[var(--dg-text-primary)]">
          {match[9]}
        </strong>,
      );
    } else if (match[10]) {
      tokens.push(
        <em key={key} className="italic text-[var(--dg-text-primary)]">
          {match[11]}
        </em>,
      );
    }

    lastIndex = pattern.lastIndex;
  }

  if (lastIndex < text.length) {
    tokens.push(text.slice(lastIndex));
  }

  return tokens;
}

export interface SafeMarkdownProps {
  content: string;
  className?: string;
}

/**
 * Local-first safe Markdown renderer (D-13):
 * - Zero dangerouslySetInnerHTML / raw HTML parsing.
 * - Never loads remote images (blocks prompt-injection exfiltration beacons).
 * - Never executes unsafe link protocols.
 */
export function SafeMarkdown({ content, className }: SafeMarkdownProps) {
  const blocks = parseBlocks(content);

  return (
    <div className={cn('space-y-3 text-[13px] leading-6 text-[var(--dg-text-secondary)]', className)}>
      {blocks.map((block, index) => {
        const key = `blk-${index}`;
        switch (block.type) {
          case 'heading': {
            const headingClasses: Record<number, string> = {
              1: 'border-b border-[var(--dg-border-subtle)] pb-1.5 text-[18px] font-semibold text-[var(--dg-text-primary)]',
              2: 'pt-2 text-[15px] font-semibold text-[var(--dg-text-primary)]',
              3: 'pt-1 text-[14px] font-semibold text-[var(--dg-text-primary)]',
              4: 'text-[13px] font-semibold text-[var(--dg-text-primary)]',
              5: 'text-[12px] font-semibold uppercase tracking-wide text-[var(--dg-text-primary)]',
              6: 'text-[12px] font-semibold text-[var(--dg-text-muted)]',
            };
            const Tag = `h${block.level}` as 'h1' | 'h2' | 'h3' | 'h4' | 'h5' | 'h6';
            return (
              <Tag key={key} className={headingClasses[block.level]}>
                {renderInline(block.text)}
              </Tag>
            );
          }

          case 'paragraph':
            return <p key={key}>{renderInline(block.text)}</p>;

          case 'code':
            return (
              <div
                key={key}
                className="overflow-hidden rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] bg-[var(--dg-bg-canvas)]"
              >
                {block.language && (
                  <div className="border-b border-[var(--dg-border-subtle)] bg-[var(--dg-bg-sidebar)] px-3 py-1 font-mono text-[11px] text-[var(--dg-text-muted)]">
                    {block.language}
                  </div>
                )}
                <pre className="overflow-x-auto p-3 font-mono text-[12px] leading-5 text-[var(--dg-text-primary)]">
                  <code>{block.content}</code>
                </pre>
              </div>
            );

          case 'blockquote':
            return (
              <blockquote
                key={key}
                className="border-l-2 border-[var(--dg-accent-border)] bg-[var(--dg-bg-canvas)]/70 px-3 py-2 text-[12px] text-[var(--dg-text-secondary)]"
              >
                {block.lines.map((quoteLine, qIdx) => (
                  <p key={qIdx}>{renderInline(quoteLine)}</p>
                ))}
              </blockquote>
            );

          case 'list': {
            const ListTag = block.ordered ? 'ol' : 'ul';
            return (
              <ListTag
                key={key}
                className={cn(
                  'space-y-1 pl-5',
                  block.ordered ? 'list-decimal' : 'list-disc',
                )}
              >
                {block.items.map((item, itemIdx) => (
                  <li key={itemIdx} className="pl-1">
                    {renderInline(item)}
                  </li>
                ))}
              </ListTag>
            );
          }

          case 'rule':
            return <hr key={key} className="border-t border-[var(--dg-border-default)]" />;

          case 'table':
            return (
              <div key={key} className="overflow-x-auto">
                <table className="w-full border-collapse rounded-[var(--dg-radius-md)] border border-[var(--dg-border-subtle)] text-left text-[12px]">
                  <thead>
                    <tr className="border-b border-[var(--dg-border-default)] bg-[var(--dg-bg-sidebar)]">
                      {block.headers.map((header, hIdx) => (
                        <th
                          key={hIdx}
                          className="px-3 py-2 font-semibold text-[var(--dg-text-primary)]"
                        >
                          {renderInline(header)}
                        </th>
                      ))}
                    </tr>
                  </thead>
                  <tbody className="divide-y divide-[var(--dg-border-subtle)]">
                    {block.rows.map((row, rIdx) => (
                      <tr key={rIdx}>
                        {row.map((cell, cIdx) => (
                          <td key={cIdx} className="px-3 py-2 text-[var(--dg-text-secondary)]">
                            <Fragment>{renderInline(cell)}</Fragment>
                          </td>
                        ))}
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            );
        }
      })}
    </div>
  );
}
