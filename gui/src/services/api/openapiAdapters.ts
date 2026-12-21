import { z } from 'zod';
import {
  ApprovalKindSchema,
  PendingApprovalSchema,
  RepositoryStatusSchema,
  TaskFailureSchema,
  TaskStatusSchema,
  hasDisallowedCommentCharacters,
  type AffectedFile,
  type ProjectDetail,
  type ProjectSummary,
  type SystemHealth,
  type TaskAllowedActions,
  type TaskApprovalRecord,
  type TaskDetail,
  type TaskFailure,
  type TaskHistoryEvent,
  type TaskIssue,
  type TaskStatus,
  type TaskStep,
  type TaskSummary,
} from '@/types/domain';

/**
 * Zod schemas and pure normalizers aligned to DocGen's local API contract (`0.2.0-draft`,
 * docs/api/openapi.yaml + docs/api/CHANGELOG.md + docs/api/frontend-integration.md).
 *
 * Unknown fields sent by future Backend versions are ignored by Zod's default strip behavior
 * per docs/api/api-conventions.md §1.
 */

export const OPENAPI_TASK_ID_PREFIX_PATTERN = /^[0-9a-fA-F-]{1,36}$/;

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
  state: TaskStatusSchema,
  pendingApproval: PendingApprovalSchema.nullable().optional(),
  progress: OpenApiTaskProgressSchema,
  failure: TaskFailureSchema.nullable().optional(),
  createdAt: z.string(),
  updatedAt: z.string(),
});
export type OpenApiTask = z.infer<typeof OpenApiTaskSchema>;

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

export const OpenApiApprovalDecisionSchema = z.object({
  kind: ApprovalKindSchema,
  version: z.number().int().min(1),
});

export const OpenApiRejectionDecisionSchema = z.object({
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
 * docs/api/frontend-integration.md §6.
 */
export function deriveTaskAllowedActions(
  state: TaskStatus,
  failure?: TaskFailure | null,
): TaskAllowedActions {
  const isFinal = state === 'COMPLETED' || state === 'CANCELLED' || state === 'FAILED';
  return {
    canApprove: state === 'WAITING_APPROVAL',
    canReject: state === 'WAITING_APPROVAL',
    canCancel: !isFinal,
    canResume: state === 'FAILED' && failure?.recoverable === true,
  };
}

/**
 * Adapts OpenAPI 0.1.1-draft `GET /api/v1/system/status` (+ optional `/system/version`)
 * into the GUI's `SystemHealth` model.
 *
 * Respects CHANGELOG 0.1.1-draft:
 * - `DISABLED` components (e.g., optional Python engine or unconnected Obsidian vault) are NOT
 *   failures and never lower `overall` status.
 */
export function normalizeOpenApiSystemStatus(
  status: OpenApiSystemStatus,
  version?: OpenApiVersionInfo | null,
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

  const obsidianConnected = memory?.state === 'UP' || memory?.state === 'DEGRADED';

  return {
    status: overallStatus,
    backendVersion: version?.application ?? '0.2.0-draft',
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
        entryCount: 0,
        lastUpdatedAt: status.checkedAt,
      },
      obsidianVault: {
        connected: obsidianConnected,
        optional: true,
        vaultPath: null,
        indexStatus:
          memory?.state === 'UP'
            ? 'INDEXED'
            : memory?.state === 'DEGRADED'
              ? 'ERROR'
              : 'DISCONNECTED',
        noteCount: null,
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
  },
): TaskDetail {
  const plan = options?.plan ?? null;
  const transitions = options?.transitions ?? [];

  const completedSteps = task.progress.completedSteps;
  const steps: TaskStep[] = plan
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
          title: step.title,
          description: step.description,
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

  const issues: TaskIssue[] = [];
  if (task.failure) {
    issues.push({
      id: `${task.id}-failure`,
      severity: 'CRITICAL',
      title: `Task failure (${task.failure.code})`,
      description: `${task.failure.message}${task.failure.recoverable ? ' (recoverable via resume)' : ''}`,
      filePath: null,
    });
  }
  if (plan) {
    plan.risks.forEach((risk, idx) => {
      issues.push({
        id: `${task.id}-risk-${idx + 1}`,
        severity: 'WARNING',
        title: `Plan risk #${idx + 1}`,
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
      } else if (transition.from === 'WAITING_APPROVAL' && transition.to === 'PLANNING') {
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
    status: task.state,
    activeAgent: null,
    updatedAt: task.updatedAt,
    objective: task.request,
    context: task.progress.currentStep
      ? `Current step: ${task.progress.currentStep}`
      : task.pendingApproval
        ? `Awaiting ${task.pendingApproval.kind} approval (version ${task.pendingApproval.version}).`
        : 'Managed by DocGen task state machine.',
    createdAt: task.createdAt,
    pendingApproval: task.pendingApproval ?? null,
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
    allowedActions: deriveTaskAllowedActions(task.state, task.failure),
  };
}
