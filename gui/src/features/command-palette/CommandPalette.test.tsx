import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { createDemoDocGenClient } from '@/services/mocks/demoClient';
import { renderWithProviders } from '@/test/renderWithProviders';
import { CommandPalette } from './CommandPalette';

const DEMO_CONFIG = {
  dataMode: 'demo' as const,
  baseUrl: 'http://127.0.0.1:8080',
  requestTimeoutMs: 10000,
};

describe('CommandPalette', () => {
  it('filters routes, loaded projects, and safe actions via keyboard without exposing destructive mutations', async () => {
    const user = userEvent.setup();
    const onOpenChange = vi.fn();
    const client = createDemoDocGenClient(DEMO_CONFIG);

    renderWithProviders(<CommandPalette open onOpenChange={onOpenChange} />, {
      apiClient: client,
      initialEntries: ['/overview'],
    });

    const combobox = screen.getByRole('combobox');
    await waitFor(() => expect(combobox).toBeInTheDocument());

    await user.type(combobox, 'Diagnostics');
    expect(screen.getAllByText(/Diagnostics/i).length).toBeGreaterThan(0);

    // Ensure no destructive approval/delete/shell actions exist in the palette
    await user.clear(combobox);
    await user.type(combobox, 'Delete');
    expect(screen.getByText(/No matching commands/i)).toBeInTheDocument();

    await user.clear(combobox);
    await user.type(combobox, 'theme');
    await user.keyboard('{Enter}');
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });
});
