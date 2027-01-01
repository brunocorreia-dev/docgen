import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { createDemoDocGenClient } from '@/services/mocks/demoClient';
import { renderWithProviders } from '@/test/renderWithProviders';
import { ApprovalsCenterPage } from './ApprovalsCenterPage';

const DEMO_CONFIG = {
  dataMode: 'demo' as const,
  baseUrl: 'http://127.0.0.1:8080',
  requestTimeoutMs: 10000,
};

describe('ApprovalsCenterPage', () => {
  it('lists waiting-approval tasks and proposed memory notes while forbidding batch approval', async () => {
    const user = userEvent.setup();
    const client = createDemoDocGenClient(DEMO_CONFIG);

    renderWithProviders(<ApprovalsCenterPage />, {
      apiClient: client,
      initialEntries: ['/approvals'],
    });

    await waitFor(() => {
      expect(screen.getByRole('heading', { name: 'Human Approvals Center' })).toBeInTheDocument();
    });

    expect(
      screen.getByText(/Batch approval, silent approval, and keyboard-shortcut auto-approval are disabled/i),
    ).toBeInTheDocument();
    // Ensure no "Approve all" button ever exists
    expect(screen.queryByRole('button', { name: /approve all/i })).not.toBeInTheDocument();

    await waitFor(() => {
      expect(screen.getAllByRole('link', { name: /Review & Decide/i }).length).toBeGreaterThan(0);
    });

    await user.click(screen.getByRole('tab', { name: /Memory Proposals/i }));
    await waitFor(() => {
      expect(
        screen.getByRole('heading', { name: 'Memory Proposals', level: 2 }),
      ).toBeInTheDocument();
    });
  });
});
