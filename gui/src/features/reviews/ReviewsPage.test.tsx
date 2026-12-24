import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it, vi } from 'vitest';
import { AppProviders, handleRealtimeEvent } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { ApiError } from '@/services/api/errors';
import { createStubLiveClient } from '@/test/stubClient';
import type { TaskDetail, TaskReview, TaskSummary } from '@/types/domain';

const TASK_A = '11111111-1111-4111-8111-111111111111';
const TASK_B = '22222222-2222-4222-8222-222222222222';
const TASK_EMPTY = '33333333-3333-4333-8333-333333333333';

const TASKS: TaskSummary[] = [
  {
    id: TASK_A,
    projectId: 'proj-1',
    projectName: 'docgen-core',
    title: 'Harden login filter validation',
    model: 'qwen3:8b',
    status: 'COMPLETED',
    activeAgent: null,
    updatedAt: '2026-12-22T15:10:00Z',
  },
  {
    id: TASK_B,
    projectId: 'proj-1',
    projectName: 'docgen-core',
    title: 'Update architecture docs',
    model: 'qwen3:8b',
    status: 'COMPLETED',
    activeAgent: null,
    updatedAt: '2026-12-22T14:00:00Z',
  },
  {
    id: TASK_EMPTY,
    projectId: 'proj-1',
    projectName: 'docgen-core',
    title: 'Inspect repository metadata only',
    model: 'qwen3:8b',
    status: 'COMPLETED',
    activeAgent: null,
    updatedAt: '2026-12-22T13:00:00Z',
  },
];

function makeTaskDetail(summary: TaskSummary): TaskDetail {
  return {
    ...summary,
    objective: summary.title,
    context: 'Managed by DocGen.',
    createdAt: summary.updatedAt,
    plan: null,
    acceptanceCriteria: [],
    steps: [],
    involvedAgents: ['Orchestrator', 'Reviewer'],
    affectedFiles: [],
    results: [],
    issues: [],
    approvals: [],
    history: [],
    allowedActions: { canApprove: false, canReject: false, canCancel: false, canResume: false },
  };
}

const REVIEW_TASK_A_1: TaskReview = {
  id: 'rev-a-1',
  taskId: TASK_A,
  executionId: 'exec-a-1',
  number: 1,
  requested: false,
  model: 'qwen3:8b',
  state: 'DONE',
  verdict: 'CHANGES_REQUESTED',
  summary: 'Filter works for valid tokens but throws 500 on malformed header.',
  findings: [
    {
      source: 'MODEL',
      category: 'SECURITY',
      severity: 'HIGH',
      path: 'src/LoginFilter.java',
      message: 'Malformed token throws uncaught exception before 401 refusal.',
      suggestion: 'Catch parse exceptions and treat unreadable tokens as invalid.',
    },
    {
      source: 'DOCGEN',
      category: 'TESTS',
      severity: 'LOW',
      path: null,
      message: '[DocGen] Code changed and no verification ran on current files on disk.',
      suggestion: null,
    },
  ],
  failure: null,
  startedAt: '2026-12-22T15:06:09Z',
  finishedAt: '2026-12-22T15:06:58Z',
};

const REVIEW_TASK_B_1: TaskReview = {
  id: 'rev-b-1',
  taskId: TASK_B,
  executionId: 'exec-b-1',
  number: 1,
  requested: false,
  model: 'qwen3:8b',
  state: 'DONE',
  verdict: 'APPROVED',
  summary: 'Documentation matches implementation with no serious findings.',
  findings: [
    {
      source: 'DOCGEN',
      category: 'TESTS',
      severity: 'LOW',
      path: null,
      message: '[DocGen] Only documentation files changed.',
      suggestion: null,
    },
  ],
  failure: null,
  startedAt: '2026-12-22T13:55:00Z',
  finishedAt: '2026-12-22T13:56:00Z',
};

const REVIEW_FAILED: TaskReview = {
  id: 'rev-a-2-failed',
  taskId: TASK_A,
  executionId: 'exec-a-1',
  number: 2,
  requested: true,
  model: 'qwen3:8b',
  state: 'FAILED',
  verdict: null,
  summary: null,
  findings: [
    {
      source: 'DOCGEN',
      category: 'TESTS',
      severity: 'LOW',
      path: null,
      message: '[DocGen] Verification results are outdated for current files on disk.',
      suggestion: null,
    },
  ],
  failure: {
    code: 'ENGINE_UNAVAILABLE',
    message: 'Python AI engine could not be reached.',
  },
  startedAt: '2026-12-22T15:11:00Z',
  finishedAt: '2026-12-22T15:11:05Z',
};

function renderReviewsApp(
  client: ReturnType<typeof createStubLiveClient>,
  initialRoute = '/reviews',
) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  const utils = render(
    <AppProviders apiClient={client} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={[initialRoute]}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );

  return { ...utils, queryClient };
}

describe('Reviews feature — OpenAPI 0.7.0-draft task-scoped reviews (P2-01)', () => {
  it('1-4. lists reviews per task, separates identical review #1 across different tasks, and renders empty state explicitly', async () => {
    const user = userEvent.setup();
    const listTaskReviews = vi.fn((taskId: string) => {
      if (taskId === TASK_A) return Promise.resolve({ data: [REVIEW_TASK_A_1], source: 'live' as const });
      if (taskId === TASK_B) return Promise.resolve({ data: [REVIEW_TASK_B_1], source: 'live' as const });
      return Promise.resolve({ data: [], source: 'live' as const });
    });
    const getTaskReview = vi.fn((taskId: string, num: number) => {
      if (taskId === TASK_A && num === 1) return Promise.resolve({ data: REVIEW_TASK_A_1, source: 'live' as const });
      if (taskId === TASK_B && num === 1) return Promise.resolve({ data: REVIEW_TASK_B_1, source: 'live' as const });
      return Promise.reject(new ApiError({ kind: 'NOT_FOUND', status: 404, message: 'Not found' }));
    });
    const getTask = vi.fn((taskId: string) => {
      const found = TASKS.find((t) => t.id === taskId) ?? TASKS[0]!;
      return Promise.resolve({ data: makeTaskDetail(found), source: 'live' as const });
    });

    const client = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTasks: vi.fn().mockResolvedValue({ data: TASKS, source: 'live' }),
      listTaskReviews,
      getTaskReview,
      getTask,
    });

    renderReviewsApp(client, '/reviews');

    const main = screen.getByRole('main');
    // Defaults to first task (TASK_A) and fetches GET /tasks/{TASK_A}/reviews
    expect(
      await within(main).findByText(/Filter works for valid tokens but throws 500/i),
    ).toBeInTheDocument();
    expect(listTaskReviews).toHaveBeenCalledWith(TASK_A, expect.anything());

    // Switch to TASK_B (also has Review #1, completely distinct content)
    await user.click(within(main).getByRole('button', { name: new RegExp(TASK_B) }));
    expect(
      await within(main).findByText(/Documentation matches implementation with no serious findings/i),
    ).toBeInTheDocument();
    expect(listTaskReviews).toHaveBeenCalledWith(TASK_B, expect.anything());

    // Switch to TASK_EMPTY (zero reviews -> explicit empty state)
    await user.click(within(main).getByRole('button', { name: new RegExp(TASK_EMPTY) }));
    expect(
      await within(main).findByText(/No reviews recorded for this task/i),
    ).toBeInTheDocument();

    // Open TASK_B Review #1 detail via composite route /tasks/{TASK_B}/reviews/1
    await user.click(within(main).getByRole('button', { name: new RegExp(TASK_B) }));
    const linkB1 = await within(main).findByRole('link', { name: new RegExp(`${TASK_B} · Review #1`) });
    await user.click(linkB1);

    expect(await within(main).findByRole('heading', { name: /Review #1/i, level: 1 })).toBeInTheDocument();
    expect(
      await within(main).findByText(/Documentation matches implementation with no serious findings/i),
    ).toBeInTheDocument();
    expect(getTaskReview).toHaveBeenCalledWith(TASK_B, 1, expect.anything());
  });

  it('5. renders APPROVED review with Backend verdict and explicit non-guarantee caveat', async () => {
    const client = createStubLiveClient({
      getTaskReview: vi.fn().mockResolvedValue({ data: REVIEW_TASK_B_1, source: 'live' }),
      getTask: vi.fn().mockResolvedValue({ data: makeTaskDetail(TASKS[1]!), source: 'live' }),
    });

    renderReviewsApp(client, `/tasks/${TASK_B}/reviews/1`);

    const main = screen.getByRole('main');
    expect(await within(main).findAllByText('APPROVED')).not.toHaveLength(0);
    expect(
      within(main).getByText(/not that the changes are guaranteed bug-free or that current files on disk still match/i),
    ).toBeInTheDocument();
  });

  it('6. renders CHANGES_REQUESTED review distinguishing MODEL vs DOCGEN findings and plain-text paths', async () => {
    const client = createStubLiveClient({
      getTaskReview: vi.fn().mockResolvedValue({ data: REVIEW_TASK_A_1, source: 'live' }),
      getTask: vi.fn().mockResolvedValue({ data: makeTaskDetail(TASKS[0]!), source: 'live' }),
    });

    renderReviewsApp(client, `/tasks/${TASK_A}/reviews/1`);

    const main = screen.getByRole('main');
    expect(await within(main).findAllByText('CHANGES_REQUESTED')).not.toHaveLength(0);

    const findingsList = within(main).getByRole('list', { name: /review findings/i });
    const items = within(findingsList).getAllByRole('listitem');
    expect(items).toHaveLength(2);

    // Preserves Backend order and distinguishes MODEL vs DOCGEN
    expect(items[0]).toHaveAttribute('data-finding-source', 'MODEL');
    expect(items[0]).toHaveAttribute('data-finding-severity', 'HIGH');
    expect(items[0]).toHaveAttribute('data-finding-category', 'SECURITY');
    expect(items[0]).toHaveTextContent(/Model Finding \(MODEL\)/i);
    expect(items[0]).toHaveTextContent('File: src/LoginFilter.java');
    // File path from model must NEVER be rendered as an anchor link
    expect(within(items[0]!).queryByRole('link')).not.toBeInTheDocument();
    expect(items[0]).toHaveTextContent(/Catch parse exceptions/i);

    expect(items[1]).toHaveAttribute('data-finding-source', 'DOCGEN');
    expect(items[1]).toHaveAttribute('data-finding-severity', 'LOW');
    expect(items[1]).toHaveTextContent(/DocGen Rule \(DOCGEN\)/i);
  });

  it('7. renders FAILED review as "Not reviewed" with failure details (never APPROVED) while preserving DOCGEN findings', async () => {
    const client = createStubLiveClient({
      getTaskReview: vi.fn().mockResolvedValue({ data: REVIEW_FAILED, source: 'live' }),
      getTask: vi.fn().mockResolvedValue({ data: makeTaskDetail(TASKS[0]!), source: 'live' }),
    });

    renderReviewsApp(client, `/tasks/${TASK_A}/reviews/2`);

    const main = screen.getByRole('main');
    expect(await within(main).findByText(/Not reviewed — Review #2 failed/i)).toBeInTheDocument();
    expect(within(main).getByText(/NOT REVIEWED · FAILED/i)).toBeInTheDocument();
    expect(within(main).getByText(/\[ENGINE_UNAVAILABLE\]/)).toBeInTheDocument();
    expect(within(main).getByText(/Python AI engine could not be reached/i)).toBeInTheDocument();
    expect(within(main).queryByText(/^APPROVED$/)).not.toBeInTheDocument();
    expect(
      within(main).getByText(/Verification results are outdated for current files on disk/i),
    ).toBeInTheDocument();
  });

  it('8-9. requests a new review via POST /tasks/{id}/reviews and surfaces 409 conflicts without mock fallback', async () => {
    const user = userEvent.setup();
    const requestTaskReview = vi
      .fn()
      .mockRejectedValueOnce(
        new ApiError({
          kind: 'CONFLICT',
          status: 409,
          code: 'MODEL_NOT_CHOSEN',
          message: 'No model selected for this task or workspace settings.',
        }),
      )
      .mockResolvedValueOnce({
        data: {
          ...REVIEW_TASK_A_1,
          id: 'rev-a-3',
          number: 3,
          requested: true,
          state: 'RUNNING',
          verdict: null,
          summary: null,
          findings: [],
          finishedAt: null,
        },
        source: 'live',
      });

    const client = createStubLiveClient({
      listProjects: vi.fn().mockResolvedValue({ data: [], source: 'live' }),
      listTasks: vi.fn().mockResolvedValue({ data: [TASKS[0]!], source: 'live' }),
      listTaskReviews: vi.fn().mockResolvedValue({ data: [REVIEW_TASK_A_1], source: 'live' }),
      requestTaskReview,
    });

    renderReviewsApp(client, `/reviews?taskId=${TASK_A}`);

    const main = screen.getByRole('main');
    const requestBtn = await within(main).findByRole('button', { name: /request new review/i });

    // First attempt returns 409 MODEL_NOT_CHOSEN -> displays error explicitly
    await user.click(requestBtn);
    expect(await within(main).findByText(/Could not request new review/i)).toBeInTheDocument();
    expect(
      within(main).getByText(/No model selected for this task or workspace settings/i),
    ).toBeInTheDocument();

    // Second attempt succeeds -> calls POST /tasks/{TASK_A}/reviews
    await user.click(requestBtn);
    await waitFor(() => {
      expect(requestTaskReview).toHaveBeenCalledTimes(2);
    });
    expect(requestTaskReview).toHaveBeenCalledWith(TASK_A);
  });

  it('10. updates a RUNNING review detail view automatically when review.finished SSE event arrives', async () => {
    const runningReview: TaskReview = {
      ...REVIEW_TASK_B_1,
      number: 2,
      requested: true,
      state: 'RUNNING',
      verdict: null,
      summary: null,
      findings: [],
      finishedAt: null,
    };
    const finishedReview: TaskReview = {
      ...REVIEW_TASK_B_1,
      number: 2,
      requested: true,
      state: 'DONE',
      verdict: 'APPROVED',
      summary: 'Re-review after manual edit passed with no serious findings.',
    };

    const getTaskReview = vi
      .fn()
      .mockResolvedValueOnce({ data: runningReview, source: 'live' })
      .mockResolvedValue({ data: finishedReview, source: 'live' });

    const client = createStubLiveClient({
      getTaskReview,
      getTask: vi.fn().mockResolvedValue({ data: makeTaskDetail(TASKS[1]!), source: 'live' }),
    });

    const { queryClient } = renderReviewsApp(client, `/tasks/${TASK_B}/reviews/2`);

    const main = screen.getByRole('main');
    expect(await within(main).findByText(/Review #2 is currently running/i)).toBeInTheDocument();

    // Simulate Backend SSE `review.finished` event for (TASK_B, review: 2)
    handleRealtimeEvent(queryClient, {
      id: '0000000000000099',
      type: 'review.finished',
      timestamp: '2026-12-22T15:20:00Z',
      taskId: TASK_B,
      executionId: 'exec-b-1',
      payload: { review: 2, state: 'DONE', verdict: 'APPROVED', findings: 1 },
    });

    expect(
      await within(main).findByText(/Re-review after manual edit passed with no serious findings/i),
    ).toBeInTheDocument();
    expect(within(main).getAllByText('APPROVED').length).toBeGreaterThanOrEqual(1);
  });
});
