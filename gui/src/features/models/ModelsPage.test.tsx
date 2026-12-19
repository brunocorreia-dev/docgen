import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';
import { DEMO_MODEL_PROVIDERS, DEMO_OVERVIEW_SNAPSHOT } from '@/services/mocks/demoFixtures';
import { createStubLiveClient } from '@/test/stubClient';

function renderModelsDemo() {
  const apiClient = createDocGenClient({
    baseUrl: 'http://127.0.0.1:8080',
    dataMode: 'demo',
    requestTimeoutMs: 5_000,
  });
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  return render(
    <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={['/models']}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Models feature (Backend-mediated Ollama)', () => {
  it('displays Ollama provider configuration, installed models, and allows selecting another model via Backend', async () => {
    const user = userEvent.setup();
    renderModelsDemo();

    const main = screen.getByRole('main');
    expect(await within(main).findByText('Ollama (via Backend)')).toBeInTheDocument();
    expect(within(main).getAllByText('qwen2.5-coder:14b').length).toBeGreaterThanOrEqual(2);
    expect(within(main).getByText('llama3.1:8b')).toBeInTheDocument();
    expect(
      within(main).getByText(/the Web GUI never connects directly to Ollama/i),
    ).toBeInTheDocument();

    // Switch active model to llama3.1:8b
    const llamaRow = within(main).getByText('llama3.1:8b').closest('tr')!;
    await user.click(within(llamaRow).getByRole('button', { name: 'Select' }));

    await waitFor(() => {
      expect(within(llamaRow).getByText('SELECTED')).toBeInTheDocument();
    });
  });

  it('degrades gracefully when Ollama is unavailable without breaking the page', async () => {
    const unavailableProvider = {
      ...structuredClone(DEMO_MODEL_PROVIDERS[0]!),
      status: 'UNAVAILABLE' as const,
      connectionState: 'DISCONNECTED' as const,
      availableModels: [],
      selectedModel: null,
      message: 'Ollama is not running on 127.0.0.1:11434.',
    };

    const liveClient = createStubLiveClient({
      getOverview: vi.fn().mockResolvedValue({ data: DEMO_OVERVIEW_SNAPSHOT, source: 'live' }),
      listModelProviders: vi
        .fn()
        .mockResolvedValue({ data: [unavailableProvider], source: 'live' }),
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false } },
    });

    render(
      <AppProviders apiClient={liveClient} queryClient={queryClient} enableRealtime={false}>
        <MemoryRouter initialEntries={['/models']}>
          <AppRoutes />
        </MemoryRouter>
      </AppProviders>,
    );

    const main = screen.getByRole('main');
    expect(
      await within(main).findByText(/Ollama \(via Backend\) is currently unavailable/i),
    ).toBeInTheDocument();
    expect(
      within(main).getByText(/Non-AI DocGen features.*continue operating normally/i),
    ).toBeInTheDocument();
  });
});
