import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import {
  AUDIT_INITIAL_VISIBLE_COUNT,
  AnalysisPrivacyAudit,
} from '@/features/architecture/AnalysisPrivacyAudit';
import type { AnalysisReport } from '@/types/domain';

type AnalysisContext = AnalysisReport['context'];

function makeContext(overrides: Partial<AnalysisContext> = {}): AnalysisContext {
  return {
    included: [],
    excluded: [],
    bytes: 0,
    truncated: false,
    redactions: 0,
    ...overrides,
  };
}

describe('AnalysisPrivacyAudit (P3-01)', () => {
  it('handles zero included files and zero excluded files explicitly while preserving summary totals', async () => {
    const user = userEvent.setup();
    render(<AnalysisPrivacyAudit analysisId="an-empty" context={makeContext()} />);

    expect(screen.getByText('0 included')).toBeInTheDocument();
    expect(screen.getByText('0 excluded')).toBeInTheDocument();
    expect(screen.getByText('0 B')).toBeInTheDocument();
    expect(screen.getByText('0 redaction(s)')).toBeInTheDocument();
    expect(screen.getByText(/no files were excluded from the model context/i)).toBeInTheDocument();

    const toggleIncluded = screen.getByRole('button', {
      name: /included files sent to model \(0\)/i,
    });
    expect(toggleIncluded).toHaveAttribute('aria-expanded', 'false');

    await user.click(toggleIncluded);
    expect(toggleIncluded).toHaveAttribute('aria-expanded', 'true');
    expect(
      screen.getByText(/no repository files were included in the model context/i),
    ).toBeInTheDocument();
  });

  it('displays single included file with exact path, bytes, and per-file redactions when expanded, and supports keyboard toggle', async () => {
    const user = userEvent.setup();
    render(
      <AnalysisPrivacyAudit
        analysisId="an-one"
        context={makeContext({
          included: [{ path: 'src/main/java/App.java', bytes: 2048, redactions: 3 }],
          bytes: 2048,
          redactions: 3,
        })}
      />,
    );

    expect(screen.getByText('1 included')).toBeInTheDocument();
    expect(screen.getByText('3 redaction(s)')).toBeInTheDocument();

    const toggle = screen.getByRole('button', {
      name: /included files sent to model \(1\)/i,
    });
    toggle.focus();
    await user.keyboard('{Enter}');

    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    const list = screen.getByRole('list', { name: /included files sent to model/i });
    expect(within(list).getByText('src/main/java/App.java')).toBeInTheDocument();
    expect(within(list).getByText('2.0 KB')).toBeInTheDocument();
    expect(within(list).getByText('3 redactions')).toBeInTheDocument();

    // Collapse back with Space key
    await user.keyboard(' ');
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
  });

  it('renders all 12 excluded files without a Show all button when count is exactly 12', () => {
    const excluded = Array.from({ length: AUDIT_INITIAL_VISIBLE_COUNT }, (_, idx) => ({
      path: `secrets/file-${idx + 1}.env`,
      reason: 'SENSITIVE_FILE',
    }));

    render(
      <AnalysisPrivacyAudit
        analysisId="an-12"
        context={makeContext({ excluded })}
      />,
    );

    const list = screen.getByRole('list', { name: /excluded files held back from model/i });
    expect(within(list).getAllByRole('listitem')).toHaveLength(12);
    expect(screen.getByText(/showing 12 of 12 excluded files/i)).toBeInTheDocument();
    expect(
      screen.queryByRole('button', { name: /show all/i }),
    ).not.toBeInTheDocument();
  });

  it('reveals all excluded files beyond 12 via Show all / Show fewer and discloses UI hiding count', async () => {
    const user = userEvent.setup();
    const excluded = Array.from({ length: 18 }, (_, idx) => ({
      path: `config/secret-${idx + 1}.key`,
      reason: idx % 2 === 0 ? 'SENSITIVE_FILE' : 'IGNORED_BY_POLICY',
    }));

    render(
      <AnalysisPrivacyAudit
        analysisId="an-18"
        context={makeContext({ excluded })}
      />,
    );

    const list = screen.getByRole('list', { name: /excluded files held back from model/i });
    expect(within(list).getAllByRole('listitem')).toHaveLength(12);
    expect(screen.getByText(/showing 12 of 18 excluded files \(6 hidden in ui view\)/i)).toBeInTheDocument();
    expect(within(list).queryByText('config/secret-18.key (IGNORED_BY_POLICY)')).not.toBeInTheDocument();

    const showAllBtn = screen.getByRole('button', { name: /show all 18 excluded files/i });
    expect(showAllBtn).toHaveAttribute('aria-expanded', 'false');

    await user.click(showAllBtn);
    expect(showAllBtn).toHaveAttribute('aria-expanded', 'true');
    expect(within(list).getAllByRole('listitem')).toHaveLength(18);
    expect(within(list).getByText('config/secret-18.key (IGNORED_BY_POLICY)')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /show fewer excluded files/i }));
    expect(within(list).getAllByRole('listitem')).toHaveLength(12);
  });

  it('handles large volumes of included and excluded files cleanly and allows inspecting every record', async () => {
    const user = userEvent.setup();
    const included = Array.from({ length: 45 }, (_, idx) => ({
      path: `src/module-${idx + 1}/Service${idx + 1}.java`,
      bytes: 1024 + idx * 10,
      redactions: idx === 44 ? 2 : 0,
    }));
    const excluded = Array.from({ length: 30 }, (_, idx) => ({
      path: `build/artifact-${idx + 1}.jar`,
      reason: 'BINARY_FILE',
    }));

    render(
      <AnalysisPrivacyAudit
        analysisId="an-large"
        context={makeContext({
          included,
          excluded,
          bytes: 54_000,
          redactions: 2,
        })}
      />,
    );

    expect(screen.getByText('45 included')).toBeInTheDocument();
    expect(screen.getByText('30 excluded')).toBeInTheDocument();

    // Expand included list -> initially shows 12 of 45, then Show all reveals all 45
    await user.click(
      screen.getByRole('button', { name: /included files sent to model \(45\)/i }),
    );
    const incList = screen.getByRole('list', { name: /included files sent to model/i });
    expect(within(incList).getAllByRole('listitem')).toHaveLength(12);
    expect(screen.getByText(/showing 12 of 45 included files \(33 hidden in ui view\)/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /show all 45 included files/i }));
    expect(within(incList).getAllByRole('listitem')).toHaveLength(45);
    expect(within(incList).getByText('src/module-45/Service45.java')).toBeInTheDocument();
    expect(within(incList).getByText('2 redactions')).toBeInTheDocument();
  });

  it('explicitly distinguishes backend truncation from GUI list collapsing and renders special characters and long paths safely as untrusted text', async () => {
    const user = userEvent.setup();
    const longPath =
      'packages/very-deeply-nested-directory-structure/with/segments/that/keep/going/ExtremelyLongJavaServiceImplementationClassName.java';
    const xssPath = '<img src=x onerror=alert(1)>/secret.env';
    const xssReason = '<script>alert("xss")</script>';

    const { rerender } = render(
      <AnalysisPrivacyAudit
        analysisId="an-trunc"
        context={makeContext({
          included: [{ path: longPath, bytes: 9_000, redactions: 1 }],
          excluded: [{ path: xssPath, reason: xssReason }],
          bytes: 9_000,
          redactions: 1,
          truncated: true,
        })}
      />,
    );

    expect(screen.getByText('TRUNCATED')).toBeInTheDocument();
    expect(screen.getByRole('note')).toHaveTextContent(
      /backend context truncation active.*separate from list collapsing controls in the gui/i,
    );

    // Special HTML characters are rendered literally as text, never executed as DOM
    expect(screen.getByText(`${xssPath} (${xssReason})`)).toBeInTheDocument();
    expect(document.querySelector('img[onerror]')).toBeNull();
    expect(document.querySelector('script')).toBeNull();

    // Expand included list to verify long path renders safely
    await user.click(
      screen.getByRole('button', { name: /included files sent to model \(1\)/i }),
    );
    expect(screen.getByText(longPath)).toBeInTheDocument();

    // Switching analysisId resets local UI expansion state
    rerender(
      <AnalysisPrivacyAudit
        analysisId="an-other"
        context={makeContext({
          included: [{ path: 'README.md', bytes: 100, redactions: 0 }],
          bytes: 100,
        })}
      />,
    );
    expect(
      screen.getByRole('button', { name: /included files sent to model \(1\)/i }),
    ).toHaveAttribute('aria-expanded', 'false');
  });
});
