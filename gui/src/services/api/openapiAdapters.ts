import { z } from 'zod';
import {
  ApprovalKindSchema,
  ExecutionLogLineSchema,
  ExecutionStepOriginSchema,
  MEMORY_CATEGORIES,
  MemoryCategorySchema,
  MemoryNoteOriginSchema,
  MemoryNoteStateSchema,
  MemoryNoteStoreSchema,
  PendingApprovalSchema,
  ProjectAnalysisSchema,
  ProjectCommandPolicySchema,
  RepositoryStatusSchema,
  StartProjectAnalysisInputSchema,
  TaskAgentActivitySchema,
  TaskFailureSchema,
  TaskOperationDetailSchema,
  TaskOperationSchema,
  TaskReviewSchema,
  TaskStatusSchema,
  hasDisallowedCommentCharacters,
  type AffectedFile,
  type ArchitectureComponent,
  type ArchitectureDependency,
  type ArchitectureModule,
  type ArchitectureRelationship,
  type ExecutionDetail,
  type ExecutionLogEntry,
  type ExecutionLogLine,
  type ExecutionStatus,
  type ExecutionStep,
  type ExecutionSummary,
  type MemoryEntryDetail,
  type MemoryEntrySummary,
  type MemoryOverview,
  type ProjectArchitectureView,
  type ProjectDetail,
  type ProjectSummary,
  type SystemHealth,
  type TaskAllowedActions,
  type TaskApprovalRecord,
  type TaskDetail,
  type TaskFailure,
  type TaskHistoryEvent,
  type TaskIssue,
  type TaskOperation,
  type TaskOperationDetail,
  type TaskReview,
  type TaskStatus,
  type TaskStep,
  type TaskSummary,
} from '@/types/domain';

/**
 * Zod schemas and pure normalizers aligned to DocGen's local API contract (`0.6.0-draft` and
 * `0.7.0-draft`, docs/api/openapi.yaml + docs/api/CHANGELOG.md + docs/api/frontend-integration.md).
 *
 * Covers B4 (System, Session, Projects, Tasks, Events), B5 (Memory), B6 (Architecture & Snippets),
 * B7.1 (POST /tasks, GET /agents, GET /tasks/{taskId}/activity), B7.2 (Operations, Executions),
 * and B7.3 (CORRECTION operations, task-scoped Reviews, ExecutionStep.origin, growing totalSteps).
 *
 * Unknown fields sent by future Backend versions are ignored by Zod's default strip behavior
 * per docs/api/api-conventions.md §1.
 */

export const OPENAPI_TASK_ID_PREFIX_PATTERN = /^[0-9a-fA-F-]{1,36}$/;
export const OPENAPI_SHA256_PATTERN = /^[0-9a-f]{64}$/;

export const OpenApiHealthSchema = z.object({
  status: z.enum(['UP']),
});

export const OpenApiVersionInfoSchema = z.object({
  application: z.string(),
  apiContract: z.string(),
  engineContract: z.string(),
});
export type OpenApiVersionInfo = z.infer<typeof OpenApiVersionInfoSchema>;

export const OpenApiComponentStateSchema = z.enum(['UP', 'DOWN', 'DEGRADED', 'DISABLED']);
export type OpenApiComponentState = z.infer<typeof OpenApiComponentStateSchema>;

export const OpenApiComponentStatusSchema = z.object({
  name: z.string(),
  state: OpenApiComponentStateSchema,
  detail: z.string().nullable().optional(),
});

export const OpenApiSystemStatusSchema = z.object({
  overall: z.enum(['UP', 'DEGRADED', 'DOWN']),
  components: z.array(OpenApiComponentStatusSchema),
  projects: z.number().int().min(0),
  activeTasks: z.number().int().min(0),
  checkedAt: z.string(),
});
export type OpenApiSystemStatus = z.infer<typeof OpenApiSystemStatusSchema>;

export const OpenApiProjectSchema = z.object({
  id: z.string(),
  name: z.string(),
  repositoryPath: z.string(),
  repositoryWriteAllowed: z.boolean(),
  createdAt: z.string(),
  updatedAt: z.string(),
});
export type OpenApiProject = z.infer<typeof OpenApiProjectSchema>;

export const OpenApiProjectPageSchema = z.object({
  items: z.array(OpenApiProjectSchema),
  nextCursor: z.string().max(1024).nullable(),
});
export type OpenApiProjectPage = z.infer<typeof OpenApiProjectPageSchema>;

export const OpenApiProjectInspectionSchema = z.object({
  projectId: z.string(),
  repositoryStatus: RepositoryStatusSchema,
  includedFiles: z.number().int().min(0),
  includedBytes: z.number().int().min(0),
  truncated: z.boolean(),
  excluded: z.object({
    total: z.number().int().min(0),
    byReason: z.record(z.string(), z.number().int().min(0)),
  }),
  extensions: z.array(
    z.object({
      extension: z.string(),
      files: z.number().int().min(1),
    }),
  ),
  inspectedAt: z.string(),
});
export type OpenApiProjectInspection = z.infer<typeof OpenApiProjectInspectionSchema>;

export const OpenApiTaskProgressSchema = z.object({
  completedSteps: z.number().int().min(0),
  totalSteps: z.number().int().min(0).nullable(),
  currentStep: z.string().nullable().optional(),
});

export const OpenApiTaskSchema = z.object({
  id: z.string(),
  projectId: z.string(),
  request: z.string(),
  model: z.string().nullable().optional(),
  state: TaskStatusSchema,
  pendingApproval: PendingApprovalSchema.nullable().optional(),
  progress: OpenApiTaskProgressSchema,
  failure: TaskFailureSchema.nullable().optional(),
  createdAt: z.string(),
  updatedAt: z.string(),
});
export type OpenApiTask = z.infer<typeof OpenApiTaskSchema>;

export const OpenApiTaskCreateSchema = z.strictObject({
  projectId: z.string().min(1),
  request: z.string().trim().min(1).max(8000),
  model: z.string().trim().min(1).max(200).optional(),
});

export const OpenApiTaskPageSchema = z.object({
  items: z.array(OpenApiTaskSchema),
  nextCursor: z.string().max(1024).nullable(),
});
export type OpenApiTaskPage = z.infer<typeof OpenApiTaskPageSchema>;

export const OpenApiTaskTransitionSchema = z.object({
  from: TaskStatusSchema.nullable(),
  to: TaskStatusSchema,
  reason: z.string().nullable().optional(),
  actor: z.enum(['USER', 'SYSTEM', 'AGENT']),
  at: z.string(),
});
export type OpenApiTaskTransition = z.infer<typeof OpenApiTaskTransitionSchema>;

export const OpenApiAgentActivitySchema = TaskAgentActivitySchema;
export type OpenApiAgentActivity = z.infer<typeof OpenApiAgentActivitySchema>;

export const OpenApiPlanStepSchema = z.object({
  index: z.number().int().min(1),
  title: z.string(),
  description: z.string(),
  files: z.array(z.string()).optional(),
});

export const OpenApiPlanSchema = z.object({
  taskId: z.string(),
  version: z.number().int().min(1),
  summary: z.string(),
  steps: z.array(OpenApiPlanStepSchema),
  risks: z.array(z.string()),
  acceptanceCriteria: z.array(z.string()),
  createdAt: z.string(),
});
export type OpenApiPlan = z.infer<typeof OpenApiPlanSchema>;

export const OpenApiApprovalDecisionSchema = z.strictObject({
  kind: ApprovalKindSchema,
  version: z.number().int().min(1),
});

export const OpenApiRejectionDecisionSchema = z.strictObject({
  kind: ApprovalKindSchema,
  version: z.number().int().min(1),
  comment: z
    .string()
    .trim()
    .min(1, 'Rejection comment must not be blank.')
    .max(4000, 'Rejection comment must be at most 4000 characters.')
    .refine(
      (value) => !hasDisallowedCommentCharacters(value),
      'Rejection comment cannot contain control or invisible formatting characters.',
    ),
});

// --- B7.2 / B7.3 Executions, Operations & Reviews (`0.6.0-draft` / `0.7.0-draft`) ---

export const OpenApiExecutionStepSchema = z.object({
  index: z.number().int().min(1),
  origin: ExecutionStepOriginSchema.optional().default('PLAN'),
  title: z.string(),
  description: z.string().nullable().optional(),
  files: z.array(z.string()).optional().default([]),
  state: z.enum(['PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'SKIPPED']),
  summary: z.string().nullable().optional(),
  startedAt: z.string().nullable().optional(),
  finishedAt: z.string().nullable().optional(),
});
export type OpenApiExecutionStep = z.infer<typeof OpenApiExecutionStepSchema>;

export const OpenApiExecutionSchema = z.object({
  id: z.string(),
  taskId: z.string(),
  number: z.number().int().min(1),
  planVersion: z.number().int().min(1),
  state: z.enum(['RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED']),
  steps: z.array(OpenApiExecutionStepSchema),
  startedAt: z.string(),
  finishedAt: z.string().nullable(),
});
export type OpenApiExecution = z.infer<typeof OpenApiExecutionSchema>;

export const OpenApiOperationSchema = TaskOperationSchema;
export type OpenApiOperation = TaskOperation;

export const OpenApiOperationDetailSchema = TaskOperationDetailSchema;
export type OpenApiOperationDetail = TaskOperationDetail;

export const OpenApiReviewSchema = TaskReviewSchema;
export type OpenApiReview = TaskReview;

// --- B5 Memory Engine (`0.3.0-draft`) ---

export const OpenApiNoteSchema = z.object({
  id: z.string(),
  store: MemoryNoteStoreSchema,
  state: MemoryNoteStateSchema,
  category: MemoryCategorySchema.nullable(),
  projectId: z.string().nullable(),
  title: z.string(),
  origin: MemoryNoteOriginSchema,
  taskId: z.string().nullable(),
  managed: z.boolean(),
  editedOutside: z.boolean(),
  path: z.string().nullable(),
  contentHash: z.string(),
  revisionOf: z.string().nullable(),
  createdAt: z.string(),
  updatedAt: z.string(),
});
export type OpenApiNote = z.infer<typeof OpenApiNoteSchema>;

export const OpenApiNoteDetailSchema = OpenApiNoteSchema.extend({
  body: z.string(),
});
export type OpenApiNoteDetail = z.infer<typeof OpenApiNoteDetailSchema>;

export const OpenApiNotePageSchema = z.object({
  items: z.array(OpenApiNoteSchema),
  nextCursor: z.string().max(1024).nullable(),
});
export type OpenApiNotePage = z.infer<typeof OpenApiNotePageSchema>;

export const OpenApiNoteCreateSchema = z.strictObject({
  category: MemoryCategorySchema,
  projectId: z.string().nullable().optional(),
  title: z.string().trim().min(1).max(200),
  body: z.string().min(1).max(100_000),
});

export const OpenApiNoteUpdateSchema = z
  .strictObject({
    title: z.string().trim().min(1).max(200).optional(),
    body: z.string().min(1).max(100_000).optional(),
    baseHash: z.string().regex(OPENAPI_SHA256_PATTERN, 'baseHash must be a 64-char SHA-256 hex digest.'),
  })
  .refine((val) => val.title !== undefined || val.body !== undefined, {
    error: 'Either title or body must be provided.',
  });

export const OpenApiSearchHitSchema = z.object({
  note: OpenApiNoteSchema,
  score: z.number(),
  snippet: z.string(),
});
export type OpenApiSearchHit = z.infer<typeof OpenApiSearchHitSchema>;

export const OpenApiSearchResultSchema = z.object({
  terms: z.array(z.string()),
  hits: z.array(OpenApiSearchHitSchema),
});
export type OpenApiSearchResult = z.infer<typeof OpenApiSearchResultSchema>;

export const OpenApiVaultSchema = z.object({
  path: z.string(),
  includedFolders: z.array(z.string()),
  connectedAt: z.string(),
  syncedAt: z.string().nullable(),
  available: z.boolean(),
});

export const OpenApiNoteCountsSchema = z.object({
  active: z.number().int().min(0),
  proposed: z.number().int().min(0),
  internal: z.number().int().min(0),
  vault: z.number().int().min(0),
  folders: z.number().int().min(0),
});

export const OpenApiMemoryStatusSchema = z.object({
  vault: OpenApiVaultSchema.nullable(),
  notes: OpenApiNoteCountsSchema,
});
export type OpenApiMemoryStatus = z.infer<typeof OpenApiMemoryStatusSchema>;

export const OpenApiSyncReportSchema = z.object({
  files: z.number().int().min(0),
  added: z.number().int().min(0),
  updated: z.number().int().min(0),
  removed: z.number().int().min(0),
  skipped: z.number().int().min(0),
  truncated: z.boolean(),
  syncedAt: z.string(),
});
export type OpenApiSyncReport = z.infer<typeof OpenApiSyncReportSchema>;

export const OpenApiVaultConnectSchema = z.strictObject({
  path: z.string().trim().min(1).max(4096),
  includedFolders: z.array(z.string().trim().min(1).max(500)).max(20).optional(),
  exportInternalNotes: z.boolean().optional(),
});

export const OpenApiVaultConnectedSchema = z.object({
  status: OpenApiMemoryStatusSchema,
  exported: z.number().int().min(0),
  sync: OpenApiSyncReportSchema,
});
export type OpenApiVaultConnected = z.infer<typeof OpenApiVaultConnectedSchema>;

// --- B6 Knowledge Engine / Architecture & Snippets (`0.4.0-draft`) ---

export const OpenApiModuleSchema = z.object({
  manifest: z.string(),
  directory: z.string(),
  ecosystem: z.enum(['MAVEN', 'GRADLE', 'NPM', 'PYTHON']),
  name: z.string(),
  version: z.string().nullable(),
  parent: z.string().nullable(),
  files: z.number().int().min(0),
  internalDependencies: z.array(z.string()),
  externalDependencies: z.number().int().min(0),
  partial: z.boolean(),
  error: z.string().nullable(),
});
export type OpenApiModule = z.infer<typeof OpenApiModuleSchema>;

export const OpenApiEntryPointSchema = z.object({
  kind: z.enum(['MAIN', 'COMMAND', 'CONTAINER', 'WEB_PAGE']),
  name: z.string(),
  path: z.string(),
  module: z.string().nullable(),
});

export const OpenApiArchitectureDocumentSchema = z.object({
  kind: z.string(),
  path: z.string(),
  title: z.string().nullable(),
});

export const OpenApiAnalysisSummarySchema = z.object({
  id: z.string(),
  createdAt: z.string(),
  model: z.string(),
  summary: z.string(),
  architecture: z.string(),
  components: z.array(
    z.object({
      name: z.string(),
      description: z.string(),
      paths: z.array(z.string()),
    }),
  ),
  observations: z.array(z.string()),
});

export const OpenApiArchitectureSchema = z.object({
  projectId: z.string(),
  generatedAt: z.string(),
  stale: z.boolean(),
  truncated: z.boolean(),
  files: z.number().int().min(0),
  bytes: z.number().int().min(0),
  modules: z.array(OpenApiModuleSchema),
  languages: z.array(
    z.object({
      name: z.string(),
      files: z.number().int().min(1),
      bytes: z.number().int().min(0),
    }),
  ),
  technologies: z.array(
    z.object({
      name: z.string(),
      evidence: z.array(z.string()),
    }),
  ),
  entryPoints: z.array(OpenApiEntryPointSchema),
  documentation: z.array(OpenApiArchitectureDocumentSchema),
  analysis: OpenApiAnalysisSummarySchema.nullable(),
});
export type OpenApiArchitecture = z.infer<typeof OpenApiArchitectureSchema>;

export const OpenApiDependencySchema = z.object({
  module: z.string(),
  name: z.string(),
  version: z.string().nullable(),
  scope: z.string().nullable(),
  target: z.string().nullable(),
});
export type OpenApiDependency = z.infer<typeof OpenApiDependencySchema>;

export const OpenApiDependencyListSchema = z.object({
  projectId: z.string(),
  generatedAt: z.string(),
  stale: z.boolean(),
  truncated: z.boolean(),
  dependencies: z.array(OpenApiDependencySchema),
});
export type OpenApiDependencyList = z.infer<typeof OpenApiDependencyListSchema>;

export const OpenApiSnippetSchema = z.object({
  path: z.string(),
  startLine: z.number().int().min(1),
  endLine: z.number().int().min(1),
  language: z.string().nullable(),
  label: z.string().nullable(),
  text: z.string(),
  tokens: z.number().int().min(1),
  score: z.number(),
});

export const OpenApiSnippetResultSchema = z.object({
  terms: z.array(z.string()),
  snippets: z.array(OpenApiSnippetSchema),
  tokens: z.number().int().min(0),
  partial: z.boolean(),
});
export type OpenApiSnippetResult = z.infer<typeof OpenApiSnippetResultSchema>;

const EXTENSION_STACK_LABELS: Record<string, string> = {
  java: 'Java',
  kt: 'Kotlin',
  ts: 'TypeScript',
  tsx: 'React / TypeScript',
  js: 'JavaScript',
  jsx: 'React',
  py: 'Python',
  go: 'Go',
  rs: 'Rust',
  sql: 'SQL',
  yaml: 'YAML',
  yml: 'YAML',
  md: 'Markdown',
  sh: 'Shell',
  dockerfile: 'Docker',
};

/**
 * Derives allowed human-in-the-loop actions strictly according to
 * docs/api/frontend-integration.md §6 (OpenAPI 0.6.0-draft / 0.7.0-draft).
 */
export function deriveTaskAllowedActions(
  state: TaskStatus,
  failure?: TaskFailure | null,
  options?: { hasPlan?: boolean },
): TaskAllowedActions {
  const isFinal = state === 'COMPLETED' || state === 'CANCELLED' || state === 'FAILED';
  const isRecoverableFailure = state === 'FAILED' && failure?.recoverable === true;
  return {
    canApprove: state === 'WAITING_APPROVAL',
    canReject: state === 'WAITING_APPROVAL',
    canExecute: state === 'APPROVED',
    canCancel: !isFinal,
    canResume: isRecoverableFailure,
    canReplan: isRecoverableFailure && Boolean(options?.hasPlan),
    canDebug:
      state === 'FAILED' &&
      (failure?.code === 'VALIDATION_FAILED' || failure?.code === 'ITERATION_LIMIT'),
  };
}

/**
 * Adapts OpenAPI 0.5.0-draft `GET /api/v1/system/status` (+ optional `/system/version` and `/memory`)
 * into the GUI's `SystemHealth` model.
 *
 * Respects CHANGELOG 0.1.1-draft / 0.3.0-draft:
 * - `DISABLED` components (e.g., optional Python engine or unconnected Obsidian vault) are NOT
 *   failures and never lower `overall` status.
 */
export function normalizeOpenApiSystemStatus(
  status: OpenApiSystemStatus,
  version?: OpenApiVersionInfo | null,
  memoryStatus?: OpenApiMemoryStatus | null,
): SystemHealth {
  const findComponent = (name: string) =>
    status.components.find((component) => component.name === name);

  const db = findComponent('database');
  const modelProvider = findComponent('modelProvider');
  const memory = findComponent('memory');

  const overallStatus: SystemHealth['status'] = status.overall === 'UP' ? 'UP' : 'DEGRADED';

  const providerState: SystemHealth['provider']['status'] =
    modelProvider?.state === 'UP'
      ? 'AVAILABLE'
      : modelProvider?.state === 'DEGRADED'
        ? 'DEGRADED'
        : 'UNAVAILABLE';

  const h2Status: SystemHealth['memory']['operationalH2']['status'] =
    db?.state === 'UP' ? 'HEALTHY' : db?.state === 'DEGRADED' ? 'DEGRADED' : 'UNAVAILABLE';

  const obsidianConnected = memoryStatus
    ? Boolean(memoryStatus.vault)
    : memory?.state === 'UP' || memory?.state === 'DEGRADED';

  const vaultIndexStatus: SystemHealth['memory']['obsidianVault']['indexStatus'] = memoryStatus
    ? !memoryStatus.vault
      ? 'DISCONNECTED'
      : memoryStatus.vault.available
        ? 'INDEXED'
        : 'ERROR'
    : memory?.state === 'UP'
      ? 'INDEXED'
      : memory?.state === 'DEGRADED'
        ? 'ERROR'
        : 'DISCONNECTED';

  const vaultNoteCount = memoryStatus?.vault
    ? memoryStatus.notes.vault + memoryStatus.notes.folders
    : null;

  return {
    status: overallStatus,
    backendVersion: version?.application ?? '0.5.0-draft',
    contractVersion: version?.apiContract ?? null,
    checkedAt: status.checkedAt ?? null,
    components: status.components.map((component) => ({
      name: component.name,
      state: component.state,
      detail: component.detail ?? null,
    })),
    provider: {
      provider: 'ollama',
      status: providerState,
      selectedModel: null,
      installedModelsCount: 0,
      message: modelProvider?.detail ?? null,
    },
    memory: {
      operationalH2: {
        status: h2Status,
        entryCount: memoryStatus ? memoryStatus.notes.internal : 0,
        lastUpdatedAt: memoryStatus?.vault?.syncedAt ?? status.checkedAt,
      },
      obsidianVault: {
        connected: obsidianConnected,
        optional: true,
        vaultPath: memoryStatus?.vault?.path ?? null,
        indexStatus: vaultIndexStatus,
        noteCount: vaultNoteCount,
        includedFolders: memoryStatus?.vault?.includedFolders,
        available: memoryStatus?.vault?.available,
        syncedAt: memoryStatus?.vault?.syncedAt ?? null,
      },
    },
  };
}

function stackFromInspection(inspection?: OpenApiProjectInspection | null): string[] {
  if (!inspection || inspection.extensions.length === 0) return [];
  const seen = new Set<string>();
  const labels: string[] = [];
  for (const item of inspection.extensions.slice(0, 6)) {
    const normalized = item.extension.replace(/^\./, '').toLowerCase();
    const label = EXTENSION_STACK_LABELS[normalized] ?? `.${normalized}`;
    if (!seen.has(label)) {
      seen.add(label);
      labels.push(label);
    }
  }
  return labels;
}

export function normalizeOpenApiProjectSummary(
  project: OpenApiProject,
  inspection?: OpenApiProjectInspection | null,
): ProjectSummary {
  return {
    id: project.id,
    name: project.name,
    repositoryPath: project.repositoryPath,
    repositoryStatus: inspection?.repositoryStatus ?? 'AVAILABLE',
    analysisStatus: inspection ? 'ANALYZED' : 'NOT_ANALYZED',
    detectedStack: stackFromInspection(inspection),
    updatedAt: project.updatedAt,
  };
}

export function normalizeOpenApiProjectDetail(
  project: OpenApiProject,
  inspection?: OpenApiProjectInspection | null,
  options?: { taskCount?: number; activeTaskCount?: number; repositoryUnavailable?: boolean },
): ProjectDetail {
  const summary = normalizeOpenApiProjectSummary(project, inspection);
  const repositoryStatus = options?.repositoryUnavailable
    ? 'MISSING'
    : summary.repositoryStatus;

  // Per CHANGELOG 0.1.1-draft / 0.2.0-draft: `excluded.total` counts excluded paths (an ignored directory counts once),
  // never individual files inside excluded directories.
  const excludedReasons = inspection
    ? Object.entries(inspection.excluded.byReason)
        .map(([reason, count]) => `${reason}: ${count}`)
        .join(', ')
    : '';

  const description = inspection
    ? `Inspected ${inspection.includedFiles} included files (${inspection.includedBytes} bytes); ${inspection.excluded.total} excluded path(s)${excludedReasons ? ` (${excludedReasons})` : ''}${inspection.truncated ? ' [walk truncated at limit]' : ''}.`
    : null;

  const structure = inspection
    ? inspection.extensions.map((ext) => ({
        path: `*.${ext.extension.replace(/^\./, '')}`,
        kind: 'FILE' as const,
        summary: `${ext.files} included file(s) detected by File Guardian`,
      }))
    : [];

  return {
    ...summary,
    repositoryStatus,
    description,
    repositoryWriteAllowed: project.repositoryWriteAllowed,
    createdAt: project.createdAt,
    structure,
    architecture: null,
    inspection: inspection
      ? {
          includedFiles: inspection.includedFiles,
          includedBytes: inspection.includedBytes,
          truncated: inspection.truncated,
          excludedPathsTotal: inspection.excluded.total,
          excludedByReason: inspection.excluded.byReason,
          extensions: inspection.extensions,
          inspectedAt: inspection.inspectedAt,
        }
      : null,
    recentActivity: [],
    taskCount: options?.taskCount ?? 0,
    activeTaskCount: options?.activeTaskCount ?? 0,
  };
}

export function normalizeOpenApiTaskSummary(
  task: OpenApiTask,
  projectNameLookup?: Map<string, string>,
): TaskSummary {
  return {
    id: task.id,
    projectId: task.projectId,
    projectName: projectNameLookup?.get(task.projectId) ?? task.projectId,
    title: task.request,
    model: task.model ?? null,
    status: task.state,
    activeAgent: null,
    updatedAt: task.updatedAt,
  };
}

export function normalizeOpenApiTaskDetail(
  task: OpenApiTask,
  options?: {
    projectName?: string;
    plan?: OpenApiPlan | null;
    transitions?: OpenApiTaskTransition[];
    executions?: OpenApiExecution[];
  },
): TaskDetail {
  const plan = options?.plan ?? null;
  const transitions = options?.transitions ?? [];
  const latestExecution =
    options?.executions && options.executions.length > 0
      ? options.executions[options.executions.length - 1]
      : null;

  const completedSteps = task.progress.completedSteps;
  const planStepByIndex = new Map((plan?.steps ?? []).map((step) => [step.index, step]));

  // When an execution exists, prefer its step list because B7.3 can dynamically append
  // DOCUMENTATION and CORRECTION steps beyond the initial Plan steps.
  const steps: TaskStep[] = latestExecution
    ? latestExecution.steps.map((execStep) => {
        const planStep = planStepByIndex.get(execStep.index);
        const mappedStatus: TaskStep['status'] =
          execStep.state === 'SUCCEEDED' ? 'COMPLETED' : execStep.state;
        const agentForOrigin: TaskStep['agent'] =
          execStep.origin === 'DOCUMENTATION'
            ? 'Documenter'
            : execStep.origin === 'CORRECTION'
              ? 'Executor'
              : 'Executor';
        return {
          id: `${task.id}-exec-${latestExecution.number}-step-${execStep.index}`,
          order: execStep.index,
          origin: execStep.origin,
          title: execStep.title,
          description:
            execStep.description ??
            planStep?.description ??
            execStep.summary ??
            'Execution step managed by DocGen.',
          files: execStep.files.length > 0 ? execStep.files : planStep?.files,
          agent: agentForOrigin,
          status: mappedStatus,
          durationMs:
            execStep.startedAt && execStep.finishedAt
              ? Math.max(0, Date.parse(execStep.finishedAt) - Date.parse(execStep.startedAt))
              : null,
        };
      })
    : plan
      ? plan.steps.map((step) => {
          let status: TaskStep['status'] = 'PENDING';
          if (step.index <= completedSteps) {
            status = 'COMPLETED';
          } else if (
            step.index === completedSteps + 1 &&
            (task.state === 'EXECUTING' || task.state === 'VALIDATING')
          ) {
            status = 'RUNNING';
          } else if (step.index === completedSteps + 1 && task.state === 'FAILED') {
            status = 'FAILED';
          }
          return {
            id: `${task.id}-step-${step.index}`,
            order: step.index,
            origin: 'PLAN',
            title: step.title,
            description: step.description,
            files: step.files,
            agent: 'Executor',
            status,
            durationMs: null,
          };
        })
      : [];

  const fileSet = new Set<string>();
  const affectedFiles: AffectedFile[] = [];
  if (plan) {
    for (const step of plan.steps) {
      for (const filePath of step.files ?? []) {
        if (!fileSet.has(filePath)) {
          fileSet.add(filePath);
          affectedFiles.push({
            path: filePath,
            operation: 'MODIFY',
            summary: `Referenced by step #${step.index}: ${step.title}`,
          });
        }
      }
    }
  }
  if (latestExecution) {
    for (const step of latestExecution.steps) {
      for (const filePath of step.files) {
        if (!fileSet.has(filePath)) {
          fileSet.add(filePath);
          affectedFiles.push({
            path: filePath,
            operation: 'MODIFY',
            summary: `Added by ${step.origin} step #${step.index}: ${step.title}`,
          });
        }
      }
    }
  }

  const issues: TaskIssue[] = [];
  if (task.failure) {
    // Per CHANGELOG 0.6.0-draft, ROLLBACK_INCOMPLETE leaves files modified on disk and must never
    // be presented as "nothing changed".
    const failureNote =
      task.failure.code === 'ROLLBACK_INCOMPLETE'
        ? ' (rollback incomplete — some files remain modified on disk; resume finishes the write or replan starts from disk state)'
        : task.failure.code === 'ITERATION_LIMIT'
          ? ' (correction rounds exhausted — recoverable via resume or debug)'
          : task.failure.code === 'VALIDATION_FAILED'
            ? ' (verification command failed — fix files and resume, or run debug)'
            : task.failure.recoverable
              ? ' (recoverable via resume)'
              : '';
    issues.push({
      id: `${task.id}-failure`,
      severity: 'CRITICAL',
      title: `Task failure (${task.failure.code})`,
      description: `${task.failure.message}${failureNote}`,
      filePath: null,
    });
  }
  if (plan) {
    plan.risks.forEach((risk, idx) => {
      // Per docs/api/frontend-integration.md §10, `[DocGen]`-prefixed risks are verified by Java,
      // while other items were authored by the model.
      const verifiedByBackend = risk.startsWith('[DocGen]');
      issues.push({
        id: `${task.id}-risk-${idx + 1}`,
        severity: verifiedByBackend ? 'WARNING' : 'OBSERVATION',
        title: verifiedByBackend
          ? `DocGen-verified risk #${idx + 1}`
          : `Model-noted risk #${idx + 1}`,
        description: risk,
        filePath: null,
      });
    });
  }

  const history: TaskHistoryEvent[] = transitions.map((transition, idx) => ({
    id: `${task.id}-tr-${idx + 1}`,
    timestamp: transition.at,
    actor: transition.actor,
    fromStatus: transition.from,
    toStatus: transition.to,
    summary: transition.reason?.trim() || `Transitioned to ${transition.to}`,
  }));

  const approvals: TaskApprovalRecord[] = transitions
    .filter((transition) => transition.actor === 'USER')
    .map((transition, idx) => {
      let decision: TaskApprovalRecord['decision'] = 'APPROVED';
      if (transition.to === 'CANCELLED') {
        decision = 'CANCELLED';
      } else if (
        transition.from === 'WAITING_APPROVAL' &&
        (transition.to === 'PLANNING' ||
          transition.to === 'FAILED' ||
          /\breject/i.test(transition.reason ?? ''))
      ) {
        decision = 'REJECTED';
      } else if (transition.from === 'FAILED') {
        decision = 'RESUMED';
      }
      return {
        id: `${task.id}-approval-${idx + 1}`,
        decision,
        decidedBy: 'Local User',
        decidedAt: transition.at,
        note: transition.reason ?? null,
      };
    });

  return {
    id: task.id,
    projectId: task.projectId,
    projectName: options?.projectName ?? task.projectId,
    title: task.request,
    model: task.model ?? null,
    status: task.state,
    activeAgent: null,
    updatedAt: task.updatedAt,
    objective: task.request,
    context: task.progress.currentStep
      ? `Current step: ${task.progress.currentStep}`
      : task.pendingApproval
        ? task.pendingApproval.kind === 'OPERATION'
          ? `Awaiting approval for Operation #${task.pendingApproval.version}.`
          : `Awaiting approval for Plan v${task.pendingApproval.version}.`
        : 'Managed by DocGen task state machine.',
    createdAt: task.createdAt,
    pendingApproval: task.pendingApproval ?? null,
    progress: task.progress,
    failure: task.failure ?? null,
    plan: plan
      ? {
          version: plan.version,
          summary: plan.summary,
          approach:
            plan.risks.length > 0
              ? `Plan v${plan.version} — ${plan.steps.length} step(s), ${plan.risks.length} documented risk(s).`
              : `Plan v${plan.version} — ${plan.steps.length} step(s).`,
          generatedBy: 'Planner',
          generatedAt: plan.createdAt,
        }
      : null,
    acceptanceCriteria: plan
      ? plan.acceptanceCriteria.map((description, idx) => ({
          id: `${task.id}-ac-${idx + 1}`,
          description,
          satisfied: task.state === 'COMPLETED',
        }))
      : [],
    steps,
    involvedAgents: plan ? ['Orchestrator', 'Planner'] : ['Orchestrator'],
    affectedFiles,
    results: [],
    issues,
    approvals,
    history,
    allowedActions: deriveTaskAllowedActions(task.state, task.failure, { hasPlan: Boolean(plan) }),
  };
}

// --- B5 Memory Normalizers (`0.3.0-draft`) ---

export function normalizeOpenApiMemoryOverview(
  status: OpenApiMemoryStatus,
  options?: {
    notes?: OpenApiNote[];
    lastSyncReport?: OpenApiSyncReport | null;
  },
): MemoryOverview {
  const notes = options?.notes ?? [];
  const countsByCategory = new Map<string, number>();
  for (const note of notes) {
    if (note.category) {
      countsByCategory.set(note.category, (countsByCategory.get(note.category) ?? 0) + 1);
    }
  }

  return {
    status: {
      operationalH2: {
        status: 'HEALTHY',
        entryCount: status.notes.internal,
        lastUpdatedAt: status.vault?.syncedAt ?? null,
      },
      obsidianVault: {
        connected: Boolean(status.vault),
        optional: true,
        vaultPath: status.vault?.path ?? null,
        indexStatus: !status.vault
          ? 'DISCONNECTED'
          : status.vault.available
            ? 'INDEXED'
            : 'ERROR',
        noteCount: status.vault ? status.notes.vault + status.notes.folders : null,
        includedFolders: status.vault?.includedFolders ?? [],
        available: status.vault?.available,
        syncedAt: status.vault?.syncedAt ?? null,
      },
    },
    noteCounts: status.notes,
    lastSyncReport: options?.lastSyncReport ?? null,
    categories: MEMORY_CATEGORIES.map((category) => ({
      category,
      count: countsByCategory.get(category) ?? 0,
    })).filter((entry) => entry.count > 0),
    history: [],
  };
}

export function normalizeOpenApiNoteSummary(
  note: OpenApiNote,
  options?: {
    projectNameLookup?: Map<string, string>;
    snippet?: string;
    score?: number | null;
  },
): MemoryEntrySummary {
  const source: MemoryEntrySummary['source'] = note.store === 'INTERNAL' ? 'H2' : 'OBSIDIAN';
  const tags: string[] = [];
  if (note.state === 'PROPOSED') tags.push('PROPOSED');
  if (note.editedOutside) tags.push('edited-in-obsidian');
  if (note.revisionOf) tags.push(`revision-of:${note.revisionOf.slice(0, 8)}`);

  return {
    id: note.id,
    title: note.title,
    source,
    store: note.store,
    state: note.state,
    origin: note.origin,
    scope: note.projectId ? 'PROJECT' : 'GLOBAL',
    category: note.category,
    projectId: note.projectId,
    projectName: note.projectId
      ? (options?.projectNameLookup?.get(note.projectId) ?? note.projectId)
      : null,
    summary:
      options?.snippet ??
      (note.path
        ? `${note.store === 'FOLDER' ? 'Read-only vault folder' : 'DocGen vault'} · ${note.path}`
        : `Stored in DocGen encrypted H2 database (${note.origin.toLowerCase()})`),
    tags,
    updatedAt: note.updatedAt,
    // Per OpenAPI 0.3.0-draft: only ACTIVE managed notes can be edited via PATCH;
    // active notes are not deleted in this version (proposals use approve/reject).
    writable: note.managed && note.state === 'ACTIVE',
    deletable: false,
    managed: note.managed,
    editedOutside: note.editedOutside,
    contentHash: note.contentHash,
    revisionOf: note.revisionOf,
    taskId: note.taskId,
    searchScore: options?.score ?? null,
  };
}

export function normalizeOpenApiNoteDetail(
  note: OpenApiNoteDetail,
  projectNameLookup?: Map<string, string>,
): MemoryEntryDetail {
  const summary = normalizeOpenApiNoteSummary(note, { projectNameLookup });
  return {
    ...summary,
    content: note.body,
    filePath: note.path,
    recordedBy:
      note.origin === 'USER'
        ? 'Local User'
        : note.origin === 'AGENT'
          ? 'Memory Agent'
          : note.origin === 'TASK'
            ? 'Task Workflow'
            : 'External Obsidian Vault',
    createdAt: note.createdAt,
  };
}

// --- B6 Architecture & Dependencies Normalizers (`0.4.0-draft`) ---

export function normalizeOpenApiDependencies(
  list: OpenApiDependencyList,
  moduleEcosystemLookup?: Map<string, string>,
): ArchitectureDependency[] {
  return list.dependencies.map((dep, idx) => ({
    id: `${dep.module}::${dep.name}::${dep.scope ?? 'default'}::${idx}`,
    module: dep.module,
    name: dep.name,
    version: dep.version,
    scope: dep.scope ?? 'default',
    ecosystem: moduleEcosystemLookup?.get(dep.module) ?? (dep.target ? 'INTERNAL' : 'MANIFEST'),
    target: dep.target,
  }));
}

export function normalizeOpenApiArchitecture(
  arch: OpenApiArchitecture,
  options?: {
    projectName?: string;
    dependencies?: OpenApiDependencyList | null;
  },
): ProjectArchitectureView {
  const moduleEcosystemLookup = new Map(arch.modules.map((m) => [m.manifest, m.ecosystem]));

  // Map each B6 Module (manifest = node id) into both `components` (for interactive edge filtering)
  // and `modules` (for full manifest/error/partial metadata).
  const components: ArchitectureComponent[] = arch.modules.map((mod) => ({
    id: mod.manifest,
    name: mod.name,
    kind: mod.ecosystem,
    modulePath: mod.manifest,
    responsibility: mod.error
      ? `Manifest error: ${mod.error}`
      : `${mod.directory === '.' ? 'Repository root' : mod.directory} · ${mod.files} file(s) · ${mod.externalDependencies} external dep(s)${mod.partial ? ' (partial)' : ''}`,
    technologies: [
      mod.ecosystem,
      ...(mod.version ? [mod.version] : []),
      ...(mod.partial ? ['PARTIAL'] : []),
    ],
  }));

  const modules: ArchitectureModule[] = arch.modules.map((mod) => ({
    path: mod.manifest,
    manifest: mod.manifest,
    name: mod.name,
    version: mod.version,
    ecosystem: mod.ecosystem,
    parent: mod.parent,
    layer: mod.ecosystem,
    description: mod.error
      ? `Unreadable manifest: ${mod.error}`
      : `${mod.name}${mod.version ? ` (${mod.version})` : ''} · dir: ${mod.directory}`,
    fileCount: mod.files,
    internalDependencies: mod.internalDependencies,
    externalDependencies: mod.externalDependencies,
    partial: mod.partial,
    error: mod.error,
  }));

  const relationships: ArchitectureRelationship[] = [];
  for (const mod of arch.modules) {
    if (mod.parent) {
      relationships.push({
        id: `parent::${mod.manifest}->${mod.parent}`,
        fromComponentId: mod.manifest,
        toComponentId: mod.parent,
        kind: 'CHILD_OF',
        protocol: mod.ecosystem,
        description: `Module declared under parent manifest ${mod.parent}.`,
      });
    }
    for (const targetManifest of mod.internalDependencies) {
      relationships.push({
        id: `dep::${mod.manifest}->${targetManifest}`,
        fromComponentId: mod.manifest,
        toComponentId: targetManifest,
        kind: 'DEPENDS_ON',
        protocol: mod.ecosystem,
        description: `Internal dependency declared in ${mod.manifest}.`,
      });
    }
  }

  const dependencies = options?.dependencies
    ? normalizeOpenApiDependencies(options.dependencies, moduleEcosystemLookup)
    : [];

  const structure = arch.documentation.map((doc) => ({
    path: doc.path,
    kind: 'FILE' as const,
    summary: doc.title ? `${doc.kind} — ${doc.title}` : doc.kind,
  }));

  const hasDeterministicData =
    arch.files > 0 ||
    arch.modules.length > 0 ||
    arch.languages.length > 0 ||
    arch.technologies.length > 0 ||
    arch.entryPoints.length > 0 ||
    arch.documentation.length > 0;

  return {
    projectId: arch.projectId,
    projectName: options?.projectName ?? arch.projectId,
    analysisStatus: hasDeterministicData || arch.analysis ? 'ANALYZED' : 'NOT_ANALYZED',
    analyzedAt: arch.generatedAt,
    stale: arch.stale,
    truncated: arch.truncated,
    filesCount: arch.files,
    bytesCount: arch.bytes,
    summary:
      arch.analysis?.summary ??
      `Deterministic repository map: ${arch.files} readable file(s) across ${arch.modules.length} build module(s).`,
    components,
    modules,
    dependencies,
    relationships,
    technologies: arch.technologies.map((tech) => tech.name),
    technologyDetails: arch.technologies,
    languages: arch.languages,
    entryPoints: arch.entryPoints,
    documentation: arch.documentation,
    aiAnalysis: arch.analysis,
    structure,
  };
}

// --- B7.2 / B7.3 Executions, Logs, Project Commands, and AI Analyses (`0.6.0` / `0.7.0-draft`) ---

export const OpenApiExecutionLogLineSchema = ExecutionLogLineSchema;
export const OpenApiCommandPolicySchema = ProjectCommandPolicySchema;
export const OpenApiProjectAnalysisSchema = ProjectAnalysisSchema;
export const OpenApiAnalysisCreateSchema = StartProjectAnalysisInputSchema;

function mapOpenApiExecutionState(state: OpenApiExecution['state']): ExecutionStatus {
  switch (state) {
    case 'RUNNING':
      return 'RUNNING';
    case 'SUCCEEDED':
      return 'COMPLETED';
    case 'FAILED':
      return 'FAILED';
    case 'CANCELLED':
      return 'CANCELLED';
  }
}

function computeDurationMs(startedAt: string | null, finishedAt: string | null): number | null {
  if (!startedAt || !finishedAt) return null;
  const start = Date.parse(startedAt);
  const end = Date.parse(finishedAt);
  if (Number.isNaN(start) || Number.isNaN(end)) return null;
  return Math.max(0, end - start);
}

export function normalizeOpenApiExecutionLogLine(line: ExecutionLogLine): ExecutionLogEntry {
  return {
    id: `seq-${line.sequence}`,
    sequence: line.sequence,
    timestamp: line.at,
    level: line.level,
    message: line.message,
    source: null,
  };
}

export function normalizeOpenApiExecutionSummary(
  exec: OpenApiExecution,
  context?: {
    taskTitle?: string;
    projectId?: string;
    projectName?: string;
  },
): ExecutionSummary {
  const completedCount = exec.steps.filter((s) => s.state === 'SUCCEEDED').length;
  const runningStep = exec.steps.find((s) => s.state === 'RUNNING');
  const docStepRunning = runningStep?.origin === 'DOCUMENTATION';

  return {
    id: exec.id,
    taskId: exec.taskId,
    taskTitle: context?.taskTitle ?? `Task ${exec.taskId.slice(0, 8)}`,
    projectId: context?.projectId ?? '',
    projectName: context?.projectName,
    number: exec.number,
    planVersion: exec.planVersion,
    agent: docStepRunning ? 'Documenter' : 'Executor',
    status: mapOpenApiExecutionState(exec.state),
    startedAt: exec.startedAt,
    durationMs: computeDurationMs(exec.startedAt, exec.finishedAt),
    summary: runningStep
      ? `Run #${exec.number} (Plan v${exec.planVersion}) — running step #${runningStep.index}: ${runningStep.title}`
      : `Run #${exec.number} (Plan v${exec.planVersion}) — ${completedCount}/${exec.steps.length} step(s) succeeded`,
  };
}

export function normalizeOpenApiExecutionDetail(
  exec: OpenApiExecution,
  logs: ExecutionLogLine[] = [],
  context?: {
    taskTitle?: string;
    projectId?: string;
    projectName?: string;
  },
): ExecutionDetail {
  const summary = normalizeOpenApiExecutionSummary(exec, context);
  const steps: ExecutionStep[] = exec.steps.map((step) => ({
    id: `${exec.id}-step-${step.index}`,
    order: step.index,
    origin: step.origin,
    title: step.title,
    files: step.files,
    status: step.state === 'SUCCEEDED' ? 'COMPLETED' : step.state,
    startedAt: step.startedAt ?? null,
    finishedAt: step.finishedAt ?? null,
    durationMs: computeDurationMs(step.startedAt ?? null, step.finishedAt ?? null),
    detail: step.summary ?? step.description ?? null,
  }));

  const normalizedLogs = logs.map(normalizeOpenApiExecutionLogLine);
  const failedStep = exec.steps.find((s) => s.state === 'FAILED');

  return {
    ...summary,
    projectName: context?.projectName ?? context?.projectId ?? 'Project',
    finishedAt: exec.finishedAt,
    result:
      exec.state === 'SUCCEEDED'
        ? `Execution #${exec.number} of Plan v${exec.planVersion} completed (${exec.steps.length} step(s)).`
        : null,
    errorMessage:
      exec.state === 'FAILED'
        ? (failedStep?.summary ??
          `Execution #${exec.number} ended in FAILED. Inspect task failure details and logs below.`)
        : null,
    steps,
    logs: normalizedLogs,
  };
}

