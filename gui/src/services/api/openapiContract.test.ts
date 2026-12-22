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
});
