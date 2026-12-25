import { expect, test } from '@playwright/test';

const LIVE_ORIGIN = 'http://127.0.0.1:4175';

const PROJECT_ID = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';
const TASK_ID = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';

test.describe('DocGen GUI strict live production bundle (OpenAPI 0.5.0-draft)', () => {
  test('never simulates data in production live mode and shows BackendUnavailableState when API is unreachable', async ({
    page,
  }) => {
    await page.route('**/api/v1/**', (route) => route.abort('connectionrefused'));

    await page.goto(`${LIVE_ORIGIN}/overview`);

    // Production builds must never show Demo Mode banner
    await expect(page.getByRole('status', { name: 'Demonstration mode active' })).toHaveCount(0);
    await expect(page.getByText('Local DocGen Backend Unavailable')).toBeVisible();
    await expect(page.getByRole('button', { name: /reconnect/i })).toBeVisible();
  });

  test('exchanges #code=... for HttpOnly session cookie, strips hash, renders 0.5.0-draft Overview, and handles live SSE + End session', async ({
    page,
  }) => {
    let taskState: 'WAITING_APPROVAL' | 'APPROVED' = 'WAITING_APPROVAL';
    let sessionPostedCode: string | null = null;
    let sessionDeleted = false;

    await page.route('**/api/v1/session', async (route) => {
      const method = route.request().method();
      if (method === 'POST') {
        const body = route.request().postDataJSON() as { code?: string };
        sessionPostedCode = body.code ?? null;
        await route.fulfill({ status: 204 });
        return;
      }
      if (method === 'DELETE') {
        sessionDeleted = true;
        await route.fulfill({ status: 204 });
        return;
      }
      await route.continue();
    });

    await page.route('**/api/v1/system/status', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          overall: 'UP',
          components: [
            { name: 'database', state: 'UP', detail: null },
            { name: 'keyVault', state: 'UP', detail: null },
            { name: 'engine', state: 'DISABLED', detail: 'No Python engine packaged' },
            { name: 'modelProvider', state: 'UP', detail: null },
            { name: 'memory', state: 'DISABLED', detail: 'Using operational H2 only' },
          ],
          projects: 1,
          activeTasks: 1,
          checkedAt: '2026-12-22T14:03:22Z',
        }),
      });
    });

    await page.route('**/api/v1/system/version', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          application: '0.5.0',
          apiContract: '0.5.0-draft',
          engineContract: '1',
        }),
      });
    });

    await page.route('**/api/v1/memory', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          vault: null,
          notes: { active: 2, proposed: 0, internal: 2, vault: 0, folders: 0 },
        }),
      });
    });

    await page.route('**/api/v1/projects', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          items: [
            {
              id: PROJECT_ID,
              name: 'docgen',
              repositoryPath: '/home/ana/code/docgen',
              repositoryWriteAllowed: false,
              createdAt: '2026-12-18T10:15:00Z',
              updatedAt: '2026-12-18T10:15:00Z',
            },
          ],
          nextCursor: null,
        }),
      });
    });

    await page.route('**/api/v1/tasks*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          items: [
            {
              id: TASK_ID,
              projectId: PROJECT_ID,
              request: 'Implement JWT authentication',
              model: 'qwen2.5-coder:7b',
              state: taskState,
              pendingApproval:
                taskState === 'WAITING_APPROVAL'
                  ? { kind: 'PLAN', version: 2, requestedAt: '2026-12-19T14:10:41Z' }
                  : null,
              progress: { completedSteps: 0, totalSteps: 5, currentStep: null },
              failure: null,
              createdAt: '2026-12-19T14:09:02Z',
              updatedAt: '2026-12-19T14:10:41Z',
            },
          ],
          nextCursor: null,
        }),
      });
    });

    // OpenAPI 0.5.0-draft (Backend B7.1): GET /agents returns orchestrator and planner
    await page.route('**/api/v1/agents', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([
          {
            id: 'orchestrator',
            name: 'Orchestrator',
            description: 'Coordinates task phases across specialized agents.',
            capabilities: ['COORDINATE_TASKS'],
            status: 'IDLE',
            currentTaskId: null,
          },
          {
            id: 'planner',
            name: 'Planner',
            description: 'Turns a request into a plan with steps, risks and acceptance criteria.',
            capabilities: ['PROPOSE_PLAN', 'READ_FILES', 'SEARCH_CODE', 'SEARCH_MEMORY'],
            status: 'IDLE',
            currentTaskId: null,
          },
        ]),
      });
    });

    // Deliver a real named OpenAPI 0.5.0-draft SSE event (16-digit decimal ID + actor field)
    let sseServed = false;
    await page.route('**/api/v1/events*', async (route) => {
      if (!sseServed) {
        sseServed = true;
        taskState = 'APPROVED';
        const payload = JSON.stringify({
          id: '0000000000000042',
          type: 'task.state_changed',
          timestamp: '2026-12-21T04:11:00.512304Z',
          taskId: TASK_ID,
          executionId: null,
          payload: {
            from: 'WAITING_APPROVAL',
            to: 'APPROVED',
            reason: 'Approved via CLI',
            actor: 'USER',
          },
        });
        await route.fulfill({
          status: 200,
          headers: {
            'Content-Type': 'text/event-stream',
            'Cache-Control': 'no-cache',
          },
          body: `id: 0000000000000042\nevent: task.state_changed\ndata: ${payload}\n\n`,
        });
        return;
      }
      await route.fulfill({
        status: 200,
        headers: { 'Content-Type': 'text/event-stream' },
        body: ': keep-alive\n\n',
      });
    });

    // Open GUI with one-time launch code fragment (exact `docgen ui` flow)
    await page.goto(`${LIVE_ORIGIN}/#code=8fQk2pX0bJt3Zr9wLmVn4A`);

    await expect(page.getByRole('heading', { name: 'Overview', level: 1 })).toBeVisible();
    await expect(page.getByRole('main')).toContainText('Implement JWT authentication');
    await expect(page.getByRole('main')).toContainText('APPROVED');
    await expect(page.getByRole('main')).toContainText('Orchestrator');
    await expect(page.getByRole('main')).toContainText('Planner');
    await expect(page.getByRole('main')).toContainText('2 entries');

    // Launch code must be exchanged once, stripped from URL, and absent from browser storage
    expect(sessionPostedCode).toBe('8fQk2pX0bJt3Zr9wLmVn4A');
    expect(new URL(page.url()).hash).toBe('');
    const storageCounts = await page.evaluate(() => ({
      local: window.localStorage.length,
      session: window.sessionStorage.length,
    }));
    expect(storageCounts).toEqual({ local: 0, session: 0 });

    // Confirm no Demo Mode banner appears in production live build
    await expect(page.getByRole('status', { name: 'Demonstration mode active' })).toHaveCount(0);

    // End session via DELETE /api/v1/session
    await page.getByRole('button', { name: /end session/i }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByText('End local GUI session?')).toBeVisible();
    await dialog.getByRole('button', { name: /^end session$/i }).click();

    await expect(page.getByText('Local Session Ended')).toBeVisible();
    expect(sessionDeleted).toBe(true);
  });

  test('prompts `docgen ui` without password form when launch code fails with 401 UNAUTHENTICATED', async ({
    page,
  }) => {
    await page.route('**/api/v1/session', async (route) => {
      await route.fulfill({
        status: 401,
        contentType: 'application/problem+json',
        body: JSON.stringify({
          type: 'https://docgen.local/problems/unauthenticated',
          title: 'Unauthenticated',
          status: 401,
          detail: 'Launch code expired after 60 seconds.',
          code: 'UNAUTHENTICATED',
          traceId: 'trace-e2e-401',
        }),
      });
    });

    await page.goto(`${LIVE_ORIGIN}/#code=expiredLaunchCode1234`);

    await expect(page.getByText('Launch Code Rejected or Expired')).toBeVisible();
    await expect(page.getByText('docgen ui')).toBeVisible();
    await expect(page.getByText(/trace-e2e-401/)).toBeVisible();
    await expect(page.locator('input[type="password"]')).toHaveCount(0);
  });

  test('renders 0.7.0-draft OPERATION (CORRECTION) approval with exact payload and task-scoped Review report in production bundle', async ({
    page,
  }) => {
    const projectId = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';
    const taskId = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';
    const executionId = '5a1d7c3e-8b2f-4e6a-9c0d-1f2e3d4c5b6a';
    let approveBody: unknown = null;
    let taskApproved = false;

    await page.route('**/api/v1/events**', async (route) => {
      await route.fulfill({
        status: 200,
        headers: { 'Content-Type': 'text/event-stream; charset=utf-8' },
        body: ': keep-alive\n\n',
      });
    });

    await page.route(`**/api/v1/tasks/${taskId}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: taskId,
          projectId,
          request: 'Harden login filter',
          model: 'qwen3:8b',
          state: taskApproved ? 'EXECUTING' : 'WAITING_APPROVAL',
          pendingApproval: taskApproved
            ? null
            : { kind: 'OPERATION', version: 3, requestedAt: '2026-12-22T15:07:31Z' },
          progress: { completedSteps: 1, totalSteps: 2, currentStep: 'Verification correction' },
          failure: null,
          createdAt: '2026-12-22T15:00:00Z',
          updatedAt: '2026-12-22T15:07:31Z',
        }),
      });
    });

    await page.route(`**/api/v1/tasks/${taskId}/plan`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          taskId,
          version: 1,
          summary: 'Add token expiry filter',
          steps: [{ index: 1, title: 'Add filter', description: 'Validate exp claim', files: ['src/App.java'] }],
          risks: [],
          acceptanceCriteria: ['Expired tokens return 401'],
          createdAt: '2026-12-22T15:01:00Z',
        }),
      });
    });

    await page.route(`**/api/v1/tasks/${taskId}/transitions`, async (route) => {
      await route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });
    });

    await page.route(`**/api/v1/tasks/${taskId}/executions`, async (route) => {
      await route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });
    });

    await page.route(`**/api/v1/tasks/${taskId}/activity**`, async (route) => {
      await route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });
    });

    await page.route(`**/api/v1/tasks/${taskId}/operations`, async (route) => {
      await route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });
    });

    await page.route(`**/api/v1/tasks/${taskId}/operations/3`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: 'op-3',
          taskId,
          executionId,
          number: 3,
          stepIndex: null,
          kind: 'CORRECTION',
          status: 'WAITING_APPROVAL',
          summary: 'Add expiry to test tokens',
          warnings: [],
          files: [],
          command: null,
          correction: {
            source: 'VERIFICATION',
            cause: 'Test tokens omit exp claim.',
            title: 'Add expiry to test tokens',
            description: 'Update LoginTest fixtures instead of weakening filter.',
            files: ['src/test/LoginTest.java'],
          },
          comment: null,
          createdAt: '2026-12-22T15:07:31Z',
          decidedAt: null,
          finishedAt: null,
          diffs: [],
          output: null,
          outputCut: false,
        }),
      });
    });

    await page.route(`**/api/v1/tasks/${taskId}/approve`, async (route) => {
      approveBody = JSON.parse(route.request().postData() ?? 'null');
      taskApproved = true;
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: taskId,
          projectId,
          request: 'Harden login filter',
          model: 'qwen3:8b',
          state: 'EXECUTING',
          pendingApproval: null,
          progress: { completedSteps: 1, totalSteps: 2, currentStep: 'Add expiry to test tokens' },
          failure: null,
          createdAt: '2026-12-22T15:00:00Z',
          updatedAt: '2026-12-22T15:08:00Z',
        }),
      });
    });

    const reviewPayload = {
      id: 'rev-1',
      taskId,
      executionId,
      number: 1,
      requested: false,
      model: 'qwen3:8b',
      state: 'DONE',
      verdict: 'CHANGES_REQUESTED',
      summary: 'Malformed tokens return 500 instead of 401.',
      findings: [
        {
          source: 'MODEL',
          category: 'SECURITY',
          severity: 'HIGH',
          path: 'src/LoginFilter.java',
          message: 'Malformed token throws uncaught exception.',
          suggestion: 'Return 401 on parse failure.',
        },
        {
          source: 'DOCGEN',
          category: 'TESTS',
          severity: 'LOW',
          path: null,
          message: '[DocGen] Code changed and no test ran on current disk files.',
          suggestion: null,
        },
      ],
      failure: null,
      startedAt: '2026-12-22T15:06:09Z',
      finishedAt: '2026-12-22T15:06:58Z',
    };

    await page.route(`**/api/v1/tasks/${taskId}/reviews`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([reviewPayload]),
      });
    });

    await page.route(`**/api/v1/tasks/${taskId}/reviews/1`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(reviewPayload),
      });
    });

    await page.goto(`${LIVE_ORIGIN}/tasks/${taskId}`);

    await expect(page.getByText(/Pending Correction Step Approval — Operation #3/i)).toBeVisible();
    await expect(page.getByRole('button', { name: /approve plan/i })).toHaveCount(0);
    await expect(page.getByText('Test tokens omit exp claim.')).toBeVisible();

    await page.getByRole('button', { name: /^approve correction$/i }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog.getByText(/Approve correction step \(Operation #3\)\?/i)).toBeVisible();
    await dialog.getByRole('button', { name: /^approve correction$/i }).click();
    await expect(dialog).toBeHidden();
    expect(approveBody).toEqual({ kind: 'OPERATION', version: 3 });

    // Open task-scoped Review #1 report from Task Details
    await page.getByRole('link', { name: /open report/i }).click();
    await expect(page).toHaveURL(new RegExp(`/tasks/${taskId}/reviews/1$`));
    await expect(page.getByText('Model Finding (MODEL)')).toBeVisible();
    await expect(page.getByText('DocGen Rule (DOCGEN)')).toBeVisible();
  });

  test('loads Executions via per-task /tasks/{id}/executions (never legacy /api/v1/executions), read-only project commands, and AI analyses in production bundle', async ({
    page,
  }) => {
    const executionId = 'e2222222-3333-4444-8555-666677778888';
    const analysisId = 'a2222222-3333-4444-8555-666677778888';
    let legacyExecutionsCalled = false;

    await page.route('**/api/v1/events**', async (route) => {
      await route.fulfill({
        status: 200,
        headers: { 'Content-Type': 'text/event-stream; charset=utf-8' },
        body: ': keep-alive\n\n',
      });
    });

    await page.route('**/api/v1/executions', async (route) => {
      legacyExecutionsCalled = true;
      await route.fulfill({ status: 404, body: '{}' });
    });

    await page.route('**/api/v1/projects', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          items: [
            {
              id: PROJECT_ID,
              name: 'docgen',
              repositoryPath: '/home/ana/code/docgen',
              repositoryWriteAllowed: false,
              createdAt: '2026-12-18T10:15:00Z',
              updatedAt: '2026-12-18T10:15:00Z',
            },
          ],
          nextCursor: null,
        }),
      });
    });

    await page.route(`**/api/v1/projects/${PROJECT_ID}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          id: PROJECT_ID,
          name: 'docgen',
          repositoryPath: '/home/ana/code/docgen',
          repositoryWriteAllowed: false,
          createdAt: '2026-12-18T10:15:00Z',
          updatedAt: '2026-12-18T10:15:00Z',
        }),
      });
    });

    await page.route(`**/api/v1/projects/${PROJECT_ID}/inspection`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          projectId: PROJECT_ID,
          repositoryStatus: 'AVAILABLE',
          includedFiles: 25,
          includedBytes: 128000,
          truncated: false,
          excluded: { total: 1, byReason: { SENSITIVE_FILE: 1 } },
          extensions: [{ extension: 'java', files: 20 }],
          inspectedAt: '2026-12-24T12:00:00Z',
        }),
      });
    });

    await page.route(`**/api/v1/projects/${PROJECT_ID}/commands`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          enabled: true,
          commands: [
            {
              name: 'test',
              line: ['./mvnw', '-q', 'test'],
              timeoutSeconds: 300,
              verification: true,
              preapproved: true,
              createdAt: '2026-12-20T10:00:00Z',
              updatedAt: '2026-12-24T12:00:00Z',
            },
          ],
        }),
      });
    });

    await page.route('**/api/v1/system/status', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          overall: 'UP',
          components: [{ name: 'database', state: 'UP', detail: null }],
          projects: 1,
          activeTasks: 0,
          checkedAt: '2026-12-24T12:00:00Z',
        }),
      });
    });

    await page.route('**/api/v1/system/version', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          application: '0.7.0',
          apiContract: '0.7.0-draft',
          engineContract: '1',
        }),
      });
    });

    await page.route(`**/api/v1/projects/${PROJECT_ID}/architecture**`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          projectId: PROJECT_ID,
          generatedAt: '2026-12-24T12:00:00Z',
          stale: false,
          truncated: false,
          files: 25,
          bytes: 128000,
          languages: [{ name: 'Java', files: 20, bytes: 100000 }],
          technologies: [{ name: 'Java', evidence: ['pom.xml'] }],
          modules: [],
          entryPoints: [],
          documentation: [],
          analysis: null,
        }),
      });
    });

    const completedAnalysis = {
      id: analysisId,
      projectId: PROJECT_ID,
      model: 'qwen3:8b',
      state: 'SUCCEEDED',
      progress: null,
      failure: null,
      createdAt: '2026-12-24T12:00:00Z',
      startedAt: '2026-12-24T12:00:01Z',
      finishedAt: '2026-12-24T12:00:45Z',
      report: {
        id: 'rep-e2e-1',
        projectId: PROJECT_ID,
        operationId: 'op-an-e2e-1',
        createdAt: '2026-12-24T12:00:45Z',
        model: 'qwen3:8b',
        promptVersion: '2',
        narrative: {
          summary: 'Clean modular DocGen architecture.',
          architecture: 'Local HTTP/SSE backend with strict privacy boundaries.',
          components: [],
          observations: [],
        },
        facts: { languages: [], manifests: [], technologies: [] },
        analyzedFiles: ['pom.xml'],
        chunks: 1,
        context: {
          included: [{ path: 'pom.xml', bytes: 1400, redactions: 0 }],
          excluded: [
            { path: '.env', reason: 'SENSITIVE_FILE' },
            ...Array.from({ length: 13 }, (_, idx) => ({
              path: `secrets/token-${idx + 2}.key`,
              reason: 'SENSITIVE_FILE',
            })),
          ],
          bytes: 1400,
          truncated: false,
          redactions: 1,
        },
      },
    };

    await page.route(`**/api/v1/projects/${PROJECT_ID}/analyses`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([{ ...completedAnalysis, report: null }]),
      });
    });

    await page.route(`**/api/v1/projects/${PROJECT_ID}/analyses/${analysisId}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(completedAnalysis),
      });
    });

    const taskItem = {
      id: TASK_ID,
      projectId: PROJECT_ID,
      request: 'Implement JWT authentication',
      model: 'qwen3:8b',
      state: 'COMPLETED',
      pendingApproval: null,
      progress: { completedSteps: 1, totalSteps: 1, currentStep: null },
      failure: null,
      createdAt: '2026-12-24T11:50:00Z',
      updatedAt: '2026-12-24T12:05:00Z',
    };

    const executionPayload = {
      id: executionId,
      taskId: TASK_ID,
      number: 1,
      planVersion: 2,
      state: 'SUCCEEDED',
      startedAt: '2026-12-24T12:00:00Z',
      finishedAt: '2026-12-24T12:02:00Z',
      steps: [
        {
          index: 1,
          origin: 'DOCUMENTATION',
          title: 'Update auth docs',
          description: null,
          files: ['docs/auth.md'],
          state: 'SUCCEEDED',
          startedAt: '2026-12-24T12:00:01Z',
          finishedAt: '2026-12-24T12:02:00Z',
          summary: 'Documented auth headers',
        },
      ],
    };

    await page.route('**/api/v1/tasks', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ items: [taskItem], nextCursor: null }),
      });
    });

    await page.route(`**/api/v1/tasks/${TASK_ID}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(taskItem),
      });
    });

    await page.route(`**/api/v1/tasks/${TASK_ID}/executions`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([executionPayload]),
      });
    });

    await page.route(`**/api/v1/executions/${executionId}`, async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(executionPayload),
      });
    });

    await page.route(`**/api/v1/executions/${executionId}/log**`, async (route) => {
      const url = new URL(route.request().url());
      const after = Number(url.searchParams.get('after') ?? '0');
      const lines =
        after >= 1
          ? [
              {
                sequence: 2,
                level: 'INFO',
                message: 'Cursor-fetched newer log line',
                at: '2026-12-24T12:01:55Z',
              },
            ]
          : [
              {
                sequence: 1,
                level: 'INFO',
                message: 'Initial execution log line',
                at: '2026-12-24T12:00:01Z',
              },
            ];
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify(lines),
      });
    });

    // 1. Executions list & detail
    await page.goto(`${LIVE_ORIGIN}/executions`);
    await expect(page.getByText('Run #1', { exact: true })).toBeVisible();
    await expect(page.getByText('Plan v2', { exact: true })).toBeVisible();
    expect(legacyExecutionsCalled).toBe(false);

    await page.getByRole('link', { name: executionId }).click();
    await expect(page.getByText('DOCUMENTATION', { exact: true })).toBeVisible();
    await expect(page.getByText('docs/auth.md', { exact: true })).toBeVisible();
    await expect(page.getByText('Initial execution log line')).toBeVisible();

    await page.getByRole('button', { name: /fetch newer logs/i }).click();
    await expect(page.getByText('Cursor-fetched newer log line')).toBeVisible();

    // 2. Project read-only declared commands
    await page.goto(`${LIVE_ORIGIN}/projects/${PROJECT_ID}`);
    await expect(page.getByText('Declared Commands (Read-Only)')).toBeVisible();
    await expect(page.getByText('./mvnw -q test')).toBeVisible();
    await expect(page.getByText('403 TOKEN_REQUIRED')).toBeVisible();

    // 3. Architecture AI Analyses + complete Context & Privacy Audit (P3-01)
    await page.goto(`${LIVE_ORIGIN}/architecture`);
    await expect(page.getByText('Model Context & Privacy Audit')).toBeVisible();
    await expect(page.getByText('.env (SENSITIVE_FILE)')).toBeVisible();
    await expect(page.getByText('1 redaction(s)')).toBeVisible();
    await expect(page.getByText(/showing 12 of 14 excluded files/i)).toBeVisible();
    await page.getByRole('button', { name: /show all 14 excluded files/i }).click();
    await expect(page.getByText('secrets/token-14.key (SENSITIVE_FILE)')).toBeVisible();
    await page.getByRole('button', { name: /included files sent to model \(1\)/i }).click();
    await expect(page.getByRole('list', { name: /included files sent to model/i }).getByText('pom.xml')).toBeVisible();
  });
});
