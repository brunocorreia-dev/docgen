import { describe, expect, it, vi } from 'vitest';
import { RegisterProjectInputSchema } from '@/types/domain';
import { DEMO_TASK_DETAILS } from '@/services/mocks/demoFixtures';
import { createDocGenClient } from './docgenClient';

describe('RegisterProjectInputSchema', () => {
  it('accepts absolute UNIX and Windows repository paths', () => {
    expect(
      RegisterProjectInputSchema.safeParse({
        name: 'docgen',
        repositoryPath: '/workspace/docgen',
      }).success,
    ).toBe(true);

    expect(
      RegisterProjectInputSchema.safeParse({
        name: 'docgen-win',
        repositoryPath: 'C:\\projects\\docgen',
      }).success,
    ).toBe(true);
  });

  it('rejects relative paths and parent traversal segments', () => {
    expect(
      RegisterProjectInputSchema.safeParse({
        name: 'bad-relative',
        repositoryPath: 'relative/repo',
      }).success,
    ).toBe(false);

    expect(
      RegisterProjectInputSchema.safeParse({
        name: 'bad-traversal',
        repositoryPath: '/workspace/../etc',
      }).success,
    ).toBe(false);
  });
});

describe('createDocGenClient', () => {
  it('sends query filters and explicit confirmation payloads in live mode', async () => {
    const sampleTask = DEMO_TASK_DETAILS['TSK-042']!;
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(
        new Response(JSON.stringify([]), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        }),
      )
      .mockResolvedValueOnce(
        new Response(JSON.stringify({ ...sampleTask, status: 'APPROVED' }), {
          status: 200,
          headers: { 'Content-Type': 'application/json' },
        }),
      );

    const client = createDocGenClient(
      { baseUrl: 'http://127.0.0.1:8080', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchMock,
    );

    await client.listTasks({
      projectId: 'proj-docgen-core',
      status: 'WAITING_APPROVAL',
      query: 'REST',
    });

    expect(fetchMock).toHaveBeenNthCalledWith(
      1,
      'http://127.0.0.1:8080/api/v1/tasks?projectId=proj-docgen-core&status=WAITING_APPROVAL&q=REST',
      expect.objectContaining({ method: 'GET' }),
    );

    const approved = await client.approveTask('TSK-042', { note: 'Reviewed plan' });
    expect(approved.source).toBe('live');
    expect(approved.data.status).toBe('APPROVED');
    expect(fetchMock).toHaveBeenNthCalledWith(
      2,
      'http://127.0.0.1:8080/api/v1/tasks/TSK-042/approve',
      expect.objectContaining({
        method: 'POST',
        body: JSON.stringify({ confirmed: true, note: 'Reviewed plan' }),
      }),
    );
  });

  it('isolates in-memory mutations per demo client instance and enforces allowed transitions', async () => {
    const clientA = createDocGenClient({
      baseUrl: 'http://127.0.0.1:8080',
      dataMode: 'demo',
      requestTimeoutMs: 5_000,
    });
    const clientB = createDocGenClient({
      baseUrl: 'http://127.0.0.1:8080',
      dataMode: 'demo',
      requestTimeoutMs: 5_000,
    });

    const created = await clientA.registerProject({
      name: 'payments-core',
      repositoryPath: '/workspace/payments-core',
    });
    expect(created.source).toBe('demo');
    expect(created.data.analysisStatus).toBe('NOT_ANALYZED');

    // Duplicate repository path must fail with 409 CONFLICT
    await expect(
      clientA.registerProject({
        name: 'payments-dup',
        repositoryPath: '/workspace/payments-core',
      }),
    ).rejects.toMatchObject({ kind: 'CONFLICT', code: 'REPOSITORY_ALREADY_REGISTERED' });

    // Second demo instance remains unaffected by mutations on first instance
    const listB = await clientB.listProjects();
    expect(listB.data.find((p) => p.name === 'payments-core')).toBeUndefined();

    // Approving a task in WAITING_APPROVAL transitions cleanly and disables repeat approval
    const approved = await clientA.approveTask('TSK-042', { note: 'Looks solid' });
    expect(approved.data.status).toBe('APPROVED');
    expect(approved.data.allowedActions.canApprove).toBe(false);

    await expect(clientA.approveTask('TSK-042')).rejects.toMatchObject({
      kind: 'CONFLICT',
      code: 'INVALID_TASK_TRANSITION',
    });
  });
});
