import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { UiPreferencesProvider } from '@/preferences/UiPreferencesContext';
import { buildSideBySideRows, parseUnifiedDiff } from './diffParser';
import { DiffViewer } from './DiffViewer';

function renderViewer(ui: React.ReactElement) {
  return render(
    <UiPreferencesProvider initialPreferences={{ locale: 'en-US' }}>{ui}</UiPreferencesProvider>,
  );
}

describe('diffParser & DiffViewer (Pacote 10 — 12 scenarios + D-13 security)', () => {
  it('1. renders empty file notice cleanly for valid empty files (0 added, 0 removed)', () => {
    renderViewer(
      <DiffViewer
        diffs={[{ path: 'empty.txt', diff: '' }]}
        files={[{ action: 'CREATE', path: 'empty.txt', added: 0, removed: 0 }]}
      />,
    );
    expect(screen.getByText(/No textual diff lines returned for this empty file/i)).toBeInTheDocument();
  });

  it('2. parses single-line modification with exact old and new line numbers', () => {
    const raw = ['--- a/src/App.java', '+++ b/src/App.java', '@@ -10,3 +10,3 @@', ' int a = 1;', '-int b = 2;', '+int b = 3;', ' int c = 4;'].join('\n');
    const lines = parseUnifiedDiff(raw);
    const removed = lines.find((l) => l.kind === 'remove');
    const added = lines.find((l) => l.kind === 'add');
    expect(removed?.oldLine).toBe(11);
    expect(removed?.newLine).toBeNull();
    expect(added?.oldLine).toBeNull();
    expect(added?.newLine).toBe(11);
  });

  it('3. handles multi-hunk diffs with non-contiguous line numbers accurately', () => {
    const raw = [
      '@@ -2,2 +2,2 @@',
      '-old2',
      '+new2',
      '@@ -40,2 +40,3 @@',
      ' ctx40',
      '+inserted41',
    ].join('\n');
    const lines = parseUnifiedDiff(raw);
    const inserted = lines.find((l) => l.content === '+inserted41');
    expect(inserted?.newLine).toBe(41);
  });

  it('4 & 5. handles full file creation and full file deletion cleanly', () => {
    const createDiff = '@@ -0,0 +1,2 @@\n+line 1\n+line 2';
    const deleteDiff = '@@ -1,2 +0,0 @@\n-old 1\n-old 2';

    const createdLines = parseUnifiedDiff(createDiff);
    expect(createdLines.filter((l) => l.kind === 'add')).toHaveLength(2);
    expect(createdLines[1]?.newLine).toBe(1);

    const deletedLines = parseUnifiedDiff(deleteDiff);
    expect(deletedLines.filter((l) => l.kind === 'remove')).toHaveLength(2);
    expect(deletedLines[1]?.oldLine).toBe(1);
  });

  it('6. supports multi-file jump navigation, collapse all, and expand all', async () => {
    const user = userEvent.setup();
    renderViewer(
      <DiffViewer
        diffs={[
          { path: 'src/One.java', diff: '@@ -1,1 +1,1 @@\n-a\n+b' },
          { path: 'src/Two.java', diff: '@@ -1,1 +1,1 @@\n-c\n+d' },
        ]}
        files={[
          { action: 'MODIFY', path: 'src/One.java', added: 1, removed: 1 },
          { action: 'MODIFY', path: 'src/Two.java', added: 1, removed: 1 },
        ]}
      />,
    );

    expect(screen.getByText('+b')).toBeInTheDocument();
    expect(screen.getByText('+d')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Collapse all/i }));
    expect(screen.queryByText('+b')).not.toBeInTheDocument();
    expect(screen.queryByText('+d')).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Expand all/i }));
    expect(screen.getByText('+b')).toBeInTheDocument();
  });

  it('7. switches cleanly between Unified and Side-by-side modes without fabricating lines', async () => {
    const user = userEvent.setup();
    const raw = '@@ -1,2 +1,3 @@\n context\n-old\n+newA\n+newB';
    const rows = buildSideBySideRows(parseUnifiedDiff(raw));
    const pairRows = rows.filter((r) => r.kind === 'pair');
    // context, (old vs newA), (null vs newB) => 3 pair rows, never fabricating left for newB
    expect(pairRows).toHaveLength(3);
    expect(pairRows[2]?.left).toBeNull();
    expect(pairRows[2]?.right?.content).toBe('+newB');

    renderViewer(<DiffViewer diffs={[{ path: 'src/Example.ts', diff: raw }]} />);
    await user.click(screen.getByRole('button', { name: /Side-by-side/i }));
    expect(screen.getByText('Before')).toBeInTheDocument();
    expect(screen.getByText('After')).toBeInTheDocument();
    expect(screen.getByText('+newB')).toBeInTheDocument();
  });

  it('8. handles very long lines without truncating or throwing', () => {
    const longLine = '+' + 'x'.repeat(2500);
    renderViewer(<DiffViewer diffs={[{ path: 'wide.txt', diff: `@@ -0,0 +1,1 @@\n${longLine}` }]} />);
    expect(screen.getByText(longLine)).toBeInTheDocument();
  });

  it('9. renders malicious HTML, script tags, and markdown links strictly as untrusted plain text (D-13)', () => {
    const xssPayload = '+<script>window.__xss=1</script><img src=x onerror="alert(1)">[click](javascript:alert(1))';
    const { container } = renderViewer(
      <DiffViewer diffs={[{ path: 'evil.html', diff: `@@ -0,0 +1,1 @@\n${xssPayload}` }]} />,
    );
    expect(container.querySelector('script')).toBeNull();
    expect(container.querySelector('img')).toBeNull();
    expect(container.querySelector('a[href^="javascript"]')).toBeNull();
    expect(screen.getByText(xssPayload)).toBeInTheDocument();
  });

  it('10 & 11. preserves no-newline markers and malformed hunkless diffs without throwing', () => {
    const raw = '@@ -1,1 +1,1 @@\n-old\n\\ No newline at end of file\n+new';
    const parsed = parseUnifiedDiff(raw);
    expect(parsed.some((l) => l.kind === 'meta' && l.content.includes('No newline'))).toBe(true);

    const malformed = 'arbitrary text without hunk\n+added line\n-removed line';
    const parsedMalformed = parseUnifiedDiff(malformed);
    expect(parsedMalformed).toHaveLength(3);
    expect(parsedMalformed[0]?.oldLine).toBeNull();
  });

  it('12. shows truncation warning notice and never persists diff text to localStorage', () => {
    window.localStorage.clear();
    const secretLikeDiffLine = '+private_line_content_12345';
    renderViewer(
      <DiffViewer
        truncated
        diffs={[{ path: 'src/File.java', diff: `@@ -0,0 +1,1 @@\n${secretLikeDiffLine}` }]}
      />,
    );
    expect(screen.getByText(/Diff output may be truncated/i)).toBeInTheDocument();
    expect(window.localStorage.length).toBe(0);
  });
});
