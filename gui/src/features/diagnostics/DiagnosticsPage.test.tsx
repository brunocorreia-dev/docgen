import { render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it } from 'vitest';
import { createDemoDocGenClient } from '@/services/mocks/demoClient';
import { renderWithProviders } from '@/test/renderWithProviders';
import {
  buildDiagnosticSnapshot,
  formatDiagnosticJson,
  formatDiagnosticMarkdown,
  sanitizeDiagnosticText,
} from './diagnosticReport';
import { DiagnosticsPage } from './DiagnosticsPage';

describe('diagnosticReport & DiagnosticsPage', () => {
  it('redacts private Unix paths, Windows paths, and credential-like strings from exported text', () => {
    const authHeader = 'Bearer ' + 'synth_' + 'session_' + 'example';
    const cookieSample = 'docgen_session=' + 'cookie_' + 'example_' + 'value';
    const raw = `Failure reading /home/bruno/private-repo/secret.env and C:\\Users\\bruno\\code\\app with ${authHeader} and ${cookieSample}`;
    const sanitized = sanitizeDiagnosticText(raw);

    expect(sanitized).not.toContain('/home/bruno');
    expect(sanitized).not.toContain('C:\\Users\\bruno');
    expect(sanitized).not.toContain('synth_session_example');
    expect(sanitized).not.toContain('cookie_example_value');
    expect(sanitized).toContain('<redacted-path>');
    expect(sanitized).toContain('<redacted>');
  });

  it('reports missing components honestly as UNKNOWN and disconnected Obsidian as NOT_CONFIGURED', () => {
    const snapshot = buildDiagnosticSnapshot({
      health: {
        status: 'DEGRADED',
        backendVersion: '0.1.0-test',
        contractVersion: '0.7.0-draft',
        components: [
          { name: 'database', state: 'UP', detail: 'H2 ready' },
          { name: 'modelProvider', state: 'DOWN', detail: 'Ollama offline at /home/bruno/ollama' },
        ],
        provider: {
          provider: 'ollama',
          status: 'UNAVAILABLE',
          selectedModel: null,
          installedModelsCount: 0,
          message: 'Ollama offline',
        },
        memory: {
          operationalH2: { status: 'HEALTHY', entryCount: 4, lastUpdatedAt: '2026-12-29T12:00:00Z' },
          obsidianVault: {
            connected: false,
            optional: true,
            vaultPath: null,
            indexStatus: 'DISCONNECTED',
            noteCount: null,
          },
        },
      },
      dataMode: 'live',
      locale: 'en-US',
      theme: 'dark',
      sessionStatus: 'ready',
      sseState: 'connected',
      browserOnline: true,
      now: new Date('2026-12-29T12:00:00Z'),
    });

    const engine = snapshot.components.find((c) => c.id === 'engine');
    const provider = snapshot.components.find((c) => c.id === 'provider');
    const obsidian = snapshot.components.find((c) => c.id === 'obsidian');

    expect(engine?.status).toBe('UNKNOWN');
    expect(provider?.status).toBe('UNAVAILABLE');
    expect(provider?.detail).not.toContain('/home/bruno');
    expect(obsidian?.status).toBe('NOT_CONFIGURED');

    const md = formatDiagnosticMarkdown(snapshot);
    const json = formatDiagnosticJson(snapshot);
    expect(md).toContain('0.7.0-draft');
    expect(md).not.toContain('/home/bruno');
    expect(JSON.parse(json).components).toHaveLength(8);
  });

  it('renders monitored components and export actions on DiagnosticsPage', async () => {
    const client = createDemoDocGenClient({
      dataMode: 'demo',
      baseUrl: 'http://127.0.0.1:8080',
      requestTimeoutMs: 10000,
    });
    renderWithProviders(<DiagnosticsPage />, { apiClient: client, initialEntries: ['/diagnostics'] });

    await waitFor(() => {
      expect(screen.getByText('Environment Diagnostics')).toBeInTheDocument();
    });
    expect(screen.getByRole('button', { name: /Export Markdown/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Export JSON/i })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Copy sanitized summary/i })).toBeInTheDocument();
    expect(screen.getByRole('heading', { name: 'Local Backend Server' })).toBeInTheDocument();
  });

  it('renders sanitized notice cleanly when instantiated with isolated render check', () => {
    const snapshot = buildDiagnosticSnapshot({
      health: null,
      dataMode: 'live',
      locale: 'pt-BR',
      theme: 'light',
      sessionStatus: 'unauthenticated',
      sseState: 'disconnected',
      browserOnline: false,
    });
    const { container } = render(<pre>{formatDiagnosticMarkdown(snapshot)}</pre>);
    expect(container.textContent).toContain('Sanitization guarantee');
    expect(container.textContent).toContain('UNAVAILABLE');
  });
});
