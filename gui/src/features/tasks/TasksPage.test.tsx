import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';
import { TASK_STATUSES } from '@/types/domain';

function renderTasksApp(initialRoute = '/tasks') {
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
      <MemoryRouter initialEntries={[initialRoute]}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Tasks and Task Details feature', () => {
  it('exposes all 11 official Backend states in the filter and filters tasks accurately', async () => {
    const user = userEvent.setup();
    renderTasksApp('/tasks');

    expect(await screen.findByText('TSK-042')).toBeInTheDocument();
    expect(screen.getByText('TSK-041')).toBeInTheDocument();

    const statusSelect = screen.getByLabelText('Filter by task state');
    for (const status of TASK_STATUSES) {
      expect(screen.getByRole('option', { name: status })).toBeInTheDocument();
    }

    await user.selectOptions(statusSelect, 'WAITING_APPROVAL');

    await waitFor(() => {
      expect(screen.queryByText('TSK-041')).not.toBeInTheDocument();
    });
    expect(screen.getByText('TSK-042')).toBeInTheDocument();
  });

  it('displays full Task Details sections and requires confirmation before approving a plan', async () => {
    const user = userEvent.setup();
    renderTasksApp('/tasks/TSK-042');

    const main = screen.getByRole('main');
    expect(
      await within(main).findByRole('heading', {
        name: /expose rest endpoints for task lifecycle and sse event stream/i,
        level: 1,
      }),
    ).toBeInTheDocument();

    // Key sections from section 7.4
    expect(within(main).getByText('Objective & Context')).toBeInTheDocument();
    expect(within(main).getByText('Execution Plan')).toBeInTheDocument();
    expect(within(main).getByText('Acceptance Criteria')).toBeInTheDocument();
    expect(within(main).getByText('Affected Files')).toBeInTheDocument();
    expect(within(main).getByText('docs/api/openapi.yaml')).toBeInTheDocument();
    expect(within(main).getByText('Approvals')).toBeInTheDocument();
    expect(within(main).getByText('History')).toBeInTheDocument();

    // Initiate approval -> must ask for explicit confirmation first
    await user.click(screen.getByRole('button', { name: /approve plan/i }));
    expect(screen.getByText('Approve task plan?')).toBeInTheDocument();

    await user.type(screen.getByLabelText(/audit note/i), 'Verified endpoints against OpenAPI plan');
    // Confirm inside Radix dialog
    const confirmButtons = screen.getAllByRole('button', { name: /^approve plan$/i });
    await user.click(confirmButtons[confirmButtons.length - 1]!);

    await waitFor(() => {
      expect(screen.queryByText('Approve task plan?')).not.toBeInTheDocument();
    });

    // Task state transitions to APPROVED and records the human audit note
    expect(screen.getByText('Verified endpoints against OpenAPI plan')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /approve plan/i })).not.toBeInTheDocument();
  });

  it('allows resuming a failed task when Backend advertises canResume', async () => {
    const user = userEvent.setup();
    renderTasksApp('/tasks/TSK-040');

    expect(
      await screen.findByRole('heading', {
        name: /validate ollama fallback behavior on model timeout/i,
        level: 1,
      }),
    ).toBeInTheDocument();

    // Critical issue highlighted
    expect(screen.getByText('CRITICAL')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /resume task/i }));
    expect(screen.getByText('Resume task?')).toBeInTheDocument();

    const confirmButtons = screen.getAllByRole('button', { name: /^resume task$/i });
    await user.click(confirmButtons[confirmButtons.length - 1]!);

    await waitFor(() => {
      expect(screen.queryByText('Resume task?')).not.toBeInTheDocument();
    });
    expect(screen.queryByRole('button', { name: /resume task/i })).not.toBeInTheDocument();
  });

  it('requires a rejection comment and transitions a WAITING_APPROVAL task back to PLANNING', async () => {
    const user = userEvent.setup();
    renderTasksApp('/tasks/TSK-042');

    expect(
      await screen.findByRole('button', { name: /reject plan/i }),
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /reject plan/i }));
    expect(screen.getByText('Reject task plan?')).toBeInTheDocument();

    // Submitting without comment must show validation error and keep dialog open
    const confirmButtons = screen.getAllByRole('button', { name: /^reject plan$/i });
    await user.click(confirmButtons[confirmButtons.length - 1]!);
    expect(
      screen.getByText(/comment explaining what should change is required/i),
    ).toBeInTheDocument();

    await user.type(
      screen.getByLabelText(/rejection comment/i),
      'Include SSE stream.reset recovery in step 3',
    );
    await user.click(confirmButtons[confirmButtons.length - 1]!);

    await waitFor(() => {
      expect(screen.queryByText('Reject task plan?')).not.toBeInTheDocument();
    });

    expect(screen.getByText('Include SSE stream.reset recovery in step 3')).toBeInTheDocument();
    expect(screen.getByText('REJECTED')).toBeInTheDocument();
  });

  it('creates a new task via POST /tasks dialog and renders persisted Agent Activity on Task Details', async () => {
    const user = userEvent.setup();
    renderTasksApp('/tasks');

    const main = screen.getByRole('main');
    await user.click(await within(main).findByRole('button', { name: /new task/i }));

    await user.type(
      screen.getByLabelText(/task request/i),
      'Document BM25 search index behavior',
    );
    await user.type(screen.getByLabelText(/local model/i), 'qwen2.5-coder:7b');
    await user.click(screen.getByRole('button', { name: /^create task$/i }));

    expect(
      await within(main).findByRole('heading', {
        name: /document bm25 search index behavior/i,
        level: 1,
      }),
    ).toBeInTheDocument();
    expect(within(main).getByText('model: qwen2.5-coder:7b')).toBeInTheDocument();
    expect(
      await within(main).findByRole('list', { name: /task agent activity log/i }),
    ).toBeInTheDocument();
  });
});
