import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { ExecutionStatusBadge } from '@/components/shared/ExecutionStatusBadge';
import { TaskStateBadge } from '@/components/shared/TaskStateBadge';
import { UiPreferencesProvider } from '@/preferences/UiPreferencesContext';
import { ApiError } from '@/services/api/errors';
import { ErrorState } from './StateViews';

describe('StateViews & localized status badges', () => {
  it('reveals safe collapsible technical details without exposing stack traces', async () => {
    const user = userEvent.setup();
    const error = new ApiError({
      kind: 'CONFLICT',
      status: 409,
      code: 'APPROVAL_OUTDATED',
      message: 'Approval target changed on the backend.',
      traceId: 'trace-safe-123',
      retryable: false,
    });

    render(
      <UiPreferencesProvider initialPreferences={{ locale: 'en-US' }}>
        <ErrorState error={error} />
      </UiPreferencesProvider>,
    );

    const toggle = screen.getByRole('button', { name: /Technical details/i });
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    await user.click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(screen.getByText('409')).toBeInTheDocument();
    expect(screen.getByText('trace-safe-123')).toBeInTheDocument();
  });

  it('renders pt-BR labels for task and execution states while preserving exact API codes', () => {
    render(
      <UiPreferencesProvider initialPreferences={{ locale: 'pt-BR' }}>
        <TaskStateBadge status="WAITING_APPROVAL" />
        <ExecutionStatusBadge status="RUNNING" />
      </UiPreferencesProvider>,
    );

    const taskBadge = screen.getByText('Aguardando Aprovação').closest('[data-task-status]');
    expect(taskBadge).toHaveAttribute('data-task-status', 'WAITING_APPROVAL');
    const execBadge = screen.getByText('Em execução').closest('[data-execution-status]');
    expect(execBadge).toHaveAttribute('data-execution-status', 'RUNNING');
  });
});
