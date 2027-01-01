import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { UI_PREFERENCES_STORAGE_KEY } from '@/preferences/uiPreferences';
import { createDemoDocGenClient } from '@/services/mocks/demoClient';
import { renderWithProviders } from '@/test/renderWithProviders';
import { FirstRunWizard } from './FirstRunWizard';

const DEMO_CONFIG = {
  dataMode: 'demo' as const,
  baseUrl: 'http://127.0.0.1:8080',
  requestTimeoutMs: 10000,
};

describe('FirstRunWizard', () => {
  it('walks through all 6 steps including offline AI fallback and marks onboarding completed on finish', async () => {
    window.localStorage.removeItem(UI_PREFERENCES_STORAGE_KEY);
    const user = userEvent.setup();
    const onOpenChange = vi.fn();
    const client = createDemoDocGenClient(DEMO_CONFIG);

    renderWithProviders(<FirstRunWizard open onOpenChange={onOpenChange} />, {
      apiClient: client,
      initialEntries: ['/overview'],
    });

    expect(screen.getByText('Welcome to DocGen')).toBeInTheDocument();
    expect(screen.getByText('Step 1 of 6')).toBeInTheDocument();

    // Advance through steps 2..6
    await user.click(screen.getByRole('button', { name: /Next/i }));
    await waitFor(() => expect(screen.getByText('Step 2 of 6')).toBeInTheDocument());

    await user.click(screen.getByRole('button', { name: /Next/i }));
    expect(screen.getByText('Step 3 of 6')).toBeInTheDocument();
    expect(screen.getByText(/Path examples/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Next/i }));
    expect(screen.getByText('Step 4 of 6')).toBeInTheDocument();
    expect(screen.getByText(/File Inspection/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Next/i }));
    expect(screen.getByText('Step 5 of 6')).toBeInTheDocument();
    expect(screen.getByText(/Available without model/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Next/i }));
    expect(screen.getByText('Step 6 of 6')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Finish/i }));
    expect(onOpenChange).toHaveBeenCalledWith(false);

    const saved = JSON.parse(window.localStorage.getItem(UI_PREFERENCES_STORAGE_KEY) ?? '{}');
    expect(saved.onboardingCompleted).toBe(true);
  });

  it('can be skipped safely without blocking workspace usage', async () => {
    window.localStorage.removeItem(UI_PREFERENCES_STORAGE_KEY);
    const user = userEvent.setup();
    const onOpenChange = vi.fn();
    const client = createDemoDocGenClient(DEMO_CONFIG);

    renderWithProviders(<FirstRunWizard open onOpenChange={onOpenChange} />, {
      apiClient: client,
      initialEntries: ['/overview'],
    });

    await user.click(screen.getByRole('button', { name: /Skip for now/i }));
    expect(onOpenChange).toHaveBeenCalledWith(false);
  });
});
