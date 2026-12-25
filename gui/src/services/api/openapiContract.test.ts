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
      canExecute: false,
      canCancel: true,
      canResume: false,
      canReplan: false,
      canDebug: false,
    });
    expect(deriveTaskAllowedActions('APPROVED')).toEqual({
      canApprove: false,
      canReject: false,
      canExecute: true,
      canCancel: true,
      canResume: false,
      canReplan: false,
      canDebug: false,
    });
    expect(
      deriveTaskAllowedActions(
        'FAILED',
        {
          code: 'INTERRUPTED',
          message: 'Shutdown',
          recoverable: true,
        },
        { hasPlan: true },
      ),
    ).toEqual({
      canApprove: false,
      canReject: false,
      canExecute: false,
      canCancel: false,
      canResume: true,
      canReplan: true,
      canDebug: false,
    });
    expect(
      deriveTaskAllowedActions('FAILED', {
        code: 'ITERATION_LIMIT',
        message: 'Exhausted correction rounds',
        recoverable: true,
      }),
    ).toEqual({
      canApprove: false,
      canReject: false,
      canExecute: false,
      canCancel: false,
      canResume: true,
      canReplan: false,
      canDebug: true,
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
      canExecute: false,
      canCancel: false,
      canResume: false,
      canReplan: false,
      canDebug: false,
    });
    expect(deriveTaskAllowedActions('COMPLETED')).toEqual({
      canApprove: false,
      canReject: false,
      canExecute: false,
      canCancel: false,
      canResume: false,
      canReplan: false,
      canDebug: false,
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
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/executions`) {
        return new Response(
          JSON.stringify({
            type: 'https://docgen.local/problems/not-found',
            title: 'Not Found',
            status: 404,
            detail: 'Executions endpoint arrives in 0.6.0-draft.',
            code: 'NOT_FOUND',
          }),
          { status: 404, headers: { 'Content-Type': 'application/problem+json' } },
        );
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

  it('integrates OpenAPI 0.3.0-draft B5 Memory endpoints (vault, sync, BM25 search, CRUD with baseHash, proposals)', async () => {
    const projectId = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';
    const noteId = '2d4f6a8c-0e1b-4d3f-8a5c-7e9b1d3f5a7c';
    const proposalId = '0c9d8e7f-6a5b-4c3d-9e2f-1a0b9c8d7e6f';
    const hashV1 = '5c7e9b1d3f5a7c9e1b3d5f7a9c1e3b5d7f9a1c3e5b7d9f1a9f2c4e6a8b0d1f3a';
    const hashV2 = '9f2c4e6a8b0d1f3a5c7e9b1d3f5a7c9e1b3d5f7a9c1e3b5d7f9a1c3e5b7d9f1a';

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (method === 'GET' && url === '/api/v1/memory') {
        return jsonResponse({
          vault: null,
          notes: { active: 2, proposed: 1, internal: 3, vault: 0, folders: 0 },
        });
      }
      if (method === 'PUT' && url === '/api/v1/memory/vault') {
        expect(init?.body).toBe(
          JSON.stringify({
            path: '/home/ana/Obsidian/Main',
            includedFolders: ['Journal'],
            exportInternalNotes: true,
          }),
        );
        return jsonResponse({
          status: {
            vault: {
              path: '/home/ana/Obsidian/Main',
              includedFolders: ['Journal'],
              connectedAt: '2026-12-21T15:00:00Z',
              syncedAt: '2026-12-21T15:00:01Z',
              available: true,
            },
            notes: { active: 9, proposed: 1, internal: 1, vault: 3, folders: 6 },
          },
          exported: 2,
          sync: {
            files: 9,
            added: 6,
            updated: 0,
            removed: 0,
            skipped: 0,
            truncated: false,
            syncedAt: '2026-12-21T15:00:01Z',
          },
        });
      }
      if (method === 'POST' && url === '/api/v1/memory/vault/sync') {
        return jsonResponse({
          files: 10,
          added: 1,
          updated: 2,
          removed: 0,
          skipped: 0,
          truncated: false,
          syncedAt: '2026-12-21T15:05:00Z',
        });
      }
      if (method === 'POST' && url === '/api/v1/memory/notes') {
        expect(init?.body).toBe(
          JSON.stringify({
            category: 'CONVENTION',
            projectId: null,
            title: 'Commit messages',
            body: 'Conventional Commits in English.',
          }),
        );
        return jsonResponse(
          {
            id: noteId,
            store: 'INTERNAL',
            state: 'ACTIVE',
            category: 'CONVENTION',
            projectId: null,
            title: 'Commit messages',
            origin: 'USER',
            taskId: null,
            managed: true,
            editedOutside: false,
            path: null,
            contentHash: hashV1,
            revisionOf: null,
            createdAt: '2026-12-21T15:10:00Z',
            updatedAt: '2026-12-21T15:10:00Z',
            body: 'Conventional Commits in English.',
          },
          201,
        );
      }
      if (method === 'GET' && url.startsWith('/api/v1/memory/search?')) {
        expect(url).toContain('q=commit');
        return jsonResponse({
          terms: ['commit'],
          hits: [
            {
              note: {
                id: noteId,
                store: 'VAULT',
                state: 'ACTIVE',
                category: 'CONVENTION',
                projectId: null,
                title: 'Commit messages',
                origin: 'USER',
                taskId: null,
                managed: true,
                editedOutside: true,
                path: 'DocGen/Global/Conventions/Commit messages.md',
                contentHash: hashV1,
                revisionOf: null,
                createdAt: '2026-12-21T15:10:00Z',
                updatedAt: '2026-12-21T15:10:00Z',
              },
              score: 3.42,
              snippet: 'Conventional Commits in English.',
            },
          ],
        });
      }
      if (method === 'PATCH' && url === `/api/v1/memory/notes/${noteId}`) {
        expect(init?.body).toBe(
          JSON.stringify({
            body: 'Conventional Commits in English explaining why.',
            baseHash: hashV1,
          }),
        );
        return jsonResponse({
          id: noteId,
          store: 'VAULT',
          state: 'ACTIVE',
          category: 'CONVENTION',
          projectId: null,
          title: 'Commit messages',
          origin: 'USER',
          taskId: null,
          managed: true,
          editedOutside: false,
          path: 'DocGen/Global/Conventions/Commit messages.md',
          contentHash: hashV2,
          revisionOf: null,
          createdAt: '2026-12-21T15:10:00Z',
          updatedAt: '2026-12-21T15:12:00Z',
          body: 'Conventional Commits in English explaining why.',
        });
      }
      if (method === 'POST' && url === `/api/v1/memory/notes/${proposalId}/approve`) {
        return jsonResponse({
          id: noteId,
          store: 'INTERNAL',
          state: 'ACTIVE',
          category: 'DECISION',
          projectId,
          title: 'JWT Auth',
          origin: 'AGENT',
          taskId: null,
          managed: true,
          editedOutside: false,
          path: null,
          contentHash: hashV2,
          revisionOf: null,
          createdAt: '2026-12-21T15:10:00Z',
          updatedAt: '2026-12-21T15:15:00Z',
          body: 'Approved revision body.',
        });
      }
      if (method === 'POST' && url === `/api/v1/memory/notes/${proposalId}/reject`) {
        return new Response(null, { status: 204 });
      }
      if (method === 'DELETE' && url === '/api/v1/memory/vault') {
        return jsonResponse({
          vault: null,
          notes: { active: 3, proposed: 0, internal: 3, vault: 0, folders: 0 },
        });
      }

      throw new Error(`Unexpected B5 Memory request: ${method} ${url}`);
    });

    const client = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchMock,
    );

    const overview = await client.getMemoryOverview();
    expect(overview.data.status.obsidianVault.connected).toBe(false);
    expect(overview.data.noteCounts?.proposed).toBe(1);

    const connected = await client.connectObsidianVault({
      vaultPath: '/home/ana/Obsidian/Main',
      includedFolders: ['Journal'],
      exportInternalNotes: true,
    });
    expect(connected.data.status.obsidianVault.connected).toBe(true);
    expect(connected.data.lastSyncReport?.added).toBe(6);

    const syncReport = await client.syncObsidianVault();
    expect(syncReport.data.files).toBe(10);

    const created = await client.createMemoryNote({
      category: 'CONVENTION',
      projectId: null,
      title: 'Commit messages',
      body: 'Conventional Commits in English.',
    });
    expect(created.data.contentHash).toBe(hashV1);
    expect(created.data.writable).toBe(true);

    const search = await client.listMemoryEntries({ query: 'commit' });
    expect(search.data).toHaveLength(1);
    expect(search.data[0]?.searchScore).toBe(3.42);
    expect(search.data[0]?.editedOutside).toBe(true);

    const updated = await client.updateMemoryEntry(noteId, {
      content: 'Conventional Commits in English explaining why.',
      baseHash: hashV1,
    });
    expect(updated.data.contentHash).toBe(hashV2);

    const approved = await client.approveMemoryNote(proposalId);
    expect(approved.data.id).toBe(noteId);
    expect(approved.data.state).toBe('ACTIVE');

    await client.rejectMemoryNote(proposalId);
    const disconnected = await client.disconnectObsidianVault();
    expect(disconnected.data.status.obsidianVault.connected).toBe(false);
  });

  it('integrates OpenAPI 0.4.0-draft B6 Architecture, module dependencies, and BM25 snippet search', async () => {
    const projectId = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (
        method === 'GET' &&
        (url === `/api/v1/projects/${projectId}/architecture` ||
          url === `/api/v1/projects/${projectId}/architecture?refresh=true`)
      ) {
        return jsonResponse({
          projectId,
          generatedAt: '2026-12-22T09:30:00Z',
          stale: false,
          truncated: false,
          files: 412,
          bytes: 2381904,
          modules: [
            {
              manifest: 'pom.xml',
              directory: '.',
              ecosystem: 'MAVEN',
              name: 'com.example:shop',
              version: '1.4.0',
              parent: null,
              files: 12,
              internalDependencies: [],
              externalDependencies: 0,
              partial: false,
              error: null,
            },
            {
              manifest: 'core/pom.xml',
              directory: 'core',
              ecosystem: 'MAVEN',
              name: 'com.example:shop-core',
              version: '1.4.0',
              parent: 'pom.xml',
              files: 210,
              internalDependencies: ['pom.xml'],
              externalDependencies: 9,
              partial: true,
              error: null,
            },
          ],
          languages: [{ name: 'Java', files: 204, bytes: 1204224 }],
          technologies: [{ name: 'Spring Boot', evidence: ['core/pom.xml'] }],
          entryPoints: [
            {
              kind: 'MAIN',
              name: 'ShopApplication',
              path: 'core/src/main/java/com/example/ShopApplication.java',
              module: 'core/pom.xml',
            },
          ],
          documentation: [{ kind: 'README', path: 'README.md', title: 'Shop' }],
          analysis: null,
        });
      }
      if (method === 'GET' && url === `/api/v1/projects/${projectId}`) {
        return jsonResponse({
          id: projectId,
          name: 'shop',
          repositoryPath: '/home/ana/code/shop',
          repositoryWriteAllowed: false,
          createdAt: '2026-12-20T10:00:00Z',
          updatedAt: '2026-12-22T09:30:00Z',
        });
      }
      if (
        method === 'GET' &&
        (url === `/api/v1/projects/${projectId}/architecture/dependencies` ||
          url ===
            `/api/v1/projects/${projectId}/architecture/dependencies?module=${encodeURIComponent('core/pom.xml')}`)
      ) {
        return jsonResponse({
          projectId,
          generatedAt: '2026-12-22T09:30:00Z',
          stale: false,
          truncated: false,
          dependencies: [
            {
              module: 'core/pom.xml',
              name: 'org.junit.jupiter:junit-jupiter',
              version: '5.11.0',
              scope: 'test',
              target: null,
            },
          ],
        });
      }
      if (method === 'GET' && url.startsWith(`/api/v1/projects/${projectId}/snippets?`)) {
        expect(url).toContain('q=path+policy');
        return jsonResponse({
          terms: ['path', 'policy'],
          snippets: [
            {
              path: 'core/src/main/java/com/example/PathPolicy.java',
              startLine: 12,
              endLine: 14,
              language: 'Java',
              label: 'final class PathPolicy',
              text: 'final class PathPolicy {\n  // token=[REDACTED]\n}',
              tokens: 39,
              score: 7.42,
            },
          ],
          tokens: 39,
          partial: false,
        });
      }

      throw new Error(`Unexpected B6 Architecture request: ${method} ${url}`);
    });

    const client = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchMock,
    );

    const arch = await client.getProjectArchitecture(projectId, undefined, { refresh: true });
    expect(arch.data.projectName).toBe('shop');
    expect(arch.data.modules).toHaveLength(2);
    expect(arch.data.modules[1]?.partial).toBe(true);
    expect(arch.data.relationships).toHaveLength(2);
    expect(arch.data.aiAnalysis).toBeNull();
    expect(arch.data.entryPoints?.[0]?.name).toBe('ShopApplication');

    const modDeps = await client.getProjectDependencies(projectId, 'core/pom.xml');
    expect(modDeps.data).toHaveLength(1);
    expect(modDeps.data[0]?.name).toBe('org.junit.jupiter:junit-jupiter');

    const snippets = await client.searchProjectSnippets(projectId, { query: 'path policy' });
    expect(snippets.data.snippets).toHaveLength(1);
    expect(snippets.data.snippets[0]?.text).toContain('[REDACTED]');
  });

  it('integrates OpenAPI 0.5.0-draft B7.1 POST /tasks, GET /agents, GET /tasks/{id}/activity, and [DocGen] risk tagging', async () => {
    const projectId = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';
    const taskId = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (method === 'POST' && url === '/api/v1/tasks') {
        expect(init?.body).toBe(
          JSON.stringify({
            projectId,
            request: 'Implement JWT authentication',
            model: 'qwen2.5-coder:7b',
          }),
        );
        return jsonResponse(
          {
            id: taskId,
            projectId,
            request: 'Implement JWT authentication',
            model: 'qwen2.5-coder:7b',
            state: 'CREATED',
            pendingApproval: null,
            progress: { completedSteps: 0, totalSteps: null, currentStep: null },
            failure: null,
            createdAt: '2026-12-22T14:00:00Z',
            updatedAt: '2026-12-22T14:00:00Z',
          },
          201,
        );
      }
      if (method === 'GET' && url === '/api/v1/agents') {
        return jsonResponse([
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
            status: 'BUSY',
            currentTaskId: taskId,
          },
        ]);
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/activity?after=2&limit=50`) {
        return jsonResponse([
          {
            sequence: 3,
            agentId: 'planner',
            kind: 'TOOL',
            tool: 'read_file',
            outcome: 'SUCCEEDED',
            summary: 'src/Login.java: lines 1 to 84',
            at: '2026-12-22T14:03:19.027Z',
          },
        ]);
      }

      throw new Error(`Unexpected B7.1 request: ${method} ${url}`);
    });

    const client = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchMock,
    );

    const created = await client.createTask({
      projectId,
      request: 'Implement JWT authentication',
      model: 'qwen2.5-coder:7b',
    });
    expect(created.data.id).toBe(taskId);
    expect(created.data.model).toBe('qwen2.5-coder:7b');
    expect(created.data.status).toBe('CREATED');

    const agents = await client.listAgents();
    expect(agents.data).toHaveLength(2);
    expect(agents.data[0]?.state).toBe('IDLE');
    expect(agents.data[1]?.state).toBe('WORKING');
    expect(agents.data[1]?.currentTaskId).toBe(taskId);

    const activity = await client.listTaskActivity(taskId, { after: 2, limit: 50 });
    expect(activity.data).toHaveLength(1);
    expect(activity.data[0]?.tool).toBe('read_file');
    expect(activity.data[0]?.outcome).toBe('SUCCEEDED');
  });

  it('integrates OpenAPI 0.6.0-draft and 0.7.0-draft operations, strict approvals, ExecutionStep.origin, growing totalSteps, and all 7 agents', async () => {
    const projectId = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';
    const taskId = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';
    const executionId = '5a1d7c3e-8b2f-4e6a-9c0d-1f2e3d4c5b6a';

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (method === 'GET' && url === `/api/v1/tasks/${taskId}`) {
        return jsonResponse({
          id: taskId,
          projectId,
          request: 'Harden login filter',
          model: 'qwen3:8b',
          state: 'FAILED',
          pendingApproval: null,
          progress: { completedSteps: 2, totalSteps: 3, currentStep: 'Correction step' },
          failure: {
            code: 'ITERATION_LIMIT',
            message: 'Verification still fails after 3 correction rounds.',
            recoverable: true,
          },
          createdAt: '2026-12-22T15:00:00Z',
          updatedAt: '2026-12-22T15:15:00Z',
        });
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/plan`) {
        return jsonResponse({
          taskId,
          version: 1,
          summary: 'Add filter',
          steps: [{ index: 1, title: 'Add login filter', description: 'Check expiry', files: ['src/App.java'] }],
          risks: [],
          acceptanceCriteria: ['Expired tokens return 401'],
          createdAt: '2026-12-22T15:01:00Z',
        });
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/transitions`) {
        return jsonResponse([]);
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/executions`) {
        return jsonResponse([
          {
            id: executionId,
            taskId,
            number: 1,
            planVersion: 1,
            state: 'FAILED',
            steps: [
              {
                index: 1,
                origin: 'PLAN',
                title: 'Add login filter',
                description: null,
                files: [],
                state: 'SUCCEEDED',
                summary: 'Filter added.',
                startedAt: '2026-12-22T15:02:00Z',
                finishedAt: '2026-12-22T15:04:00Z',
              },
              {
                index: 2,
                origin: 'DOCUMENTATION',
                title: 'Update auth docs',
                description: 'Document token expiry requirement.',
                files: ['docs/auth.md'],
                state: 'SUCCEEDED',
                summary: 'Docs updated.',
                startedAt: '2026-12-22T15:04:05Z',
                finishedAt: '2026-12-22T15:05:00Z',
              },
              {
                index: 3,
                origin: 'CORRECTION',
                title: 'Add expiry to test tokens',
                description: 'Update test fixture tokens.',
                files: ['src/test/LoginTest.java'],
                state: 'FAILED',
                summary: null,
                startedAt: '2026-12-22T15:08:00Z',
                finishedAt: '2026-12-22T15:10:00Z',
              },
            ],
            startedAt: '2026-12-22T15:02:00Z',
            finishedAt: '2026-12-22T15:15:00Z',
          },
        ]);
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/operations/1`) {
        return jsonResponse({
          id: 'op-1',
          taskId,
          executionId,
          number: 1,
          stepIndex: 1,
          kind: 'CHANGE_SET',
          status: 'WAITING_APPROVAL',
          summary: 'Checks token expiry',
          warnings: ['Changes a file the plan did not name, src/App.java'],
          files: [{ action: 'MODIFY', path: 'src/App.java', added: 1, removed: 1 }],
          command: null,
          correction: null,
          comment: null,
          createdAt: '2026-12-22T15:03:44.870Z',
          decidedAt: null,
          finishedAt: null,
          diffs: [{ path: 'src/App.java', diff: '@@ -1,1 +1,1 @@\n-old\n+new\n' }],
          output: null,
          outputCut: false,
        });
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/operations/2`) {
        return jsonResponse({
          id: 'op-2',
          taskId,
          executionId,
          number: 2,
          stepIndex: null,
          kind: 'COMMAND',
          status: 'DONE',
          summary: 'Verification test',
          warnings: [],
          files: [],
          command: {
            name: 'test',
            line: ['./mvnw', '-q', 'test'],
            timeoutSeconds: 600,
            preapproved: false,
            outcome: 'EXITED',
            exitCode: 0,
            durationMillis: 48211,
          },
          correction: null,
          comment: null,
          createdAt: '2026-12-22T15:05:02.003Z',
          decidedAt: '2026-12-22T15:05:20.451Z',
          finishedAt: '2026-12-22T15:06:08.662Z',
          diffs: [],
          output: 'Tests run: 42, Failures: 0\n',
          outputCut: false,
        });
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/operations/3`) {
        return jsonResponse({
          id: 'op-3',
          taskId,
          executionId,
          number: 3,
          stepIndex: null,
          kind: 'CORRECTION',
          status: 'WAITING_APPROVAL',
          summary: 'Accept tokens without an expiry date in the tests',
          warnings: [],
          files: [],
          command: null,
          correction: {
            source: 'VERIFICATION',
            cause: 'The filter refuses the tokens of the tests, which have no expiry date.',
            title: 'Accept tokens without an expiry date in the tests',
            description: 'Give the test tokens an expiry date instead of changing the filter.',
            files: ['src/test/LoginTest.java'],
          },
          comment: null,
          createdAt: '2026-12-22T15:07:31.118Z',
          decidedAt: null,
          finishedAt: null,
          diffs: [],
          output: null,
          outputCut: false,
        });
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/operations/4`) {
        // Unknown future operation kind must parse cleanly so UI can fail-closed safely
        return jsonResponse({
          id: 'op-4',
          taskId,
          executionId,
          number: 4,
          stepIndex: 1,
          kind: 'FUTURE_OPERATION_KIND',
          status: 'WAITING_APPROVAL',
          summary: 'Future backend op',
          warnings: [],
          files: [],
          command: null,
          correction: null,
          comment: null,
          createdAt: '2026-12-22T15:08:00Z',
          decidedAt: null,
          finishedAt: null,
          diffs: [],
          output: null,
          outputCut: false,
        });
      }
      if (method === 'GET' && url === '/api/v1/agents') {
        return jsonResponse([
          { id: 'orchestrator', name: 'Orchestrator', description: 'Coordinates', capabilities: ['COORDINATE_TASKS'], status: 'IDLE', currentTaskId: null },
          { id: 'planner', name: 'Planner', description: 'Plans', capabilities: ['PROPOSE_PLAN', 'READ_FILES', 'SEARCH_CODE', 'SEARCH_MEMORY'], status: 'IDLE', currentTaskId: null },
          { id: 'executor', name: 'Executor', description: 'Executes', capabilities: ['PROPOSE_CHANGES', 'READ_FILES', 'RUN_COMMANDS', 'SEARCH_CODE', 'SEARCH_MEMORY'], status: 'IDLE', currentTaskId: null },
          { id: 'reviewer', name: 'Reviewer', description: 'Reviews', capabilities: ['READ_FILES', 'REVIEW_CHANGES'], status: 'IDLE', currentTaskId: null },
          { id: 'debugger', name: 'Debugger', description: 'Debugs', capabilities: ['DIAGNOSE_FAILURES', 'READ_FILES', 'SEARCH_CODE'], status: 'IDLE', currentTaskId: null },
          { id: 'documenter', name: 'Documenter', description: 'Documents', capabilities: ['PROPOSE_CHANGES', 'READ_FILES'], status: 'IDLE', currentTaskId: null },
          { id: 'memory', name: 'Memory Agent', description: 'Remembers', capabilities: ['PROPOSE_NOTES', 'SEARCH_MEMORY'], status: 'IDLE', currentTaskId: null },
        ]);
      }

      throw new Error(`Unexpected 0.7.0 contract request: ${method} ${url}`);
    });

    const client = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchMock,
    );

    // Task detail reflects growing totalSteps (3 > initial 1) and ExecutionStep.origin
    const detail = await client.getTask(taskId);
    expect(detail.data.progress?.totalSteps).toBe(3);
    expect(detail.data.steps.map((s) => s.origin)).toEqual(['PLAN', 'DOCUMENTATION', 'CORRECTION']);
    expect(detail.data.allowedActions.canResume).toBe(true);
    expect(detail.data.allowedActions.canReplan).toBe(true);
    expect(detail.data.allowedActions.canDebug).toBe(true);

    // Operations parse all 0.6.0 / 0.7.0 kinds plus unknown future kinds
    const opChange = await client.getTaskOperation(taskId, 1);
    expect(opChange.data.kind).toBe('CHANGE_SET');
    expect(opChange.data.diffs[0]?.path).toBe('src/App.java');

    const opCmd = await client.getTaskOperation(taskId, 2);
    expect(opCmd.data.kind).toBe('COMMAND');
    expect(opCmd.data.command?.line).toEqual(['./mvnw', '-q', 'test']);

    const opCorr = await client.getTaskOperation(taskId, 3);
    expect(opCorr.data.kind).toBe('CORRECTION');
    expect(opCorr.data.correction?.source).toBe('VERIFICATION');

    const opUnknown = await client.getTaskOperation(taskId, 4);
    expect(opUnknown.data.kind).toBe('FUTURE_OPERATION_KIND');

    // Strict client validation: never fabricates default kind or version on missing input
    const callsBeforeInvalid = fetchMock.mock.calls.length;
    await expect(
      client.approveTask(taskId, {} as never),
    ).rejects.toMatchObject({ kind: 'VALIDATION_ERROR', code: 'VALIDATION_FAILED' });
    expect(fetchMock.mock.calls.length).toBe(callsBeforeInvalid);

    // All 7 B7.3 agents and new capabilities normalize cleanly
    const agents = await client.listAgents();
    expect(agents.data).toHaveLength(7);
    expect(agents.data.map((a) => a.role)).toEqual([
      'Orchestrator',
      'Planner',
      'Executor',
      'Reviewer',
      'Debugger',
      'Documenter',
      'Memory Agent',
    ]);
    expect(agents.data.find((a) => a.id === 'reviewer')?.capabilities).toContain('REVIEW_CHANGES');
    expect(agents.data.find((a) => a.id === 'debugger')?.capabilities).toContain('DIAGNOSE_FAILURES');
    expect(agents.data.find((a) => a.id === 'memory')?.capabilities).toContain('PROPOSE_NOTES');
  });

  it('integrates OpenAPI 0.7.0-draft task-scoped Reviews endpoints (GET list, GET single, POST request)', async () => {
    const taskId = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';
    const reviewPayload = {
      id: '6e5d4c3b-2a19-4f8e-8d7c-6b5a4f3e2d1c',
      taskId,
      executionId: '5a1d7c3e-8b2f-4e6a-9c0d-1f2e3d4c5b6a',
      number: 1,
      requested: false,
      model: 'qwen3:8b',
      state: 'DONE',
      verdict: 'CHANGES_REQUESTED',
      summary: 'The filter works, but it answers 500 to a malformed token.',
      findings: [
        {
          source: 'MODEL',
          category: 'SECURITY',
          severity: 'HIGH',
          path: 'src/LoginFilter.java',
          message: 'A malformed token throws before the request is refused.',
          suggestion: 'Treat a token that cannot be read as an invalid one.',
        },
        {
          source: 'DOCGEN',
          category: 'TESTS',
          severity: 'LOW',
          path: null,
          message: '[DocGen] Code changed and no test did: src/LoginFilter.java',
          suggestion: null,
        },
      ],
      failure: null,
      startedAt: '2026-12-22T15:06:09.020Z',
      finishedAt: '2026-12-22T15:06:58.733Z',
    };

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/reviews`) {
        return jsonResponse([reviewPayload]);
      }
      if (method === 'GET' && url === `/api/v1/tasks/${taskId}/reviews/1`) {
        return jsonResponse(reviewPayload);
      }
      if (method === 'POST' && url === `/api/v1/tasks/${taskId}/reviews`) {
        return jsonResponse(
          {
            ...reviewPayload,
            id: '8a7b6c5d-4e3f-4a2b-9c1d-0e9f8a7b6c5d',
            number: 2,
            requested: true,
            state: 'RUNNING',
            verdict: null,
            summary: null,
            findings: [],
            finishedAt: null,
          },
          201,
        );
      }

      throw new Error(`Unexpected 0.7.0 Review request: ${method} ${url}`);
    });

    const client = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchMock,
    );

    const listed = await client.listTaskReviews(taskId);
    expect(listed.data).toHaveLength(1);
    expect(listed.data[0]?.verdict).toBe('CHANGES_REQUESTED');
    expect(listed.data[0]?.findings[1]?.source).toBe('DOCGEN');

    const single = await client.getTaskReview(taskId, 1);
    expect(single.data.number).toBe(1);
    expect(single.data.findings[0]?.category).toBe('SECURITY');

    const requested = await client.requestTaskReview(taskId);
    expect(requested.data.number).toBe(2);
    expect(requested.data.requested).toBe(true);
    expect(requested.data.state).toBe('RUNNING');
    expect(requested.data.verdict).toBeNull();
  });

  describe('OpenAPI 0.6.0-draft vs 0.7.0-draft operation compatibility (P2-01)', () => {
    const taskId = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';
    const executionId = '5a1d7c3e-8b2f-4e6a-9c0d-1f2e3d4c5b6a';

    /**
     * Verbatim OpenAPI 0.6.0-draft OperationDetail fixtures (no `correction` property,
     * as defined in docs/api/openapi.yaml at commit bcd1037 before B7.3).
     */
    const op06ChangeSet = {
      id: '06a1b2c3-0001-4000-8000-000000000001',
      taskId,
      executionId,
      number: 1,
      stepIndex: 1,
      kind: 'CHANGE_SET',
      status: 'WAITING_APPROVAL',
      summary: 'Adds token expiry check to login filter.',
      warnings: [],
      files: [{ action: 'MODIFY', path: 'src/LoginFilter.java', added: 4, removed: 1 }],
      command: null,
      comment: null,
      createdAt: '2026-12-22T15:03:44.870Z',
      decidedAt: null,
      finishedAt: null,
      diffs: [{ path: 'src/LoginFilter.java', diff: '@@ -1,1 +1,4 @@\n-old\n+new\n' }],
      output: null,
      outputCut: false,
    };

    const op06Deletion = {
      id: '06a1b2c3-0002-4000-8000-000000000002',
      taskId,
      executionId,
      number: 2,
      stepIndex: 1,
      kind: 'DELETION',
      status: 'WAITING_APPROVAL',
      summary: 'Removes deprecated auth filter.',
      warnings: [],
      files: [{ action: 'DELETE', path: 'src/LegacyFilter.java', added: 0, removed: 18 }],
      command: null,
      comment: null,
      createdAt: '2026-12-22T15:04:01.000Z',
      decidedAt: null,
      finishedAt: null,
      diffs: [{ path: 'src/LegacyFilter.java', diff: '@@ -1,2 +0,0 @@\n-class LegacyFilter {}\n' }],
      output: null,
      outputCut: false,
    };

    const op06Command = {
      id: '06a1b2c3-0003-4000-8000-000000000003',
      taskId,
      executionId,
      number: 3,
      stepIndex: null,
      kind: 'COMMAND',
      status: 'WAITING_APPROVAL',
      summary: 'Runs unit test suite.',
      warnings: [],
      files: [],
      command: {
        name: 'test',
        line: ['./mvnw', '-q', 'test'],
        timeoutSeconds: 600,
        preapproved: false,
        outcome: null,
        exitCode: null,
        durationMillis: null,
      },
      comment: null,
      createdAt: '2026-12-22T15:05:00.000Z',
      decidedAt: null,
      finishedAt: null,
      diffs: [],
      output: null,
      outputCut: false,
    };

    function clientServingOperation(payload: unknown, reviewsStatus = 200) {
      const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
        const url = typeof input === 'string' ? input : input.toString();
        const method = init?.method ?? 'GET';
        if (method === 'GET' && url.startsWith(`/api/v1/tasks/${taskId}/operations/`)) {
          return jsonResponse(payload);
        }
        if (method === 'GET' && url === `/api/v1/tasks/${taskId}/reviews`) {
          if (reviewsStatus === 404) {
            return new Response(
              JSON.stringify({
                type: 'https://docgen.local/problems/not-found',
                title: 'Not Found',
                status: 404,
                detail: 'Reviews endpoint is unavailable in 0.6.0-draft.',
                code: 'NOT_FOUND',
              }),
              { status: 404, headers: { 'Content-Type': 'application/problem+json' } },
            );
          }
          return jsonResponse([]);
        }
        throw new Error(`Unexpected request: ${method} ${url}`);
      });
      return createDocGenClient({ baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 }, fetchMock);
    }

    it('1. accepts 0.6.0-draft CHANGE_SET without correction property and normalizes correction to null', async () => {
      expect('correction' in op06ChangeSet).toBe(false);
      const res = await clientServingOperation(op06ChangeSet).getTaskOperation(taskId, 1);
      expect(res.data.kind).toBe('CHANGE_SET');
      expect(res.data.correction).toBeNull();
      expect(res.data.files).toHaveLength(1);
      expect(res.data.diffs).toHaveLength(1);
    });

    it('2. accepts 0.6.0-draft DELETION without correction property and normalizes correction to null', async () => {
      expect('correction' in op06Deletion).toBe(false);
      const res = await clientServingOperation(op06Deletion).getTaskOperation(taskId, 2);
      expect(res.data.kind).toBe('DELETION');
      expect(res.data.correction).toBeNull();
      expect(res.data.files[0]?.action).toBe('DELETE');
    });

    it('3. accepts 0.6.0-draft COMMAND without correction property and normalizes correction to null', async () => {
      expect('correction' in op06Command).toBe(false);
      const res = await clientServingOperation(op06Command).getTaskOperation(taskId, 3);
      expect(res.data.kind).toBe('COMMAND');
      expect(res.data.correction).toBeNull();
      expect(res.data.command?.line).toEqual(['./mvnw', '-q', 'test']);
    });

    it('4. accepts 0.7.0-draft CHANGE_SET with correction: null', async () => {
      const res = await clientServingOperation({ ...op06ChangeSet, correction: null }).getTaskOperation(
        taskId,
        1,
      );
      expect(res.data.kind).toBe('CHANGE_SET');
      expect(res.data.correction).toBeNull();
    });

    it('5. accepts 0.7.0-draft DELETION with correction: null', async () => {
      const res = await clientServingOperation({ ...op06Deletion, correction: null }).getTaskOperation(
        taskId,
        2,
      );
      expect(res.data.kind).toBe('DELETION');
      expect(res.data.correction).toBeNull();
    });

    it('6. accepts 0.7.0-draft COMMAND with correction: null', async () => {
      const res = await clientServingOperation({ ...op06Command, correction: null }).getTaskOperation(
        taskId,
        3,
      );
      expect(res.data.kind).toBe('COMMAND');
      expect(res.data.correction).toBeNull();
    });

    it('7. accepts 0.7.0-draft CORRECTION originated by VERIFICATION', async () => {
      const res = await clientServingOperation({
        ...op06Command,
        id: '07a1b2c3-0007-4000-8000-000000000007',
        number: 7,
        kind: 'CORRECTION',
        command: null,
        correction: {
          source: 'VERIFICATION',
          cause: 'LoginTest fails with 401 when test tokens omit exp.',
          title: 'Add expiry claim to test tokens',
          description: 'Populate exp on fixture JWTs without weakening the filter.',
          files: ['src/test/LoginTest.java'],
        },
      }).getTaskOperation(taskId, 7);
      expect(res.data.kind).toBe('CORRECTION');
      expect(res.data.correction?.source).toBe('VERIFICATION');
      expect(res.data.correction?.files).toEqual(['src/test/LoginTest.java']);
    });

    it('8. accepts 0.7.0-draft CORRECTION originated by REVIEW', async () => {
      const res = await clientServingOperation({
        ...op06Command,
        id: '07a1b2c3-0008-4000-8000-000000000008',
        number: 8,
        kind: 'CORRECTION',
        command: null,
        correction: {
          source: 'REVIEW',
          cause: 'Malformed JWT header throws 500 instead of returning 401.',
          title: 'Catch malformed JWT header',
          description: 'Treat unparseable tokens as invalid credentials.',
          files: ['src/LoginFilter.java'],
        },
      }).getTaskOperation(taskId, 8);
      expect(res.data.kind).toBe('CORRECTION');
      expect(res.data.correction?.source).toBe('REVIEW');
    });

    it('9. parses CORRECTION missing correction property with correction normalized to null (fail-closed in approval evaluator)', async () => {
      const res = await clientServingOperation({
        ...op06Command,
        number: 9,
        kind: 'CORRECTION',
        command: null,
      }).getTaskOperation(taskId, 9);
      expect(res.data.kind).toBe('CORRECTION');
      expect(res.data.correction).toBeNull();
    });

    it('10. parses CORRECTION with correction: null (fail-closed in approval evaluator)', async () => {
      const res = await clientServingOperation({
        ...op06Command,
        number: 10,
        kind: 'CORRECTION',
        command: null,
        correction: null,
      }).getTaskOperation(taskId, 10);
      expect(res.data.kind).toBe('CORRECTION');
      expect(res.data.correction).toBeNull();
    });

    it('11. rejects CORRECTION whose correction object is missing required fields (e.g. cause)', async () => {
      await expect(
        clientServingOperation({
          ...op06Command,
          number: 11,
          kind: 'CORRECTION',
          command: null,
          correction: {
            source: 'VERIFICATION',
            title: 'Missing cause field',
            description: 'Missing required cause must fail schema validation.',
            files: [],
          },
        }).getTaskOperation(taskId, 11),
      ).rejects.toMatchObject({ kind: 'CONTRACT_MISMATCH' });
    });

    it('12. parses unknown future operation kind without crashing so GUI can fail-closed', async () => {
      const res = await clientServingOperation({
        ...op06Command,
        number: 12,
        kind: 'FUTURE_OPERATION_KIND',
        command: null,
      }).getTaskOperation(taskId, 12);
      expect(res.data.kind).toBe('FUTURE_OPERATION_KIND');
      expect(res.data.correction).toBeNull();
    });

    it('propagates 404 NOT_FOUND on GET /tasks/{id}/reviews against 0.6.0-draft server without mock fallback', async () => {
      await expect(
        clientServingOperation(op06ChangeSet, 404).listTaskReviews(taskId),
      ).rejects.toMatchObject({ kind: 'NOT_FOUND', status: 404 });
    });
  });

  describe('OpenAPI 0.7.0-draft Stage 10 contract coverage (execute, replan, debug, executions/log, commands, analyses)', () => {
    const projectId = '3f0c1f8e-2d4b-4c55-9a43-7f0b8f1d2a10';
    const taskId = '9b2e4c11-5d0a-4f7e-8a3b-1c2d3e4f5a6b';
    const executionId = 'e1112222-3333-4444-8555-666677778888';
    const analysisId = 'a1112222-3333-4444-8555-666677778888';

    const rawExecution = {
      id: executionId,
      taskId,
      number: 2,
      planVersion: 3,
      state: 'SUCCEEDED',
      startedAt: '2026-12-24T12:00:00Z',
      finishedAt: '2026-12-24T12:02:15Z',
      steps: [
        {
          index: 1,
          origin: 'PLAN',
          title: 'Add JWT verifier filter',
          description: 'Introduce stateless token verification filter',
          files: ['src/SecurityConfig.java', 'src/JwtFilter.java'],
          state: 'SUCCEEDED',
          startedAt: '2026-12-24T12:00:01Z',
          finishedAt: '2026-12-24T12:00:45Z',
          summary: 'Applied filter and config changes',
        },
        {
          index: 2,
          origin: 'DOCUMENTATION',
          title: 'Document JWT header requirements',
          description: null,
          files: ['docs/auth.md'],
          state: 'SUCCEEDED',
          startedAt: '2026-12-24T12:00:46Z',
          finishedAt: '2026-12-24T12:01:10Z',
          summary: 'Updated auth documentation',
        },
        {
          index: 3,
          origin: 'CORRECTION',
          title: 'Fix expired token test fixture',
          description: 'Add exp claim to test JWTs',
          files: ['src/test/JwtFilterTest.java'],
          state: 'SUCCEEDED',
          startedAt: '2026-12-24T12:01:12Z',
          finishedAt: '2026-12-24T12:02:10Z',
          summary: 'Verification suite passed',
        },
      ],
    };

    const rawTask = {
      id: taskId,
      projectId,
      request: 'Implement JWT authentication',
      state: 'PLANNING',
      pendingApproval: null,
      progress: { completedSteps: 0, totalSteps: 3, currentStep: null },
      failure: null,
      createdAt: '2026-12-24T11:50:00Z',
      updatedAt: '2026-12-24T12:05:00Z',
    };

    it('supports executeTask (201 + 409 WRITE_NOT_ALLOWED), replanTask (200), and debugTask (200)', async () => {
      let executeAttempt = 0;
      const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
        const url = typeof input === 'string' ? input : input.toString();
        const method = init?.method ?? 'GET';

        if (method === 'POST' && url === `/api/v1/tasks/${taskId}/execute`) {
          executeAttempt += 1;
          expect(init?.body).toBeUndefined();
          if (executeAttempt === 1) {
            return new Response(
              JSON.stringify({
                type: 'https://docgen.local/problems/write-not-allowed',
                title: 'Conflict',
                status: 409,
                detail: 'Repository writes are disabled for this project.',
                code: 'WRITE_NOT_ALLOWED',
              }),
              { status: 409, headers: { 'Content-Type': 'application/problem+json' } },
            );
          }
          return jsonResponse(rawExecution, 201);
        }
        if (method === 'POST' && url === `/api/v1/tasks/${taskId}/replan`) {
          expect(init?.body).toBeUndefined();
          return jsonResponse({ ...rawTask, state: 'PLANNING' }, 200);
        }
        if (method === 'POST' && url === `/api/v1/tasks/${taskId}/debug`) {
          expect(init?.body).toBeUndefined();
          return jsonResponse({ ...rawTask, state: 'EXECUTING' }, 200);
        }
        throw new Error(`Unexpected request: ${method} ${url}`);
      });

      const client = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        fetchMock,
      );

      await expect(client.executeTask(taskId)).rejects.toMatchObject({
        kind: 'CONFLICT',
        status: 409,
        code: 'WRITE_NOT_ALLOWED',
      });

      const execRes = await client.executeTask(taskId);
      expect(execRes.data.id).toBe(executionId);
      expect(execRes.data.number).toBe(2);
      expect(execRes.data.planVersion).toBe(3);
      expect(execRes.data.steps.map((s) => s.origin)).toEqual([
        'PLAN',
        'DOCUMENTATION',
        'CORRECTION',
      ]);

      const replanRes = await client.replanTask(taskId);
      expect(replanRes.data.status).toBe('PLANNING');

      const debugRes = await client.debugTask(taskId);
      expect(debugRes.data.status).toBe('EXECUTING');
    });

    it('migrates executions list and detail to per-task /tasks/{id}/executions, /executions/{id}, and /log?after= cursor', async () => {
      const requestedUrls: string[] = [];
      const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
        const url = typeof input === 'string' ? input : input.toString();
        const method = init?.method ?? 'GET';
        requestedUrls.push(`${method} ${url}`);

        if (method === 'GET' && url === '/api/v1/tasks') {
          return jsonResponse({ items: [rawTask], nextCursor: null });
        }
        if (method === 'GET' && url === `/api/v1/tasks/${taskId}/executions`) {
          return jsonResponse([rawExecution]);
        }
        if (method === 'GET' && url === `/api/v1/executions/${executionId}`) {
          return jsonResponse(rawExecution);
        }
        if (method === 'GET' && url === `/api/v1/executions/${executionId}/log?limit=500`) {
          return jsonResponse([
            {
              sequence: 1,
              level: 'INFO',
              message: 'Execution #2 started for Plan v3',
              at: '2026-12-24T12:00:00Z',
            },
            {
              sequence: 2,
              level: 'WARN',
              message: 'Retrying verification check',
              at: '2026-12-24T12:01:00Z',
            },
          ]);
        }
        if (method === 'GET' && url === `/api/v1/executions/${executionId}/log?after=2&limit=200`) {
          return jsonResponse([
            {
              sequence: 3,
              level: 'INFO',
              message: 'Verification command exited 0',
              at: '2026-12-24T12:02:10Z',
            },
          ]);
        }
        if (method === 'GET' && url === `/api/v1/tasks/${taskId}`) {
          return jsonResponse(rawTask);
        }
        throw new Error(`Unexpected request: ${method} ${url}`);
      });

      const client = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        fetchMock,
      );

      const listRes = await client.listExecutions();
      expect(listRes.data).toHaveLength(1);
      expect(listRes.data[0]?.number).toBe(2);
      expect(listRes.data[0]?.planVersion).toBe(3);
      expect(requestedUrls).not.toContain('GET /api/v1/executions');

      const detailRes = await client.getExecution(executionId);
      expect(detailRes.data.number).toBe(2);
      expect(detailRes.data.planVersion).toBe(3);
      expect(detailRes.data.steps[1]?.origin).toBe('DOCUMENTATION');
      expect(detailRes.data.steps[1]?.files).toEqual(['docs/auth.md']);
      expect(detailRes.data.steps[2]?.origin).toBe('CORRECTION');
      expect(detailRes.data.logs).toHaveLength(2);
      expect(detailRes.data.logs[1]?.sequence).toBe(2);

      const incrementalRes = await client.getExecutionLog(executionId, { after: 2, limit: 200 });
      expect(incrementalRes.data).toHaveLength(1);
      expect(incrementalRes.data[0]?.sequence).toBe(3);
      expect(incrementalRes.data[0]?.message).toBe('Verification command exited 0');
    });

    it('parses read-only GET /projects/{id}/commands CommandPolicy', async () => {
      const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
        const url = typeof input === 'string' ? input : input.toString();
        const method = init?.method ?? 'GET';
        if (method === 'GET' && url === `/api/v1/projects/${projectId}/commands`) {
          return jsonResponse({
            enabled: true,
            commands: [
              {
                name: 'test',
                line: ['./mvnw', '-q', 'test'],
                timeoutSeconds: 300,
                verification: true,
                preapproved: true,
                createdAt: '2026-12-20T10:00:00Z',
                updatedAt: '2026-12-24T09:00:00Z',
              },
              {
                name: 'lint',
                line: ['npm', 'run', 'lint'],
                timeoutSeconds: 120,
                verification: false,
                preapproved: false,
                createdAt: '2026-12-20T10:05:00Z',
                updatedAt: '2026-12-24T09:05:00Z',
              },
            ],
          });
        }
        throw new Error(`Unexpected request: ${method} ${url}`);
      });

      const client = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        fetchMock,
      );

      const policy = await client.getProjectCommands(projectId);
      expect(policy.data.enabled).toBe(true);
      expect(policy.data.commands).toHaveLength(2);
      expect(policy.data.commands[0]).toMatchObject({
        name: 'test',
        line: ['./mvnw', '-q', 'test'],
        timeoutSeconds: 300,
        verification: true,
        preapproved: true,
      });
    });

    it('supports AI Analyses lifecycle (list, start + 409 INVALID_STATE, detail with report.context, cancel 202)', async () => {
      let startCalls = 0;
      const summaryRun = {
        id: analysisId,
        projectId,
        model: 'qwen3:8b',
        state: 'RUNNING',
        progress: { stage: 'summarizing', percent: 45 },
        report: null,
        failure: null,
        createdAt: '2026-12-24T12:10:00Z',
        startedAt: '2026-12-24T12:10:01Z',
        finishedAt: null,
      };
      const completedRun = {
        ...summaryRun,
        state: 'SUCCEEDED',
        progress: null,
        finishedAt: '2026-12-24T12:11:30Z',
        report: {
          id: 'rep-001',
          projectId,
          operationId: 'op-an-001',
          createdAt: '2026-12-24T12:11:30Z',
          model: 'qwen3:8b',
          promptVersion: '2',
          narrative: {
            summary: 'Modular Java backend paired with a local React GUI.',
            architecture: 'Backend serves REST + SSE while the Python engine isolates LLM calls.',
            components: [
              {
                name: 'docgen-backend',
                description: 'Orchestrates tasks, approvals, and policy checks.',
                paths: ['docgen-backend/'],
              },
            ],
            observations: ['Commands require explicit CLI declaration.'],
          },
          facts: {
            languages: [{ name: 'Java', files: 40, lines: 4200 }],
            manifests: [
              {
                path: 'pom.xml',
                ecosystem: 'maven',
                name: 'docgen',
                version: '0.2.0',
                dependencies: [],
                error: null,
              },
            ],
            technologies: [{ name: 'Java', evidence: ['pom.xml'] }],
          },
          analyzedFiles: ['pom.xml', 'README.md'],
          chunks: 1,
          context: {
            included: [
              { path: 'pom.xml', bytes: 1420, redactions: 0 },
              { path: 'README.md', bytes: 2150, redactions: 1 },
            ],
            excluded: [{ path: '.env', reason: 'SENSITIVE_FILE' }],
            bytes: 3570,
            truncated: false,
            redactions: 1,
          },
        },
      };

      const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
        const url = typeof input === 'string' ? input : input.toString();
        const method = init?.method ?? 'GET';

        if (method === 'GET' && url === `/api/v1/projects/${projectId}/analyses`) {
          return jsonResponse([summaryRun]);
        }
        if (method === 'POST' && url === `/api/v1/projects/${projectId}/analyses`) {
          startCalls += 1;
          if (startCalls === 1) {
            expect(init?.body).toBe(JSON.stringify({ model: 'qwen3:8b' }));
            return jsonResponse({ ...summaryRun, state: 'PENDING', progress: null }, 201);
          }
          return new Response(
            JSON.stringify({
              type: 'https://docgen.local/problems/invalid-state',
              title: 'Conflict',
              status: 409,
              detail: 'An analysis is already running for this project.',
              code: 'INVALID_STATE',
            }),
            { status: 409, headers: { 'Content-Type': 'application/problem+json' } },
          );
        }
        if (method === 'GET' && url === `/api/v1/projects/${projectId}/analyses/${analysisId}`) {
          return jsonResponse(completedRun);
        }
        if (
          method === 'POST' &&
          url === `/api/v1/projects/${projectId}/analyses/${analysisId}/cancel`
        ) {
          return jsonResponse({ ...summaryRun, state: 'CANCELLED' }, 202);
        }
        throw new Error(`Unexpected request: ${method} ${url}`);
      });

      const client = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        fetchMock,
      );

      const listed = await client.listProjectAnalyses(projectId);
      expect(listed.data).toHaveLength(1);
      expect(listed.data[0]?.report).toBeNull();

      const started = await client.startProjectAnalysis(projectId, { model: 'qwen3:8b' });
      expect(started.data.state).toBe('PENDING');

      await expect(client.startProjectAnalysis(projectId)).rejects.toMatchObject({
        kind: 'CONFLICT',
        status: 409,
        code: 'INVALID_STATE',
      });

      const detail = await client.getProjectAnalysis(projectId, analysisId);
      expect(detail.data.state).toBe('SUCCEEDED');
      expect(detail.data.report?.context.redactions).toBe(1);
      expect(detail.data.report?.context.excluded).toEqual([
        { path: '.env', reason: 'SENSITIVE_FILE' },
      ]);

      const cancelled = await client.cancelProjectAnalysis(projectId, analysisId);
      expect(cancelled.data.state).toBe('CANCELLED');
    });

    it('P2-01: traverses multi-page task cursors (25, 26, >100 tasks), deduplicates, guards repeated cursors, bounds concurrency (<=6), handles errors/aborts, and supports direct taskId lookup without scanning pages', async () => {
      const makeRawTask = (idx: number, proj = projectId) => ({
        id: `task-${idx}`,
        projectId: proj,
        request: `Task number ${idx}`,
        state: 'COMPLETED',
        pendingApproval: null,
        progress: { completedSteps: 1, totalSteps: 1, currentStep: null },
        failure: null,
        createdAt: '2026-12-24T10:00:00Z',
        updatedAt: '2026-12-24T10:00:00Z',
      });
      const makeRawExec = (idx: number, execId = `exec-${idx}`) => ({
        id: execId,
        taskId: `task-${idx}`,
        number: 1,
        planVersion: 1,
        state: 'SUCCEEDED',
        startedAt: `2026-12-24T10:${String(idx % 60).padStart(2, '0')}:00Z`,
        finishedAt: `2026-12-24T10:${String(idx % 60).padStart(2, '0')}:30Z`,
        steps: [],
      });

      // 1. Direct taskId lookup for Task #26 (page 2) never calls GET /api/v1/tasks list or legacy /api/v1/executions
      const directUrls: string[] = [];
      const directClient = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        vi.fn<typeof fetch>(async (input) => {
          const url = typeof input === 'string' ? input : input.toString();
          directUrls.push(url);
          if (url === '/api/v1/tasks/task-26') return jsonResponse(makeRawTask(26));
          if (url === '/api/v1/tasks/task-26/executions') return jsonResponse([makeRawExec(26)]);
          if (url === '/api/v1/tasks/missing-task') {
            return new Response(
              JSON.stringify({ status: 404, title: 'Not Found', code: 'TASK_NOT_FOUND', detail: 'Task missing' }),
              { status: 404, headers: { 'Content-Type': 'application/problem+json' } },
            );
          }
          throw new Error(`Unexpected direct URL: ${url}`);
        }),
      );

      const task26Res = await directClient.listExecutions({ taskId: 'task-26' });
      expect(task26Res.data.map((e) => e.id)).toEqual(['exec-26']);
      expect(directUrls).toEqual(['/api/v1/tasks/task-26', '/api/v1/tasks/task-26/executions']);
      // Incompatible projectId filter with explicit taskId returns empty
      const mismatchedProject = await directClient.listExecutions({
        taskId: 'task-26',
        projectId: 'other-project',
      });
      expect(mismatchedProject.data).toEqual([]);
      // Nonexistent taskId propagates 404 NOT_FOUND distinctly from empty executions
      await expect(directClient.listExecutions({ taskId: 'missing-task' })).rejects.toMatchObject({
        kind: 'NOT_FOUND',
        status: 404,
      });

      // 2. 105 tasks across 3 pages + duplicate execution + concurrency check (<= 6 in flight)
      let inFlight = 0;
      let maxInFlight = 0;
      const requestedListUrls: string[] = [];
      const multiPageClient = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        vi.fn<typeof fetch>(async (input) => {
          const url = typeof input === 'string' ? input : input.toString();
          if (url === '/api/v1/executions') {
            throw new Error('Legacy /api/v1/executions must never be called');
          }
          if (url.startsWith('/api/v1/tasks') && !url.includes('/executions')) {
            requestedListUrls.push(url);
            const parsed = new URL(url, 'http://localhost');
            const cursor = parsed.searchParams.get('cursor');
            if (!cursor) {
              return jsonResponse({
                items: Array.from({ length: 25 }, (_, i) => makeRawTask(i + 1)),
                nextCursor: 'cursor-p2',
              });
            }
            if (cursor === 'cursor-p2') {
              return jsonResponse({
                items: Array.from({ length: 50 }, (_, i) => makeRawTask(i + 26)),
                nextCursor: 'cursor-p3',
              });
            }
            // Page 3 includes a repeated cursor in test #3, here terminates cleanly with null
            return jsonResponse({
              items: Array.from({ length: 30 }, (_, i) => makeRawTask(i + 76)),
              nextCursor: null,
            });
          }
          const match = /\/api\/v1\/tasks\/task-(\d+)\/executions$/.exec(url);
          if (match) {
            const num = Number(match[1]);
            inFlight += 1;
            maxInFlight = Math.max(maxInFlight, inFlight);
            await new Promise((r) => setTimeout(r, 1));
            inFlight -= 1;
            if (num === 26 || num === 105) {
              // Return duplicate execution id on task 105 to verify deduplication
              return jsonResponse(
                num === 105
                  ? [makeRawExec(105, 'exec-105'), makeRawExec(105, 'exec-105')]
                  : [makeRawExec(26, 'exec-26')],
              );
            }
            return jsonResponse([]);
          }
          throw new Error(`Unexpected URL: ${url}`);
        }),
      );

      const fullHistory = await multiPageClient.listExecutions();
      expect(fullHistory.data.map((e) => e.id).sort()).toEqual(['exec-105', 'exec-26']);
      expect(requestedListUrls).toHaveLength(3);
      expect(maxInFlight).toBeLessThanOrEqual(6);

      // 3. Repeated cursor guard prevents infinite loop
      let repeatedCursorCalls = 0;
      const loopGuardClient = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        vi.fn<typeof fetch>(async (input) => {
          const url = typeof input === 'string' ? input : input.toString();
          if (url.startsWith('/api/v1/tasks') && !url.includes('/executions')) {
            repeatedCursorCalls += 1;
            return jsonResponse({ items: [makeRawTask(1)], nextCursor: 'stuck-cursor' });
          }
          return jsonResponse([makeRawExec(1)]);
        }),
      );
      const guarded = await loopGuardClient.listExecutions();
      expect(guarded.data).toHaveLength(1);
      expect(repeatedCursorCalls).toBe(2);

      // 4. Intermediate page error propagates explicitly (never silently truncates)
      const failingPageClient = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        vi.fn<typeof fetch>(async (input) => {
          const url = typeof input === 'string' ? input : input.toString();
          if (url.includes('cursor=bad-p2')) {
            return new Response(
              JSON.stringify({ status: 500, title: 'Server Error', detail: 'DB unavailable' }),
              { status: 500, headers: { 'Content-Type': 'application/problem+json' } },
            );
          }
          return jsonResponse({ items: [makeRawTask(1)], nextCursor: 'bad-p2' });
        }),
      );
      await expect(failingPageClient.listExecutions()).rejects.toMatchObject({
        kind: 'SERVER_ERROR',
        status: 500,
      });

      // 5. AbortSignal cancels pagination immediately
      const abortController = new AbortController();
      abortController.abort();
      await expect(
        multiPageClient.listExecutions(undefined, abortController.signal),
      ).rejects.toThrow(/aborted/i);
    });

    it('P2-02: drains >500 persisted execution log lines across multiple pages in ascending sequence order', async () => {
      const requestedLogUrls: string[] = [];
      const fetchMock = vi.fn<typeof fetch>(async (input) => {
        const url = typeof input === 'string' ? input : input.toString();
        if (url === `/api/v1/executions/${executionId}`) {
          return jsonResponse(rawExecution);
        }
        if (url === `/api/v1/tasks/${taskId}`) {
          return jsonResponse(rawTask);
        }
        if (url === `/api/v1/executions/${executionId}/log?limit=500`) {
          requestedLogUrls.push(url);
          return jsonResponse(
            Array.from({ length: 500 }, (_, i) => ({
              sequence: i + 1,
              level: 'INFO',
              message: `Log line ${i + 1}`,
              at: '2026-12-24T12:00:00Z',
            })),
          );
        }
        if (url === `/api/v1/executions/${executionId}/log?after=500&limit=500`) {
          requestedLogUrls.push(url);
          return jsonResponse(
            Array.from({ length: 25 }, (_, i) => ({
              sequence: 501 + i,
              level: 'INFO',
              message: `Log line ${501 + i}`,
              at: '2026-12-24T12:01:00Z',
            })),
          );
        }
        throw new Error(`Unexpected URL: ${url}`);
      });

      const client = createDocGenClient(
        { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
        fetchMock,
      );
      const detail = await client.getExecution(executionId);
      expect(requestedLogUrls).toEqual([
        `/api/v1/executions/${executionId}/log?limit=500`,
        `/api/v1/executions/${executionId}/log?after=500&limit=500`,
      ]);
      expect(detail.data.logs).toHaveLength(525);
      expect(detail.data.logs[0]?.sequence).toBe(1);
      expect(detail.data.logs[524]?.sequence).toBe(525);
    });
  });
});

