import { describe, expect, it, vi } from 'vitest';
import { createDocGenClient } from './docgenClient';
import {
  deriveTaskAllowedActions,
  normalizeOpenApiSystemStatus,
} from './openapiAdapters';

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

/**
 * Contract tests using verbatim examples from docs/api/openapi.yaml (0.1.1-draft)
 * and rules from docs/api/CHANGELOG.md + docs/api/frontend-integration.md.
 */
describe('OpenAPI 0.1.1-draft contract compliance', () => {
  it('treats DISABLED components (engine/memory) as non-failures per CHANGELOG 0.1.1-draft', () => {
    const health = normalizeOpenApiSystemStatus(
      {
        overall: 'UP',
        components: [
          { name: 'database', state: 'UP', detail: null },
          { name: 'keyVault', state: 'UP', detail: null },
          { name: 'engine', state: 'DISABLED', detail: 'No Python engine packaged' },
          { name: 'modelProvider', state: 'UP', detail: null },
          { name: 'memory', state: 'DISABLED', detail: 'No vault connected; using H2.' },
        ],
        projects: 2,
        activeTasks: 0,
        checkedAt: '2026-12-19T14:03:22Z',
      },
      { application: '0.2.0', apiContract: '0.1.1-draft', engineContract: '1.4' },
    );

    expect(health.status).toBe('UP');
    expect(health.backendVersion).toBe('0.2.0');
    expect(health.memory.operationalH2.status).toBe('HEALTHY');
    expect(health.memory.obsidianVault.connected).toBe(false);
    expect(health.memory.obsidianVault.indexStatus).toBe('DISCONNECTED');
  });

  it('derives Task allowedActions strictly according to frontend-integration.md §6', () => {
    expect(deriveTaskAllowedActions('WAITING_APPROVAL')).toEqual({
      canApprove: true,
      canReject: true,
      canCancel: true,
      canResume: false,
    });
    expect(
      deriveTaskAllowedActions('FAILED', {
        code: 'INTERRUPTED',
        message: 'Shutdown',
        recoverable: true,
      }),
    ).toEqual({
      canApprove: false,
      canReject: false,
      canCancel: false,
      canResume: true,
    });
    expect(
      deriveTaskAllowedActions('FAILED', {
        code: 'VALIDATION_ERROR',
        message: 'Fatal',
        recoverable: false,
      }),
    ).toEqual({
      canApprove: false,
      canReject: false,
      canCancel: false,
      canResume: false,
    });
    expect(deriveTaskAllowedActions('COMPLETED')).toEqual({
      canApprove: false,
      canReject: false,
      canCancel: false,
      canResume: false,
    });
  });

  it('composes Overview, Projects (with ProjectInspection), Tasks (with Plan/Transitions), and Session endpoints from verbatim 0.1.1-draft responses', async () => {
    const projectId = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';
    const taskId = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (method === 'POST' && url === '/api/v1/session') {
        expect(init?.body).toBe(JSON.stringify({ code: '8fQk2pX0bJt3Zr9wLmVn4A' }));
        return new Response(null, { status: 204 });
      }
      if (method === 'DELETE' && url === '/api/v1/session') {
        return new Response(null, { status: 204 });
      }
      if (method === 'GET' && url === '/api/v1/system/status') {
        return jsonResponse({
          overall: 'DEGRADED',
          components: [
            { name: 'database', state: 'UP', detail: null },
            { name: 'engine', state: 'UP', detail: null },
            {
              name: 'modelProvider',
              state: 'DOWN',
              detail: 'Ollama is not running on 127.0.0.1:11434.',
            },
            {
              name: 'memory',
              state: 'DISABLED',
              detail: 'No vault connected; notes are stored in the local database.',
            },
          ],
          projects: 1,
          activeTasks: 1,
          checkedAt: '2026-12-19T14:03:22Z',
          unknownFutureField: 'must-be-ignored',
        });
      }
      if (method === 'GET' && url === '/api/v1/system/version') {
        return jsonResponse({
          application: '0.2.0',
          apiContract: '0.1.1-draft',
          engineContract: '1.4',
        });
      }
      if (method === 'GET' && url === '/api/v1/projects') {
        return jsonResponse({
          items: [
            {
              id: projectId,
              name: 'docgen',
              repositoryPath: '/home/ana/code/docgen',
              repositoryWriteAllowed: false,
              createdAt: '2026-12-18T10:15:00Z',
              updatedAt: '2026-12-18T10:15:00Z',
            },
          ],
          nextCursor: null,
        });
      }
      if (method === 'POST' && url === '/api/v1/projects') {
        // Strict `ProjectCreate` (`additionalProperties: false`): `{ path, name }` only!
        expect(init?.body).toBe(
          JSON.stringify({ path: '/home/ana/code/docgen', name: 'docgen' }),
        );
        return jsonResponse(
          {
            id: projectId,
            name: 'docgen',
            repositoryPath: '/home/ana/code/docgen',
            repositoryWriteAllowed: false,
            createdAt: '2026-12-18T10:15:00Z',
            updatedAt: '2026-12-18T10:15:00Z',
          },
          201,
        );
      }
      if (method === 'GET' && url === `/api/v1/projects/${projectId}`) {
        return jsonResponse({
          id: projectId,
          name: 'docgen',
          repositoryPath: '/home/ana/code/docgen',
          repositoryWriteAllowed: false,
          createdAt: '2026-12-18T10:15:00Z',
          updatedAt: '2026-12-18T10:15:00Z',
        });
      }
      if (method === 'GET' && url === `/api/v1/projects/${projectId}/inspection`) {
        return jsonResponse({
          projectId,
          repositoryStatus: 'AVAILABLE',
          includedFiles: 412,
          includedBytes: 2381904,
          truncated: false,
          excluded: {
            total: 37,
            byReason: { GITIGNORE: 21, SENSITIVE_FILE: 2, BINARY: 14 },
          },
          extensions: [
            { extension: 'java', files: 268 },
            { extension: 'md', files: 61 },
          ],
          inspectedAt: '2026-12-19T14:05:00Z',
        });
      }
      if (method === 'GET' && url === '/api/v1/tasks') {
        return jsonResponse({
          items: [
            {
              id: taskId,
              projectId,
              request: 'Implement JWT authentication',
              state: 'WAITING_APPROVAL',
              pendingApproval: {
                kind: 'PLAN',
                version: 2,
                requestedAt: '2026-12-19T14:10:41Z',
              },
              progress: { completedSteps: 0, totalSteps: 5, currentStep: null },
              failure: null,
              createdAt: '2026-12-19T14:09:02Z',
              updatedAt: '2026-12-19T14:10:41Z',
            },
          ],
          nextCursor: null,
        });
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}`) {
        return jsonResponse({
          id: taskId,
          projectId,
          request: 'Implement JWT authentication',
          state: 'WAITING_APPROVAL',
          pendingApproval: {
            kind: 'PLAN',
            version: 2,
            requestedAt: '2026-12-19T14:10:41Z',
          },
          progress: { completedSteps: 1, totalSteps: 2, currentStep: null },
          failure: null,
          createdAt: '2026-12-19T14:09:02Z',
          updatedAt: '2026-12-19T14:10:41Z',
        });
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/plan`) {
        return jsonResponse({
          taskId,
          version: 2,
          summary: 'Add stateless JWT filter and token issuer.',
          steps: [
            {
              index: 1,
              title: 'Define JWT configuration',
              description: 'Add issuer config properties.',
              files: ['src/main/SecurityConfig.java'],
            },
            {
              index: 2,
              title: 'Add unit tests',
              description: 'Verify valid and expired tokens.',
              files: ['src/test/SecurityConfigTest.java'],
            },
          ],
          risks: ['Clock skew on local tokens'],
          acceptanceCriteria: ['401 returned on missing token'],
          createdAt: '2026-12-19T14:10:40Z',
        });
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/transitions`) {
        return jsonResponse([
          {
            from: null,
            to: 'CREATED',
            reason: 'Created via CLI',
            actor: 'USER',
            at: '2026-12-19T14:09:02Z',
          },
          {
            from: 'PLANNING',
            to: 'WAITING_APPROVAL',
            reason: 'Plan version 2 ready',
            actor: 'AGENT',
            at: '2026-12-19T14:10:41Z',
          },
        ]);
      }
      if (method === 'POST' && url === `/api/v1/tasks/${taskId}/reject`) {
        expect(init?.body).toBe(
          JSON.stringify({ kind: 'PLAN', version: 2, comment: 'Add refresh token rotation' }),
        );
        return jsonResponse({
          id: taskId,
          projectId,
          request: 'Implement JWT authentication',
          state: 'PLANNING',
          pendingApproval: null,
          progress: { completedSteps: 0, totalSteps: 2, currentStep: null },
          failure: null,
          createdAt: '2026-12-19T14:09:02Z',
          updatedAt: '2026-12-19T14:12:00Z',
        });
      }
      if (method === 'POST' && url === `/api/v1/tasks/${taskId}/cancel`) {
        expect(init?.body).toBeUndefined();
        return jsonResponse(
          {
            id: taskId,
            projectId,
            request: 'Implement JWT authentication',
            state: 'CANCELLED',
            pendingApproval: null,
            progress: { completedSteps: 0, totalSteps: 2, currentStep: null },
            failure: null,
            createdAt: '2026-12-19T14:09:02Z',
            updatedAt: '2026-12-19T14:13:00Z',
          },
          202,
        );
      }
      if (method === 'GET' && url === '/api/v1/agents') {
        return jsonResponse([
          {
            id: 'planner',
            name: 'Planner',
            description: 'Turns a request into a plan with risks and acceptance criteria.',
            capabilities: ['READ_SNIPPETS', 'SEARCH_MEMORY', 'PROPOSE_PLAN'],
            status: 'IDLE',
            currentTaskId: null,
          },
        ]);
      }

      throw new Error(`Unexpected request in contract test: ${method} ${url}`);
    });

    const client = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchMock,
    );

    await client.createSession('8fQk2pX0bJt3Zr9wLmVn4A');

    const overview = await client.getOverview();
    expect(overview.data.health.status).toBe('DEGRADED');
    expect(overview.data.health.provider.status).toBe('UNAVAILABLE');
    expect(overview.data.projects).toHaveLength(1);
    expect(overview.data.recentTasks[0]?.projectName).toBe('docgen');

    const registered = await client.registerProject({
      name: 'docgen',
      repositoryPath: '/home/ana/code/docgen',
    });
    expect(registered.data.id).toBe(projectId);

    const projectDetail = await client.getProject(projectId);
    expect(projectDetail.data.analysisStatus).toBe('ANALYZED');
    expect(projectDetail.data.detectedStack).toEqual(['Java', 'Markdown']);
    // Must refer to excluded paths (not files), per CHANGELOG 0.1.1-draft
    expect(projectDetail.data.description).toContain('37 excluded path(s)');

    const taskDetail = await client.getTask(taskId);
    expect(taskDetail.data.status).toBe('WAITING_APPROVAL');
    expect(taskDetail.data.pendingApproval?.version).toBe(2);
    expect(taskDetail.data.allowedActions.canApprove).toBe(true);
    expect(taskDetail.data.allowedActions.canReject).toBe(true);
    expect(taskDetail.data.steps).toHaveLength(2);
    expect(taskDetail.data.steps[0]?.status).toBe('COMPLETED');
    expect(taskDetail.data.affectedFiles.map((f) => f.path)).toEqual([
      'src/main/SecurityConfig.java',
      'src/test/SecurityConfigTest.java',
    ]);
    expect(taskDetail.data.history).toHaveLength(2);

    const rejected = await client.rejectTask(taskId, {
      kind: 'PLAN',
      version: 2,
      comment: 'Add refresh token rotation',
    });
    expect(rejected.data.status).toBe('PLANNING');

    const cancelled = await client.cancelTask(taskId);
    expect(cancelled.data.status).toBe('CANCELLED');

    await client.deleteSession();
  });

  it('supports OpenAPI 0.2.0-draft B4 server behavior: planned 404 /agents, PATCH/DELETE /projects, idPrefix, and bidi comment guard', async () => {
    const projectId = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';
    const taskId = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (method === 'GET' && url === '/api/v1/system/status') {
        return jsonResponse({
          overall: 'UP',
          components: [
            { name: 'database', state: 'UP', detail: null },
            { name: 'keyVault', state: 'UP', detail: null },
            { name: 'engine', state: 'DISABLED', detail: null },
            { name: 'modelProvider', state: 'UP', detail: null },
            { name: 'memory', state: 'DISABLED', detail: null },
          ],
          projects: 1,
          activeTasks: 0,
          checkedAt: '2026-12-21T04:00:00Z',
        });
      }
      if (method === 'GET' && url === '/api/v1/system/version') {
        return jsonResponse({
          application: '0.2.0',
          apiContract: '0.2.0-draft',
          engineContract: '1',
        });
      }
      if (method === 'GET' && url === '/api/v1/agents') {
        // Per CHANGELOG 0.2.0-draft: GET /agents is x-status: planned (404) until B7
        return new Response(
          JSON.stringify({
            type: 'https://docgen.local/problems/not-found',
            title: 'Not Found',
            status: 404,
            detail: 'Agents endpoint is planned for phase B7.',
            code: 'NOT_FOUND',
          }),
          { status: 404, headers: { 'Content-Type': 'application/problem+json' } },
        );
      }
      if (method === 'GET' && url === '/api/v1/projects') {
        return jsonResponse({
          items: [
            {
              id: projectId,
              name: 'docgen',
              repositoryPath: '/home/ana/code/docgen',
              repositoryWriteAllowed: false,
              createdAt: '2026-12-21T03:00:00Z',
              updatedAt: '2026-12-21T03:00:00Z',
            },
          ],
          nextCursor: 'cursor-page-2-opaque-token',
        });
      }
      if (method === 'PATCH' && url === `/api/v1/projects/${projectId}`) {
        // Strict JSON merge semantics (`ProjectUpdate` additionalProperties: false)
        expect(init?.body).toBe(JSON.stringify({ repositoryWriteAllowed: true }));
        return jsonResponse({
          id: projectId,
          name: 'docgen',
          repositoryPath: '/home/ana/code/docgen',
          repositoryWriteAllowed: true,
          createdAt: '2026-12-21T03:00:00Z',
          updatedAt: '2026-12-21T04:10:00Z',
        });
      }
      if (method === 'DELETE' && url === `/api/v1/projects/${projectId}`) {
        return new Response(null, { status: 204 });
      }
      if (method === 'GET' && url === '/api/v1/tasks') {
        return jsonResponse({ items: [], nextCursor: null });
      }
      if (method === 'GET' && url === '/api/v1/tasks?idPrefix=9b2e4c11') {
        return jsonResponse({
          items: [
            {
              id: taskId,
              projectId,
              request: 'Short CLI id prefix search',
              state: 'PLANNING',
              pendingApproval: null,
              progress: { completedSteps: 0, totalSteps: null, currentStep: null },
              failure: null,
              createdAt: '2026-12-21T03:10:00Z',
              updatedAt: '2026-12-21T03:10:00Z',
            },
          ],
          nextCursor: null,
        });
      }

      throw new Error(`Unexpected 0.2.0-draft request: ${method} ${url}`);
    });

    const client = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchMock,
    );

    // Overview must succeed cleanly even when GET /agents returns 404 (planned until B7)
    const overview = await client.getOverview();
    expect(overview.data.health.status).toBe('UP');
    expect(overview.data.agents).toEqual([]);
    expect(overview.data.projects).toHaveLength(1);

    // Cursor metadata preserved from ProjectPage
    const projectPage = await client.listProjects();
    expect(projectPage.nextCursor).toBe('cursor-page-2-opaque-token');

    // PATCH /projects/{id} sends only changed fields
    const updated = await client.updateProject(projectId, { repositoryWriteAllowed: true });
    expect(updated.data.repositoryWriteAllowed).toBe(true);

    // DELETE /projects/{id} accepts 204 No Content
    await client.removeProject(projectId);

    // Short CLI hex ID uses server-side idPrefix query parameter
    const prefixed = await client.listTasks({ query: '9b2e4c11' });
    expect(prefixed.data).toHaveLength(1);
    expect(prefixed.data[0]?.id).toBe(taskId);

    // Rejection comment with bidi override character (U+202E) must be rejected before HTTP
    await expect(
      client.rejectTask(taskId, {
        kind: 'PLAN',
        version: 1,
        comment: 'Hidden bidi \u202E override',
      }),
    ).rejects.toThrow();
  });
});
