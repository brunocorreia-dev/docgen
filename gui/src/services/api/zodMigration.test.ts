import { describe, expect, it, vi } from 'vitest';
import { ZodError, z } from 'zod';
import { classifyAnalysisPollingError } from '@/features/architecture/analysisPolling';
import { createDocGenClient } from '@/services/api/docgenClient';
import { isApiError } from '@/services/api/errors';
import { HttpClient } from '@/services/api/httpClient';
import {
  OpenApiApprovalDecisionSchema,
  OpenApiExecutionSchema,
  OpenApiExecutionStepSchema,
  OpenApiNoteCreateSchema,
  OpenApiNoteUpdateSchema,
  OpenApiProjectInspectionSchema,
  OpenApiProjectSchema,
  OpenApiRejectionDecisionSchema,
  OpenApiTaskCreateSchema,
  OpenApiTaskSchema,
  OpenApiVaultConnectSchema,
} from '@/services/api/openapiAdapters';
import { extractLaunchCodeFromHash } from '@/services/api/session';
import {
  CreateMemoryNoteInputSchema,
  RealtimeEventSchema,
  RegisterProjectInputSchema,
  SettingItemSchema,
  TaskOperationDetailSchema,
  TaskOperationSchema,
  UpdateProjectInputSchema,
} from '@/types/domain';

describe('Zod 4 migration regression suite (preserves Zod 3 contract & validation semantics)', () => {
  it('validates valid project, task, and execution payloads while allowing forward-compatible extra fields', () => {
    const project = OpenApiProjectSchema.parse({
      id: '11111111-1111-4111-8111-111111111111',
      name: 'docgen',
      repositoryPath: '/workspace/docgen',
      repositoryWriteAllowed: false,
      createdAt: '2026-12-25T10:00:00Z',
      updatedAt: '2026-12-25T10:00:00Z',
      futureBackendField: 'ignored-safely',
    });
    expect(project.id).toBe('11111111-1111-4111-8111-111111111111');
    expect('futureBackendField' in project).toBe(false);

    const task = OpenApiTaskSchema.parse({
      id: '22222222-2222-4222-8222-222222222222',
      projectId: project.id,
      request: 'Add CI tests',
      model: null,
      state: 'WAITING_APPROVAL',
      activeAgent: 'Planner',
      progress: { completedSteps: 0, totalSteps: 2 },
      pendingApproval: { kind: 'PLAN', version: 1, requestedAt: '2026-12-25T10:01:00Z' },
      failure: null,
      createdAt: '2026-12-25T10:00:00Z',
      updatedAt: '2026-12-25T10:01:00Z',
      unannouncedServerProp: 42,
    });
    expect(task.state).toBe('WAITING_APPROVAL');
    expect(task.model).toBeNull();
    expect(task.failure).toBeNull();

    const execution = OpenApiExecutionSchema.parse({
      id: '33333333-3333-4333-8333-333333333333',
      taskId: task.id,
      number: 1,
      planVersion: 1,
      state: 'RUNNING',
      steps: [],
      startedAt: '2026-12-25T10:02:00Z',
      finishedAt: null,
    });
    expect(execution.steps).toEqual([]);
    expect(execution.finishedAt).toBeNull();
  });

  it('rejects missing required fields and invalid types with populated ZodError.issues', () => {
    const missingReq = OpenApiProjectSchema.safeParse({
      id: '11111111-1111-4111-8111-111111111111',
      name: 'missing-path',
    });
    expect(missingReq.success).toBe(false);
    if (!missingReq.success) {
      expect(missingReq.error).toBeInstanceOf(ZodError);
      expect(missingReq.error.issues.length).toBeGreaterThan(0);
      expect(missingReq.error.issues.some((i) => i.path.includes('repositoryPath'))).toBe(true);
    }

    const wrongType = OpenApiApprovalDecisionSchema.safeParse({
      kind: 'PLAN',
      version: '1',
    });
    expect(wrongType.success).toBe(false);
  });

  it('distinguishes absent, undefined, and null fields and applies defaults identically for 0.6.0 and 0.7.0 operations', () => {
    const baseOp = {
      id: '44444444-4444-4444-8444-444444444444',
      taskId: '22222222-2222-4222-8222-222222222222',
      executionId: '33333333-3333-4333-8333-333333333333',
      number: 1,
      stepIndex: 1,
      kind: 'CHANGE_SET',
      status: 'PROPOSED',
      summary: 'Update README',
      files: [{ action: 'MODIFY', path: 'README.md', added: 2, removed: 1 }],
      command: null,
      warnings: [],
      comment: null,
      createdAt: '2026-12-25T10:03:00Z',
      decidedAt: null,
      finishedAt: null,
    };

    // OpenAPI 0.6.0-draft omits `correction` entirely -> defaults to null.
    const parsed060 = TaskOperationSchema.parse(baseOp);
    expect(parsed060.correction).toBeNull();

    // Explicit undefined also defaults to null.
    const parsedUndefined = TaskOperationSchema.parse({ ...baseOp, correction: undefined });
    expect(parsedUndefined.correction).toBeNull();

    // OpenAPI 0.7.0-draft explicit null stays null.
    const parsed070Null = TaskOperationSchema.parse({ ...baseOp, correction: null });
    expect(parsed070Null.correction).toBeNull();

    // OpenAPI 0.7.0-draft CORRECTION object validates strictly.
    const parsed070Correction = TaskOperationDetailSchema.parse({
      ...baseOp,
      kind: 'CORRECTION',
      files: [],
      diffs: [],
      output: null,
      outputCut: false,
      correction: {
        source: 'VERIFICATION',
        cause: 'Unit test failed',
        title: 'Fix assertion',
        description: 'Align expected return value',
        files: ['src/App.ts'],
      },
    });
    expect(parsed070Correction.correction?.source).toBe('VERIFICATION');

    // OpenApiExecutionStep defaults when omitted (`origin` -> 'PLAN', `files` -> []).
    const parsedStep = OpenApiExecutionStepSchema.parse({
      index: 1,
      title: 'Initial step',
      state: 'PENDING',
    });
    expect(parsedStep.origin).toBe('PLAN');
    expect(parsedStep.files).toEqual([]);
  });

  it('rejects unknown properties on all strict request schemas (z.strictObject)', () => {
    expect(
      OpenApiTaskCreateSchema.safeParse({
        projectId: 'p1',
        request: 'Do work',
        extra: true,
      }).success,
    ).toBe(false);

    expect(
      OpenApiApprovalDecisionSchema.safeParse({
        kind: 'OPERATION',
        version: 2,
        injected: 'nope',
      }).success,
    ).toBe(false);

    expect(
      OpenApiRejectionDecisionSchema.safeParse({
        kind: 'PLAN',
        version: 1,
        comment: 'Needs narrower scope',
        unexpected: 123,
      }).success,
    ).toBe(false);

    expect(
      OpenApiNoteCreateSchema.safeParse({
        category: 'DECISION',
        projectId: 'p1',
        title: 'Title',
        body: 'Body',
        extraField: 'reject',
      }).success,
    ).toBe(false);

    expect(
      OpenApiNoteUpdateSchema.safeParse({
        title: 'Updated',
        baseHash: 'a'.repeat(64),
        rogue: 1,
      }).success,
    ).toBe(false);

    expect(
      OpenApiVaultConnectSchema.safeParse({
        path: '/vault',
        extra: false,
      }).success,
    ).toBe(false);
  });

  it('validates dynamic-key records, empty collections, integer bounds, and rejects Infinity/floats', () => {
    const baseInspection = {
      projectId: '11111111-1111-4111-8111-111111111111',
      repositoryStatus: 'AVAILABLE' as const,
      includedFiles: 0,
      includedBytes: 0,
      truncated: false,
      excluded: {
        total: 3,
        byReason: {
          IGNORED_BY_GITIGNORE: 2,
          BINARY_FILE: 1,
        },
      },
      extensions: [],
      inspectedAt: '2026-12-25T10:00:00Z',
    };

    const inspection = OpenApiProjectInspectionSchema.parse({
      ...baseInspection,
      customDynamicKey: 'ignored-at-object-level',
    });
    expect(inspection.excluded.byReason.IGNORED_BY_GITIGNORE).toBe(2);

    const emptyRecord = OpenApiProjectInspectionSchema.parse({
      ...baseInspection,
      excluded: { total: 0, byReason: {} },
    });
    expect(emptyRecord.excluded.byReason).toEqual({});

    expect(
      OpenApiProjectInspectionSchema.safeParse({
        ...baseInspection,
        includedFiles: Number.POSITIVE_INFINITY,
      }).success,
    ).toBe(false);

    expect(
      OpenApiApprovalDecisionSchema.safeParse({
        kind: 'PLAN',
        version: 1.5,
      }).success,
    ).toBe(false);

    expect(
      OpenApiApprovalDecisionSchema.safeParse({
        kind: 'PLAN',
        version: 0,
      }).success,
    ).toBe(false);
  });

  it('validates SSE event envelopes with dynamic records and default empty payload', () => {
    const withoutPayload = RealtimeEventSchema.parse({
      id: '0000000000000001',
      type: 'stream.reset',
      timestamp: '2026-12-25T10:00:00Z',
      taskId: null,
      executionId: null,
    });
    expect(withoutPayload.payload).toEqual({});

    const withDynamicPayload = RealtimeEventSchema.parse({
      id: '0000000000000002',
      type: 'task.state_changed',
      timestamp: '2026-12-25T10:00:05Z',
      taskId: '22222222-2222-4222-8222-222222222222',
      executionId: null,
      payload: {
        from: 'PLANNING',
        to: 'WAITING_APPROVAL',
        actor: 'AGENT',
        nested: { version: 1, flags: [true, false] },
      },
    });
    expect(withDynamicPayload.payload.to).toBe('WAITING_APPROVAL');
    expect(withDynamicPayload.payload.nested).toEqual({ version: 1, flags: [true, false] });

    // Non-object payload must be rejected.
    expect(
      RealtimeEventSchema.safeParse({
        id: '0000000000000003',
        type: 'task.created',
        timestamp: '2026-12-25T10:00:06Z',
        taskId: null,
        executionId: null,
        payload: 'not-a-record',
      }).success,
    ).toBe(false);
  });

  it('preserves refinements, superRefine custom issues, and union schemas', () => {
    expect(
      RegisterProjectInputSchema.safeParse({
        name: 'bad',
        repositoryPath: '/workspace/../escape',
      }).success,
    ).toBe(false);

    expect(UpdateProjectInputSchema.safeParse({}).success).toBe(false);
    expect(UpdateProjectInputSchema.safeParse({ repositoryWriteAllowed: true }).success).toBe(true);

    expect(
      OpenApiRejectionDecisionSchema.safeParse({
        kind: 'PLAN',
        version: 1,
        comment: 'bad\u202Ebidi',
      }).success,
    ).toBe(false);

    expect(
      OpenApiNoteUpdateSchema.safeParse({
        baseHash: 'a'.repeat(64),
      }).success,
    ).toBe(false);

    const globalWithProject = CreateMemoryNoteInputSchema.safeParse({
      category: 'PREFERENCE',
      projectId: 'proj-1',
      title: 'Formatting preference',
      body: 'Prefer tabs',
    });
    expect(globalWithProject.success).toBe(false);
    if (!globalWithProject.success) {
      expect(globalWithProject.error.issues[0]?.code).toBe('custom');
      expect(globalWithProject.error.issues[0]?.path).toEqual(['projectId']);
    }

    const projectWithoutProject = CreateMemoryNoteInputSchema.safeParse({
      category: 'ARCHITECTURE',
      projectId: null,
      title: 'Module map',
      body: 'Details',
    });
    expect(projectWithoutProject.success).toBe(false);
    if (!projectWithoutProject.success) {
      expect(projectWithoutProject.error.issues[0]?.code).toBe('custom');
      expect(projectWithoutProject.error.issues[0]?.path).toEqual(['projectId']);
    }

    // Union setting values (boolean | string | number)
    const numSetting = SettingItemSchema.parse({
      key: 'max_steps',
      category: 'agents',
      label: 'Max steps',
      description: 'Limit',
      valueType: 'NUMBER',
      value: 12,
      editable: true,
    });
    expect(numSetting.value).toBe(12);
    expect(numSetting.sensitive).toBe(false);
  });

  it('preserves HttpClient CONTRACT_MISMATCH wrapping, Problem Details parsing, session exchange, and polling ZodError classification', async () => {
    const fetchContractMismatch = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ id: 123 }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    );
    const http = new HttpClient({ baseUrl: '', fetchImpl: fetchContractMismatch });

    try {
      await http.request('/api/v1/projects/p1', {
        schema: z.object({ id: z.string() }),
      });
      expect.unreachable('Expected CONTRACT_MISMATCH error');
    } catch (error) {
      expect(isApiError(error)).toBe(true);
      if (isApiError(error)) {
        expect(error.kind).toBe('CONTRACT_MISMATCH');
        expect(error.code).toBe('CONTRACT_VALIDATION_FAILED');
        expect(error.cause).toBeInstanceOf(ZodError);
      }
    }

    // Problem Details API error response preserves code, traceId, and field errors.
    const fetchProblem = vi.fn().mockResolvedValue(
      new Response(
        JSON.stringify({
          title: 'Validation Failed',
          detail: 'Invalid project payload.',
          code: 'VALIDATION_FAILED',
          traceId: 'trace-zod4-check',
          errors: [{ field: 'name', message: 'must not be blank' }],
        }),
        { status: 400, headers: { 'Content-Type': 'application/problem+json' } },
      ),
    );
    const problemClient = new HttpClient({ baseUrl: '', fetchImpl: fetchProblem });
    await expect(problemClient.request('/api/v1/projects', { method: 'POST', body: {} })).rejects.toMatchObject({
      kind: 'VALIDATION_ERROR',
      code: 'VALIDATION_FAILED',
      traceId: 'trace-zod4-check',
      fieldErrors: [{ field: 'name', message: 'must not be blank' }],
    });

    // Session launch code extraction and exchange (204 success & 401 UNAUTHENTICATED) remain intact.
    expect(extractLaunchCodeFromHash('#code=synthetic-code-123')).toBe('synthetic-code-123');
    const fetchSessionOk = vi.fn().mockResolvedValue(new Response(null, { status: 204 }));
    const liveOkClient = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchSessionOk,
    );
    await expect(liveOkClient.createSession('synthetic-code-123')).resolves.toBeUndefined();

    const fetchSession401 = vi.fn().mockResolvedValue(
      new Response(JSON.stringify({ code: 'UNAUTHENTICATED', detail: 'Expired code' }), {
        status: 401,
        headers: { 'Content-Type': 'application/problem+json' },
      }),
    );
    const live401Client = createDocGenClient(
      { baseUrl: '', dataMode: 'live', requestTimeoutMs: 5_000 },
      fetchSession401,
    );
    await expect(live401Client.createSession('expired-code')).rejects.toMatchObject({
      kind: 'UNAUTHORIZED',
      code: 'UNAUTHENTICATED',
    });

    // ZodError classification in analysisPolling continues treating Zod 4 ZodError as definitive.
    const parsedErr = z.object({ a: z.string() }).safeParse({});
    expect(parsedErr.success).toBe(false);
    if (!parsedErr.success) {
      expect(classifyAnalysisPollingError(parsedErr.error)).toBe('definitive');
    }
  });
});
