import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { DocumentationPage } from '@/features/documentation/DocumentationPage';
import { ModelsPage } from '@/features/models/ModelsPage';
import { SettingsPage } from '@/features/settings/SettingsPage';
import { UI_PREFERENCES_STORAGE_KEY } from '@/preferences/uiPreferences';
import { ApiError } from '@/services/api/errors';
import { renderWithProviders } from '@/test/renderWithProviders';
import { createStubLiveClient } from '@/test/stubClient';

function create070DraftLiveClient() {
  const notFound = (path: string) =>
    Promise.reject(
      new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Endpoint ${path} awaiting phase B8.3`,
      }),
    );

  return createStubLiveClient({
    listProjects: () => Promise.resolve({ data: [], source: 'live' }),
    getOverview: () =>
      Promise.resolve({
        data: {
          health: {
            status: 'DEGRADED',
            backendVersion: '0.1.0-SNAPSHOT',
            contractVersion: '0.7.0-draft',
            provider: {
              provider: 'ollama',
              status: 'UNAVAILABLE',
              selectedModel: null,
              installedModelsCount: 0,
              message: 'Ollama daemon is offline',
            },
            memory: {
              operationalH2: { status: 'HEALTHY', entryCount: 2, lastUpdatedAt: '2026-12-29T12:00:00Z' },
              obsidianVault: {
                connected: false,
                optional: true,
                vaultPath: null,
                indexStatus: 'DISCONNECTED',
                noteCount: null,
              },
            },
          },
          projects: [],
          recentTasks: [],
          activeExecutions: [],
          agents: [],
          recentActivity: [],
        },
        source: 'live',
      }),
    listDocuments: () => notFound('/api/v1/documents'),
    listModelProviders: () => notFound('/api/v1/models/providers'),
    getSettings: () => notFound('/api/v1/settings'),
  });
}

describe('Stage 12 — OpenAPI 0.7.0-draft B8/B8.3 resilience for Documentation, Models, and Settings', () => {
  it('opens built-in 14-guide Help Center automatically when GET /documents returns 404', async () => {
    const user = userEvent.setup();
    renderWithProviders(<DocumentationPage />, {
      apiClient: create070DraftLiveClient(),
      initialEntries: ['/documentation'],
    });

    await waitFor(() => {
      expect(screen.getByText(/Project documentation endpoint awaiting Backend phase B8/i)).toBeInTheDocument();
    });
    expect(
      screen.getByRole('heading', { name: 'Getting Started with DocGen', level: 2 }),
    ).toBeInTheDocument();

    await user.type(screen.getByRole('searchbox', { name: /Search built-in help guides/i }), 'Obsidian');
    await user.click(
      screen.getByRole('button', { name: /Persistent Memory \(H2\) & Optional Obsidian Vault/i }),
    );
    expect(
      screen.getByRole('heading', { name: /Persistent Memory \(H2\) & Optional Obsidian Vault/i, level: 2 }),
    ).toBeInTheDocument();
  });

  it('shows honest /system/status provider summary when GET /models/providers returns 404', async () => {
    renderWithProviders(<ModelsPage />, {
      apiClient: create070DraftLiveClient(),
      initialEntries: ['/models'],
    });

    await waitFor(() => {
      expect(screen.getByText(/Detailed model management awaits Backend phase B8\.3/i)).toBeInTheDocument();
    });
    expect(screen.getByText(/Ollama daemon is offline/i)).toBeInTheDocument();
    expect(screen.getByText('UNAVAILABLE')).toBeInTheDocument();
  });

  it('keeps Local Interface Preferences working and resettable when GET /settings returns 404', async () => {
    window.localStorage.removeItem(UI_PREFERENCES_STORAGE_KEY);
    const user = userEvent.setup();
    renderWithProviders(<SettingsPage />, {
      apiClient: create070DraftLiveClient(),
      initialEntries: ['/settings'],
    });

    await waitFor(() => {
      expect(screen.getByText(/Backend settings endpoint awaiting phase B8\.3/i)).toBeInTheDocument();
    });
    expect(
      screen.getByRole('heading', { name: 'Local Interface Preferences', level: 2 }),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Light' }));
    expect(document.documentElement.dataset.theme).toBe('light');

    await user.click(screen.getByRole('button', { name: /Reset Local Preferences/i }));
    expect(screen.getByText(/Local interface preferences restored to defaults/i)).toBeInTheDocument();
  });
});
