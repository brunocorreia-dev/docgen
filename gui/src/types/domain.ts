import { z } from 'zod';

/**
 * Exact task lifecycle states expected from the DocGen Backend.
 * Never introduce frontend-only states incompatible with the Backend contract.
 */
export const TASK_STATUSES = [
  'CREATED',
  'ANALYZING',
  'PLANNING',
  'WAITING_APPROVAL',
  'APPROVED',
  'EXECUTING',
  'VALIDATING',
  'REVIEWING',
  'COMPLETED',
  'FAILED',
  'CANCELLED',
] as const;

export const TaskStatusSchema = z.enum(TASK_STATUSES);
export type TaskStatus = z.infer<typeof TaskStatusSchema>;

export const AGENT_ROLES = [
  'Orchestrator',
  'Planner',
  'Executor',
  'Reviewer',
  'Debugger',
  'Documenter',
  'Memory Agent',
] as const;

export const AgentRoleSchema = z.enum(AGENT_ROLES);
export type AgentRole = z.infer<typeof AgentRoleSchema>;

export const AgentRuntimeStateSchema = z.enum(['IDLE', 'WORKING', 'UNAVAILABLE', 'ERROR']);
export type AgentRuntimeState = z.infer<typeof AgentRuntimeStateSchema>;

export const RepositoryStatusSchema = z.enum(['AVAILABLE', 'MISSING', 'NOT_READABLE']);
export type RepositoryStatus = z.infer<typeof RepositoryStatusSchema>;

export const AnalysisStatusSchema = z.enum(['NOT_ANALYZED', 'ANALYZING', 'ANALYZED', 'FAILED']);
export type AnalysisStatus = z.infer<typeof AnalysisStatusSchema>;

export const ExecutionStatusSchema = z.enum([
  'PENDING',
  'RUNNING',
  'COMPLETED',
  'FAILED',
  'CANCELLED',
]);
export type ExecutionStatus = z.infer<typeof ExecutionStatusSchema>;

export const DataModeSchema = z.enum(['live', 'demo']);
export type DataMode = z.infer<typeof DataModeSchema>;

export const ProjectSummarySchema = z.object({
  id: z.string(),
  name: z.string(),
  repositoryPath: z.string(),
  repositoryStatus: RepositoryStatusSchema,
  analysisStatus: AnalysisStatusSchema,
  detectedStack: z.array(z.string()),
  updatedAt: z.string(),
});
export type ProjectSummary = z.infer<typeof ProjectSummarySchema>;

export const ProjectStructureNodeSchema = z.object({
  path: z.string(),
  kind: z.enum(['DIRECTORY', 'FILE']),
  summary: z.string().nullable().optional(),
});
export type ProjectStructureNode = z.infer<typeof ProjectStructureNodeSchema>;

export const ProjectArchitectureComponentSchema = z.object({
  name: z.string(),
  kind: z.string(),
  responsibility: z.string(),
  modulePath: z.string().nullable().optional(),
});
export type ProjectArchitectureComponent = z.infer<typeof ProjectArchitectureComponentSchema>;

export const ProjectArchitectureInfoSchema = z.object({
  summary: z.string(),
  components: z.array(ProjectArchitectureComponentSchema),
  updatedAt: z.string(),
});
export type ProjectArchitectureInfo = z.infer<typeof ProjectArchitectureInfoSchema>;

export const ActivityItemSchema = z.object({
  id: z.string(),
  timestamp: z.string(),
  projectId: z.string().nullable(),
  projectName: z.string().nullable(),
  category: z.enum(['TASK', 'EXECUTION', 'REVIEW', 'MEMORY', 'SYSTEM']),
  actor: z.string(),
  message: z.string(),
});
export type ActivityItem = z.infer<typeof ActivityItemSchema>;

export const ProjectInspectionSummarySchema = z.object({
  includedFiles: z.number().int().min(0),
  includedBytes: z.number().int().min(0),
  truncated: z.boolean(),
  excludedPathsTotal: z.number().int().min(0),
  excludedByReason: z.record(z.string(), z.number().int().min(0)),
  extensions: z.array(
    z.object({
      extension: z.string(),
      files: z.number().int().min(1),
    }),
  ),
  inspectedAt: z.string(),
});
export type ProjectInspectionSummary = z.infer<typeof ProjectInspectionSummarySchema>;

export const ProjectDetailSchema = ProjectSummarySchema.extend({
  description: z.string().nullable(),
  repositoryWriteAllowed: z.boolean(),
  createdAt: z.string(),
  structure: z.array(ProjectStructureNodeSchema),
  architecture: ProjectArchitectureInfoSchema.nullable(),
  inspection: ProjectInspectionSummarySchema.nullable().optional(),
  recentActivity: z.array(ActivityItemSchema),
  taskCount: z.number(),
  activeTaskCount: z.number(),
});
export type ProjectDetail = z.infer<typeof ProjectDetailSchema>;

/**
 * Client-side pre-validation for project registration.
 * Mirrors DocGen's core repository path safety checks (absolute path, no parent traversal)
 * while leaving canonical filesystem validation strictly to the Backend.
 */
export const RegisterProjectInputSchema = z.object({
  name: z
    .string()
    .trim()
    .min(1, 'Project name is required.')
    .max(100, 'Project name must be at most 100 characters.'),
  repositoryPath: z
    .string()
    .trim()
    .min(1, 'Repository path is required.')
    .refine(
      (value) => value.startsWith('/') || /^[A-Za-z]:[\\/]/.test(value),
      'Provide an absolute repository path (e.g. /path/to/repo or C:\\path\\to\\repo).',
    )
    .refine(
      (value) => !value.split(/[\\/]/).includes('..'),
      'Repository path cannot contain parent traversal segments ("..").',
    ),
});
export type RegisterProjectInput = z.infer<typeof RegisterProjectInputSchema>;

/**
 * Mirrors OpenAPI 0.2.0-draft `ProjectUpdate` (`PATCH /api/v1/projects/{projectId}`,
 * merge semantics, `minProperties: 1`, `additionalProperties: false`).
 */
export const UpdateProjectInputSchema = z
  .object({
    name: z
      .string()
      .trim()
      .min(1, 'Project name must not be blank.')
      .max(100, 'Project name must be at most 100 characters.')
      .optional(),
    repositoryWriteAllowed: z.boolean().optional(),
  })
  .refine(
    (value) => value.name !== undefined || value.repositoryWriteAllowed !== undefined,
    'Specify at least one field to update.',
  );
export type UpdateProjectInput = z.infer<typeof UpdateProjectInputSchema>;

/**
 * OpenAPI 0.2.0-draft `RejectionDecision.comment` allows line breaks (`\n`, `\r`) and tabs (`\t`),
 * but rejects other C0/C1 control characters and invisible formatting/bidi characters (e.g. U+202E).
 */
// eslint-disable-next-line no-control-regex
const DISALLOWED_COMMENT_CHAR_PATTERN = /[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F-\u009F\p{Cf}]/u;

export function hasDisallowedCommentCharacters(value: string): boolean {
  return DISALLOWED_COMMENT_CHAR_PATTERN.test(value);
}

export const TaskSummarySchema = z.object({
  id: z.string(),
  projectId: z.string(),
  projectName: z.string(),
  title: z.string(),
  model: z.string().nullable().optional(),
  status: TaskStatusSchema,
  activeAgent: AgentRoleSchema.nullable(),
  updatedAt: z.string(),
});
export type TaskSummary = z.infer<typeof TaskSummarySchema>;

/**
 * Mirrors OpenAPI 0.5.0-draft `TaskCreate` (`POST /api/v1/tasks`, `additionalProperties: false`).
 */
export const CreateTaskInputSchema = z.object({
  projectId: z.string().trim().min(1, 'Select a registered project.'),
  request: z
    .string()
    .trim()
    .min(1, 'Describe what the task should accomplish.')
    .max(8000, 'Task request must be at most 8000 characters.'),
  model: z
    .string()
    .trim()
    .max(200, 'Model name must be at most 200 characters.')
    .optional(),
});
export type CreateTaskInput = z.infer<typeof CreateTaskInputSchema>;

/**
 * Mirrors OpenAPI 0.5.0-draft `AgentActivity` (`GET /api/v1/tasks/{taskId}/activity`).
 * `summary` and `tool` may contain model-generated untrusted text; always render as plain text.
 */
export const TaskAgentActivitySchema = z.object({
  sequence: z.number().int().min(1),
  agentId: z.string(),
  kind: z.enum(['STARTED', 'FINISHED', 'TOOL']),
  tool: z.string().nullable(),
  outcome: z.enum(['SUCCEEDED', 'REFUSED', 'FAILED']).nullable(),
  summary: z.string(),
  at: z.string(),
});
export type TaskAgentActivity = z.infer<typeof TaskAgentActivitySchema>;

export const TaskStepStatusSchema = z.enum([
  'PENDING',
  'RUNNING',
  'COMPLETED',
  'FAILED',
  'SKIPPED',
]);
export type TaskStepStatus = z.infer<typeof TaskStepStatusSchema>;

export const ExecutionStepOriginSchema = z.enum(['PLAN', 'DOCUMENTATION', 'CORRECTION']);
export type ExecutionStepOrigin = z.infer<typeof ExecutionStepOriginSchema>;

export const TaskStepSchema = z.object({
  id: z.string(),
  order: z.number(),
  origin: ExecutionStepOriginSchema.optional(),
  title: z.string(),
  description: z.string(),
  files: z.array(z.string()).optional(),
  agent: AgentRoleSchema,
  status: TaskStepStatusSchema,
  durationMs: z.number().nullable().optional(),
});
export type TaskStep = z.infer<typeof TaskStepSchema>;

export const AcceptanceCriterionSchema = z.object({
  id: z.string(),
  description: z.string(),
  satisfied: z.boolean(),
});
export type AcceptanceCriterion = z.infer<typeof AcceptanceCriterionSchema>;

export const AffectedFileSchema = z.object({
  path: z.string(),
  operation: z.enum(['READ', 'CREATE', 'MODIFY', 'DELETE']),
  summary: z.string().nullable().optional(),
});
export type AffectedFile = z.infer<typeof AffectedFileSchema>;

export const TaskIssueSeveritySchema = z.enum(['CRITICAL', 'WARNING', 'OBSERVATION']);
export type TaskIssueSeverity = z.infer<typeof TaskIssueSeveritySchema>;

export const TaskIssueSchema = z.object({
  id: z.string(),
  severity: TaskIssueSeveritySchema,
  title: z.string(),
  description: z.string(),
  filePath: z.string().nullable().optional(),
});
export type TaskIssue = z.infer<typeof TaskIssueSchema>;

export const ApprovalKindSchema = z.enum(['PLAN', 'OPERATION']);
export type ApprovalKind = z.infer<typeof ApprovalKindSchema>;

export const PendingApprovalSchema = z.object({
  kind: ApprovalKindSchema,
  version: z.number().int().min(1),
  requestedAt: z.string(),
});
export type PendingApproval = z.infer<typeof PendingApprovalSchema>;

export const TaskProgressSchema = z.object({
  completedSteps: z.number().int().min(0),
  totalSteps: z.number().int().min(0).nullable(),
  currentStep: z.string().nullable().optional(),
});
export type TaskProgress = z.infer<typeof TaskProgressSchema>;

export const TaskFailureSchema = z.object({
  code: z.string(),
  message: z.string(),
  recoverable: z.boolean(),
});
export type TaskFailure = z.infer<typeof TaskFailureSchema>;

export const TaskApprovalRecordSchema = z.object({
  id: z.string(),
  decision: z.enum(['APPROVED', 'REJECTED', 'CANCELLED', 'RESUMED']),
  decidedBy: z.string(),
  decidedAt: z.string(),
  note: z.string().nullable().optional(),
});
export type TaskApprovalRecord = z.infer<typeof TaskApprovalRecordSchema>;

export const TaskHistoryEventSchema = z.object({
  id: z.string(),
  timestamp: z.string(),
  actor: z.string(),
  fromStatus: TaskStatusSchema.nullable().optional(),
  toStatus: TaskStatusSchema.nullable().optional(),
  summary: z.string(),
});
export type TaskHistoryEvent = z.infer<typeof TaskHistoryEventSchema>;

/**
 * Capability flags advertised by the Backend (or derived strictly from Backend state rules in
 * docs/api/frontend-integration.md §6) for a specific task.
 */
export const TaskAllowedActionsSchema = z.object({
  canApprove: z.boolean(),
  canReject: z.boolean().optional(),
  canExecute: z.boolean().optional(),
  canCancel: z.boolean(),
  canResume: z.boolean(),
  canReplan: z.boolean().optional(),
  canDebug: z.boolean().optional(),
});
export type TaskAllowedActions = z.infer<typeof TaskAllowedActionsSchema>;

export const TaskPlanSchema = z.object({
  version: z.number().int().min(1).optional(),
  summary: z.string(),
  approach: z.string(),
  generatedBy: AgentRoleSchema,
  generatedAt: z.string(),
});
export type TaskPlan = z.infer<typeof TaskPlanSchema>;

export const TaskDetailSchema = TaskSummarySchema.extend({
  objective: z.string(),
  context: z.string(),
  createdAt: z.string(),
  pendingApproval: PendingApprovalSchema.nullable().optional(),
  progress: TaskProgressSchema.optional(),
  failure: TaskFailureSchema.nullable().optional(),
  plan: TaskPlanSchema.nullable(),
  acceptanceCriteria: z.array(AcceptanceCriterionSchema),
  steps: z.array(TaskStepSchema),
  involvedAgents: z.array(AgentRoleSchema),
  affectedFiles: z.array(AffectedFileSchema),
  results: z.array(z.string()),
  issues: z.array(TaskIssueSchema),
  approvals: z.array(TaskApprovalRecordSchema),
  history: z.array(TaskHistoryEventSchema),
  allowedActions: TaskAllowedActionsSchema,
});
export type TaskDetail = z.infer<typeof TaskDetailSchema>;

export interface TaskFilterParams {
  projectId?: string | null;
  status?: TaskStatus | 'ALL';
  query?: string;
  cursor?: string | null;
  limit?: number;
}

export interface TaskApprovalDecisionInput {
  kind: ApprovalKind;
  version: number;
  note?: string;
}

export interface TaskActionInput {
  note?: string;
  kind?: ApprovalKind;
  version?: number;
}

export interface TaskRejectionInput {
  kind: ApprovalKind;
  version: number;
  comment: string;
}

// --- B7.2 / B7.3 Operations (`0.6.0-draft` & `0.7.0-draft`) ---

/**
 * Operation kinds that this GUI knows how to render safely for human consent.
 * Wire parsing intentionally accepts any non-empty string so unknown future kinds
 * trigger a fail-closed UI block instead of crashing or silently falling back.
 */
export const SUPPORTED_OPERATION_KINDS = [
  'CHANGE_SET',
  'DELETION',
  'COMMAND',
  'CORRECTION',
] as const;
export type SupportedOperationKind = (typeof SUPPORTED_OPERATION_KINDS)[number];

export function isSupportedOperationKind(kind: string): kind is SupportedOperationKind {
  return (SUPPORTED_OPERATION_KINDS as readonly string[]).includes(kind);
}

export const OperationStatusSchema = z.enum([
  'PROPOSED',
  'WAITING_APPROVAL',
  'APPROVED',
  'RUNNING',
  'DONE',
  'REJECTED',
  'WITHDRAWN',
  'OUTDATED',
  'FAILED',
]);
export type OperationStatus = z.infer<typeof OperationStatusSchema>;

export const OperationFileActionSchema = z.enum(['CREATE', 'MODIFY', 'DELETE']);
export type OperationFileAction = z.infer<typeof OperationFileActionSchema>;

export const OperationFileSchema = z.object({
  action: OperationFileActionSchema,
  path: z.string(),
  added: z.number().int().min(0),
  removed: z.number().int().min(0),
});
export type OperationFile = z.infer<typeof OperationFileSchema>;

export const OperationCommandOutcomeSchema = z.enum([
  'EXITED',
  'TIMED_OUT',
  'STOPPED',
  'NOT_STARTED',
]);
export type OperationCommandOutcome = z.infer<typeof OperationCommandOutcomeSchema>;

export const OperationCommandSchema = z.object({
  name: z.string(),
  line: z.array(z.string()),
  timeoutSeconds: z.number().int().min(1),
  preapproved: z.boolean(),
  outcome: OperationCommandOutcomeSchema.nullable(),
  exitCode: z.number().int().nullable(),
  durationMillis: z.number().int().min(0).nullable(),
});
export type OperationCommand = z.infer<typeof OperationCommandSchema>;

export const OperationCorrectionSourceSchema = z.enum(['VERIFICATION', 'REVIEW']);
export type OperationCorrectionSource = z.infer<typeof OperationCorrectionSourceSchema>;

export const OperationCorrectionSchema = z.object({
  source: OperationCorrectionSourceSchema,
  cause: z.string(),
  title: z.string(),
  description: z.string(),
  files: z.array(z.string()),
});
export type OperationCorrection = z.infer<typeof OperationCorrectionSchema>;

export const FileDiffSchema = z.object({
  path: z.string(),
  diff: z.string(),
});
export type FileDiff = z.infer<typeof FileDiffSchema>;

/**
 * Mirrors OpenAPI `Operation` across `0.6.0-draft` (where `correction` is absent) and
 * `0.7.0-draft` (where `correction` is `OperationCorrection | null`).
 * `kind` and `status` allow extensible strings so unknown backend values can be detected
 * and handled fail-closed in the UI.
 */
export const TaskOperationSchema = z.object({
  id: z.string().min(1),
  taskId: z.string().min(1),
  executionId: z.string().min(1),
  number: z.number().int().min(1),
  stepIndex: z.number().int().min(1).nullable(),
  kind: z.string().min(1),
  status: z.string().min(1),
  summary: z.string().nullable(),
  warnings: z.array(z.string()),
  files: z.array(OperationFileSchema),
  command: OperationCommandSchema.nullable(),
  correction: OperationCorrectionSchema.nullable().optional().default(null),
  comment: z.string().nullable(),
  createdAt: z.string(),
  decidedAt: z.string().nullable(),
  finishedAt: z.string().nullable(),
});
export type TaskOperation = z.infer<typeof TaskOperationSchema>;

/**
 * Mirrors OpenAPI 0.7.0-draft `OperationDetail` (`GET /api/v1/tasks/{taskId}/operations/{number}`).
 * SECURITY: `diffs` may contain raw repository contents including secrets so the user can review
 * what is written; never log, cache to browser storage, or render as HTML.
 */
export const TaskOperationDetailSchema = TaskOperationSchema.extend({
  diffs: z.array(FileDiffSchema),
  output: z.string().nullable(),
  outputCut: z.boolean(),
});
export type TaskOperationDetail = z.infer<typeof TaskOperationDetailSchema>;

export const ExecutionLogLevelSchema = z.enum(['DEBUG', 'INFO', 'WARN', 'ERROR']);
export type ExecutionLogLevel = z.infer<typeof ExecutionLogLevelSchema>;

export const ExecutionLogLineSchema = z.object({
  sequence: z.number().int().min(1),
  level: z.enum(['INFO', 'WARN', 'ERROR']),
  message: z.string(),
  at: z.string(),
});
export type ExecutionLogLine = z.infer<typeof ExecutionLogLineSchema>;

export const ExecutionLogEntrySchema = z.object({
  id: z.string(),
  sequence: z.number().int().min(1).optional(),
  timestamp: z.string(),
  level: ExecutionLogLevelSchema,
  message: z.string(),
  source: z.string().nullable().optional(),
});
export type ExecutionLogEntry = z.infer<typeof ExecutionLogEntrySchema>;

export const ExecutionStepSchema = z.object({
  id: z.string(),
  order: z.number(),
  origin: ExecutionStepOriginSchema.optional(),
  title: z.string(),
  files: z.array(z.string()).optional(),
  status: TaskStepStatusSchema,
  startedAt: z.string().nullable().optional(),
  finishedAt: z.string().nullable().optional(),
  durationMs: z.number().nullable().optional(),
  detail: z.string().nullable().optional(),
});
export type ExecutionStep = z.infer<typeof ExecutionStepSchema>;

export const ExecutionSummarySchema = z.object({
  id: z.string(),
  taskId: z.string(),
  taskTitle: z.string(),
  projectId: z.string(),
  projectName: z.string().optional(),
  number: z.number().int().min(1).optional(),
  planVersion: z.number().int().min(1).optional(),
  agent: AgentRoleSchema,
  status: ExecutionStatusSchema,
  startedAt: z.string(),
  durationMs: z.number().nullable(),
  summary: z.string().nullable(),
});
export type ExecutionSummary = z.infer<typeof ExecutionSummarySchema>;

export const ExecutionDetailSchema = ExecutionSummarySchema.extend({
  projectName: z.string(),
  finishedAt: z.string().nullable(),
  result: z.string().nullable(),
  errorMessage: z.string().nullable(),
  steps: z.array(ExecutionStepSchema),
  logs: z.array(ExecutionLogEntrySchema),
});
export type ExecutionDetail = z.infer<typeof ExecutionDetailSchema>;

export interface ExecutionFilterParams {
  projectId?: string | null;
  taskId?: string | null;
  status?: ExecutionStatus | 'ALL';
  agent?: AgentRole | 'ALL';
  query?: string;
}

export interface ExecutionHistoryPage {
  items: ExecutionSummary[];
  nextCursor: string | null;
  scannedTasks: number;
}

// --- B7.2 Project Commands (Read-Only in GUI, `0.6.0-draft` / `0.7.0-draft`) ---

export const ProjectCommandSchema = z.object({
  name: z.string().min(1),
  line: z.array(z.string()).min(1),
  timeoutSeconds: z.number().int().min(1),
  verification: z.boolean(),
  preapproved: z.boolean(),
  updatedAt: z.string(),
});
export type ProjectCommand = z.infer<typeof ProjectCommandSchema>;

export const ProjectCommandPolicySchema = z.object({
  enabled: z.boolean(),
  commands: z.array(ProjectCommandSchema),
});
export type ProjectCommandPolicy = z.infer<typeof ProjectCommandPolicySchema>;

// --- B7.3 Server-Initiated AI Analyses (`0.7.0-draft`) ---

export const AnalysisStateSchema = z.enum([
  'PENDING',
  'RUNNING',
  'SUCCEEDED',
  'FAILED',
  'CANCELLED',
]);
export type AnalysisState = z.infer<typeof AnalysisStateSchema>;

export const AnalysisProgressSchema = z.object({
  stage: z.string(),
  percent: z.number().nullable(),
});
export type AnalysisProgress = z.infer<typeof AnalysisProgressSchema>;

export const AnalysisFailureSchema = z.object({
  code: z.string(),
  message: z.string(),
});
export type AnalysisFailure = z.infer<typeof AnalysisFailureSchema>;

export const AnalysisReportContextIncludedSchema = z.object({
  path: z.string(),
  bytes: z.number().int().min(0),
  redactions: z.number().int().min(0),
});

export const AnalysisReportContextExcludedSchema = z.object({
  path: z.string(),
  reason: z.string(),
});

export const AnalysisReportSchema = z.object({
  id: z.string(),
  projectId: z.string(),
  operationId: z.string(),
  createdAt: z.string(),
  model: z.string(),
  promptVersion: z.string(),
  narrative: z.object({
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
  }),
  facts: z.object({
    languages: z.array(
      z.object({
        name: z.string(),
        files: z.number().int(),
        lines: z.number().int(),
      }),
    ),
    manifests: z.array(
      z.object({
        path: z.string(),
        ecosystem: z.string(),
        name: z.string().nullable(),
        version: z.string().nullable(),
        dependencies: z.array(
          z.object({
            name: z.string(),
            version: z.string().nullable(),
            scope: z.string().nullable(),
          }),
        ),
        error: z.string().nullable(),
      }),
    ),
    technologies: z.array(
      z.object({
        name: z.string(),
        evidence: z.array(z.string()),
      }),
    ),
  }),
  analyzedFiles: z.array(z.string()),
  chunks: z.number().int().min(0),
  context: z.object({
    included: z.array(AnalysisReportContextIncludedSchema),
    excluded: z.array(AnalysisReportContextExcludedSchema),
    bytes: z.number().int().min(0),
    truncated: z.boolean(),
    redactions: z.number().int().min(0),
  }),
});
export type AnalysisReport = z.infer<typeof AnalysisReportSchema>;

export const ProjectAnalysisSchema = z.object({
  id: z.string(),
  projectId: z.string(),
  state: AnalysisStateSchema,
  model: z.string(),
  createdAt: z.string(),
  startedAt: z.string().nullable(),
  finishedAt: z.string().nullable(),
  progress: AnalysisProgressSchema.nullable(),
  failure: AnalysisFailureSchema.nullable(),
  report: AnalysisReportSchema.nullable(),
});
export type ProjectAnalysis = z.infer<typeof ProjectAnalysisSchema>;

export const StartProjectAnalysisInputSchema = z.object({
  model: z.string().trim().min(1).max(200).optional(),
});
export type StartProjectAnalysisInput = z.infer<typeof StartProjectAnalysisInputSchema>;

export const AgentActivityEntrySchema = z.object({
  id: z.string(),
  timestamp: z.string(),
  taskId: z.string().nullable(),
  executionId: z.string().nullable(),
  summary: z.string(),
  outcome: z.enum(['SUCCEEDED', 'FAILED', 'RUNNING', 'CANCELLED']),
});
export type AgentActivityEntry = z.infer<typeof AgentActivityEntrySchema>;

export const AgentSummarySchema = z.object({
  role: AgentRoleSchema,
  responsibility: z.string(),
  available: z.boolean(),
  state: AgentRuntimeStateSchema,
  currentActivity: z.string().nullable(),
  lastResult: z.string().nullable(),
  lastActiveAt: z.string().nullable(),
});
export type AgentSummary = z.infer<typeof AgentSummarySchema>;

/**
 * Full agent operational view combining the OpenAPI 0.1.0-draft Agent schema
 * (id, name, description, capabilities, status: IDLE|BUSY, currentTaskId)
 * with extended runtime activity details when supplied by the Backend.
 */
export const AgentDetailSchema = AgentSummarySchema.extend({
  id: z.string(),
  capabilities: z.array(z.string()),
  currentTaskId: z.string().nullable(),
  currentExecutionId: z.string().nullable(),
  activityHistory: z.array(AgentActivityEntrySchema),
});
export type AgentDetail = z.infer<typeof AgentDetailSchema>;

/**
 * Schema matching the published OpenAPI 0.1.0-draft `GET /api/v1/agents` response
 * (with optional extended fields so future minor contract additions parse cleanly).
 */
export const OpenApiAgentItemSchema = z.object({
  id: z.string(),
  name: z.string(),
  description: z.string(),
  capabilities: z.array(z.string()).default([]),
  status: z.enum(['IDLE', 'BUSY', 'WORKING', 'UNAVAILABLE', 'ERROR']),
  currentTaskId: z.string().nullable().optional(),
  currentExecutionId: z.string().nullable().optional(),
  available: z.boolean().optional(),
  currentActivity: z.string().nullable().optional(),
  lastResult: z.string().nullable().optional(),
  lastActiveAt: z.string().nullable().optional(),
  activityHistory: z.array(AgentActivityEntrySchema).optional(),
});
export type OpenApiAgentItem = z.infer<typeof OpenApiAgentItemSchema>;

// --- B7.3 Reviews (`0.7.0-draft`) ---

export const ReviewStateSchema = z.enum(['RUNNING', 'DONE', 'FAILED']);
export type ReviewState = z.infer<typeof ReviewStateSchema>;

/**
 * Computed by DocGen Core from MODEL findings when state === 'DONE'.
 * Null while RUNNING or when FAILED (never treat FAILED as a verdict or as APPROVED).
 */
export const ReviewVerdictSchema = z.enum(['APPROVED', 'CHANGES_REQUESTED']);
export type ReviewVerdict = z.infer<typeof ReviewVerdictSchema>;

export const ReviewFindingSourceSchema = z.enum(['DOCGEN', 'MODEL']);
export type ReviewFindingSource = z.infer<typeof ReviewFindingSourceSchema>;

export const ReviewFindingCategorySchema = z.enum([
  'SECURITY',
  'QUALITY',
  'ARCHITECTURE',
  'TESTS',
]);
export type ReviewFindingCategory = z.infer<typeof ReviewFindingCategorySchema>;

export const ReviewFindingSeveritySchema = z.enum(['HIGH', 'MEDIUM', 'LOW']);
export type ReviewFindingSeverity = z.infer<typeof ReviewFindingSeveritySchema>;

export const ReviewFailureSchema = z.object({
  code: z.string(),
  message: z.string(),
});
export type ReviewFailure = z.infer<typeof ReviewFailureSchema>;

/**
 * Mirrors OpenAPI 0.7.0-draft `ReviewFinding`.
 * `source: 'DOCGEN'` is a deterministic rule finding (informational);
 * `source: 'MODEL'` is model-generated untrusted text (`path` may not exist on disk).
 */
export const ReviewFindingSchema = z.object({
  source: ReviewFindingSourceSchema,
  category: ReviewFindingCategorySchema,
  severity: ReviewFindingSeveritySchema,
  path: z.string().nullable(),
  message: z.string(),
  suggestion: z.string().nullable(),
});
export type ReviewFinding = z.infer<typeof ReviewFindingSchema>;

/**
 * Mirrors OpenAPI 0.7.0-draft `Review` (`GET /api/v1/tasks/{taskId}/reviews`,
 * `GET /api/v1/tasks/{taskId}/reviews/{number}`, `POST /api/v1/tasks/{taskId}/reviews`).
 * Review identity within the GUI is always composite: `(taskId, number)`.
 */
export const TaskReviewSchema = z.object({
  id: z.string(),
  taskId: z.string(),
  executionId: z.string(),
  number: z.number().int().min(1),
  requested: z.boolean(),
  model: z.string(),
  state: ReviewStateSchema,
  verdict: ReviewVerdictSchema.nullable(),
  summary: z.string().nullable(),
  findings: z.array(ReviewFindingSchema),
  failure: ReviewFailureSchema.nullable(),
  startedAt: z.string(),
  finishedAt: z.string().nullable(),
});
export type TaskReview = z.infer<typeof TaskReviewSchema>;

/**
 * Builds a collision-free composite identifier from `(taskId, number)` so reviews
 * with the same review number across different tasks never collide in state or lists.
 */
export function buildTaskReviewKey(taskId: string, reviewNumber: number): string {
  return `${taskId}::review::${reviewNumber}`;
}

export type ReviewStateOrVerdictFilter = 'ALL' | ReviewVerdict | 'RUNNING' | 'FAILED';

export const ArchitectureComponentSchema = z.object({
  id: z.string(),
  name: z.string(),
  kind: z.string(),
  modulePath: z.string(),
  responsibility: z.string(),
  technologies: z.array(z.string()),
});
export type ArchitectureComponent = z.infer<typeof ArchitectureComponentSchema>;

export const ArchitectureModuleSchema = z.object({
  path: z.string(),
  manifest: z.string().optional(),
  name: z.string().optional(),
  version: z.string().nullable().optional(),
  ecosystem: z.string().optional(),
  parent: z.string().nullable().optional(),
  layer: z.string(),
  description: z.string(),
  fileCount: z.number().nullable().optional(),
  internalDependencies: z.array(z.string()).optional(),
  externalDependencies: z.number().optional(),
  partial: z.boolean().optional(),
  error: z.string().nullable().optional(),
});
export type ArchitectureModule = z.infer<typeof ArchitectureModuleSchema>;

export const ArchitectureDependencySchema = z.object({
  id: z.string(),
  module: z.string().optional(),
  name: z.string(),
  version: z.string().nullable(),
  scope: z.string(),
  ecosystem: z.string(),
  target: z.string().nullable().optional(),
});
export type ArchitectureDependency = z.infer<typeof ArchitectureDependencySchema>;

export const ArchitectureRelationshipSchema = z.object({
  id: z.string(),
  fromComponentId: z.string(),
  toComponentId: z.string(),
  kind: z.string(),
  protocol: z.string().nullable().optional(),
  description: z.string(),
});
export type ArchitectureRelationship = z.infer<typeof ArchitectureRelationshipSchema>;

export const ArchitectureLanguageSchema = z.object({
  name: z.string(),
  files: z.number().int().min(1),
  bytes: z.number().int().min(0),
});
export type ArchitectureLanguage = z.infer<typeof ArchitectureLanguageSchema>;

export const ArchitectureTechnologyEvidenceSchema = z.object({
  name: z.string(),
  evidence: z.array(z.string()),
});
export type ArchitectureTechnologyEvidence = z.infer<typeof ArchitectureTechnologyEvidenceSchema>;

export const ArchitectureEntryPointSchema = z.object({
  kind: z.enum(['MAIN', 'COMMAND', 'CONTAINER', 'WEB_PAGE']),
  name: z.string(),
  path: z.string(),
  module: z.string().nullable(),
});
export type ArchitectureEntryPoint = z.infer<typeof ArchitectureEntryPointSchema>;

export const ArchitectureDocumentIndexSchema = z.object({
  kind: z.string(),
  path: z.string(),
  title: z.string().nullable(),
});
export type ArchitectureDocumentIndex = z.infer<typeof ArchitectureDocumentIndexSchema>;

export const ArchitectureAiAnalysisSchema = z.object({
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
export type ArchitectureAiAnalysis = z.infer<typeof ArchitectureAiAnalysisSchema>;

export const ProjectArchitectureViewSchema = z.object({
  projectId: z.string(),
  projectName: z.string(),
  analysisStatus: AnalysisStatusSchema,
  analyzedAt: z.string().nullable(),
  stale: z.boolean().optional(),
  truncated: z.boolean().optional(),
  filesCount: z.number().int().min(0).optional(),
  bytesCount: z.number().int().min(0).optional(),
  summary: z.string().nullable(),
  components: z.array(ArchitectureComponentSchema),
  modules: z.array(ArchitectureModuleSchema),
  dependencies: z.array(ArchitectureDependencySchema),
  relationships: z.array(ArchitectureRelationshipSchema),
  technologies: z.array(z.string()),
  technologyDetails: z.array(ArchitectureTechnologyEvidenceSchema).optional(),
  languages: z.array(ArchitectureLanguageSchema).optional(),
  entryPoints: z.array(ArchitectureEntryPointSchema).optional(),
  documentation: z.array(ArchitectureDocumentIndexSchema).optional(),
  aiAnalysis: ArchitectureAiAnalysisSchema.nullable().optional(),
  structure: z.array(ProjectStructureNodeSchema),
});
export type ProjectArchitectureView = z.infer<typeof ProjectArchitectureViewSchema>;

/**
 * Mirrors OpenAPI 0.4.0-draft `Snippet` / `SnippetResult` (`GET /api/v1/projects/{projectId}/snippets`).
 * `text` is untrusted repository code (secrets already replaced with `[REDACTED]` by Backend).
 */
export const CodeSnippetSchema = z.object({
  path: z.string(),
  startLine: z.number().int().min(1),
  endLine: z.number().int().min(1),
  language: z.string().nullable(),
  label: z.string().nullable(),
  text: z.string(),
  tokens: z.number().int().min(1),
  score: z.number(),
});
export type CodeSnippet = z.infer<typeof CodeSnippetSchema>;

export const CodeSnippetSearchResultSchema = z.object({
  terms: z.array(z.string()),
  snippets: z.array(CodeSnippetSchema),
  tokens: z.number().int().min(0),
  partial: z.boolean(),
});
export type CodeSnippetSearchResult = z.infer<typeof CodeSnippetSearchResultSchema>;

export interface CodeSnippetSearchParams {
  query: string;
  limit?: number;
  maxTokens?: number;
}

export const DocumentKindSchema = z.enum([
  'README',
  'ARCHITECTURE',
  'ADR',
  'GUIDE',
  'API',
  'OTHER',
]);
export type DocumentKind = z.infer<typeof DocumentKindSchema>;

export const DocumentReferenceSchema = z.object({
  label: z.string(),
  targetPath: z.string(),
  kind: z.enum(['FILE', 'ADR', 'CONTRACT', 'DOC']),
});
export type DocumentReference = z.infer<typeof DocumentReferenceSchema>;

export const DocumentSummarySchema = z.object({
  id: z.string(),
  projectId: z.string(),
  projectName: z.string(),
  title: z.string(),
  kind: DocumentKindSchema,
  path: z.string(),
  source: z.enum(['GENERATED', 'REPOSITORY', 'EDITED']),
  generatedBy: z.string().nullable(),
  updatedAt: z.string(),
  writable: z.boolean().default(false),
});
export type DocumentSummary = z.infer<typeof DocumentSummarySchema>;

export const DocumentDetailSchema = DocumentSummarySchema.extend({
  content: z.string(),
  references: z.array(DocumentReferenceSchema),
});
export type DocumentDetail = z.infer<typeof DocumentDetailSchema>;

export interface DocumentFilterParams {
  projectId?: string | null;
  kind?: DocumentKind | 'ALL';
  query?: string;
}

export const MemorySyncReportSchema = z.object({
  files: z.number().int().min(0),
  added: z.number().int().min(0),
  updated: z.number().int().min(0),
  removed: z.number().int().min(0),
  skipped: z.number().int().min(0),
  truncated: z.boolean(),
  syncedAt: z.string(),
});
export type MemorySyncReport = z.infer<typeof MemorySyncReportSchema>;

export const MemoryNoteCountsSchema = z.object({
  active: z.number().int().min(0),
  proposed: z.number().int().min(0),
  internal: z.number().int().min(0),
  vault: z.number().int().min(0),
  folders: z.number().int().min(0),
});
export type MemoryNoteCounts = z.infer<typeof MemoryNoteCountsSchema>;

export const MemoryStatusSchema = z.object({
  operationalH2: z.object({
    status: z.enum(['HEALTHY', 'DEGRADED', 'UNAVAILABLE']),
    entryCount: z.number(),
    lastUpdatedAt: z.string().nullable(),
  }),
  obsidianVault: z.object({
    connected: z.boolean(),
    optional: z.literal(true),
    vaultPath: z.string().nullable(),
    indexStatus: z.enum(['IDLE', 'INDEXING', 'INDEXED', 'ERROR', 'DISCONNECTED']),
    noteCount: z.number().nullable(),
    includedFolders: z.array(z.string()).optional(),
    available: z.boolean().optional(),
    syncedAt: z.string().nullable().optional(),
  }),
});
export type MemoryStatus = z.infer<typeof MemoryStatusSchema>;

export const MEMORY_SOURCES = ['H2', 'OBSIDIAN'] as const;
export const MemorySourceSchema = z.enum(MEMORY_SOURCES);
export type MemorySource = z.infer<typeof MemorySourceSchema>;

export const MEMORY_SCOPES = ['GLOBAL', 'PROJECT'] as const;
export const MemoryScopeSchema = z.enum(MEMORY_SCOPES);
export type MemoryScope = z.infer<typeof MemoryScopeSchema>;

export const MEMORY_NOTE_STORES = ['INTERNAL', 'VAULT', 'FOLDER'] as const;
export const MemoryNoteStoreSchema = z.enum(MEMORY_NOTE_STORES);
export type MemoryNoteStore = z.infer<typeof MemoryNoteStoreSchema>;

export const MEMORY_NOTE_STATES = ['ACTIVE', 'PROPOSED'] as const;
export const MemoryNoteStateSchema = z.enum(MEMORY_NOTE_STATES);
export type MemoryNoteState = z.infer<typeof MemoryNoteStateSchema>;

export const MEMORY_NOTE_ORIGINS = ['USER', 'AGENT', 'TASK', 'EXTERNAL'] as const;
export const MemoryNoteOriginSchema = z.enum(MEMORY_NOTE_ORIGINS);
export type MemoryNoteOrigin = z.infer<typeof MemoryNoteOriginSchema>;

/**
 * Official OpenAPI 0.3.0-draft `NoteCategory` enum (B5 Memory Engine).
 */
export const MEMORY_CATEGORIES = [
  'PREFERENCE',
  'PRINCIPLE',
  'CONVENTION',
  'OBJECTIVE',
  'STACK',
  'ARCHITECTURE',
  'CONTEXT',
  'DECISION',
  'PROGRESS',
  'PROBLEM',
  'SESSION',
  'AGENT',
] as const;
export const MemoryCategorySchema = z.enum(MEMORY_CATEGORIES);
export type MemoryCategory = z.infer<typeof MemoryCategorySchema>;

export const GLOBAL_ONLY_MEMORY_CATEGORIES: ReadonlySet<MemoryCategory> = new Set([
  'PREFERENCE',
  'PRINCIPLE',
  'CONVENTION',
  'AGENT',
]);

export const PROJECT_REQUIRED_MEMORY_CATEGORIES: ReadonlySet<MemoryCategory> = new Set([
  'OBJECTIVE',
  'STACK',
  'ARCHITECTURE',
  'CONTEXT',
  'DECISION',
]);

export const MemoryEntrySummarySchema = z.object({
  id: z.string(),
  title: z.string(),
  source: MemorySourceSchema,
  store: MemoryNoteStoreSchema.optional(),
  state: MemoryNoteStateSchema.optional(),
  origin: MemoryNoteOriginSchema.optional(),
  scope: MemoryScopeSchema,
  category: MemoryCategorySchema.nullable(),
  projectId: z.string().nullable(),
  projectName: z.string().nullable(),
  summary: z.string(),
  tags: z.array(z.string()),
  updatedAt: z.string(),
  writable: z.boolean().default(false),
  deletable: z.boolean().default(false),
  managed: z.boolean().optional(),
  editedOutside: z.boolean().optional(),
  contentHash: z.string().optional(),
  revisionOf: z.string().nullable().optional(),
  taskId: z.string().nullable().optional(),
  searchScore: z.number().nullable().optional(),
});
export type MemoryEntrySummary = z.infer<typeof MemoryEntrySummarySchema>;

export const MemoryEntryDetailSchema = MemoryEntrySummarySchema.extend({
  content: z.string(),
  filePath: z.string().nullable().optional(),
  recordedBy: z.string(),
  createdAt: z.string(),
});
export type MemoryEntryDetail = z.infer<typeof MemoryEntryDetailSchema>;

export const MemoryHistoryItemSchema = z.object({
  id: z.string(),
  timestamp: z.string(),
  source: MemorySourceSchema,
  action: z.enum([
    'RECORDED',
    'UPDATED',
    'DELETED',
    'INDEXED',
    'VAULT_CONNECTED',
    'VAULT_DISCONNECTED',
    'PROPOSAL_APPROVED',
    'PROPOSAL_REJECTED',
  ]),
  actor: z.string(),
  summary: z.string(),
});
export type MemoryHistoryItem = z.infer<typeof MemoryHistoryItemSchema>;

export const MemoryOverviewSchema = z.object({
  status: MemoryStatusSchema,
  noteCounts: MemoryNoteCountsSchema.optional(),
  lastSyncReport: MemorySyncReportSchema.nullable().optional(),
  categories: z.array(
    z.object({
      category: MemoryCategorySchema,
      count: z.number(),
    }),
  ),
  history: z.array(MemoryHistoryItemSchema),
});
export type MemoryOverview = z.infer<typeof MemoryOverviewSchema>;

export interface MemoryFilterParams {
  source?: MemorySource | 'ALL';
  scope?: MemoryScope | 'ALL';
  category?: MemoryCategory | 'ALL';
  state?: MemoryNoteState | 'ALL';
  projectId?: string | null;
  query?: string;
}

/**
 * Mirrors OpenAPI 0.3.0-draft `NoteCreate` (`POST /api/v1/memory/notes`).
 */
export const CreateMemoryNoteInputSchema = z
  .object({
    category: MemoryCategorySchema,
    projectId: z.string().nullable().optional(),
    title: z
      .string()
      .trim()
      .min(1, 'Note title is required.')
      .max(200, 'Note title must be at most 200 characters.')
      .refine(
        (value) => !/[\r\n]/.test(value) && !hasDisallowedCommentCharacters(value),
        'Note title must be a single line without control characters.',
      ),
    body: z
      .string()
      .trim()
      .min(1, 'Note body is required.')
      .max(100_000, 'Note body must be at most 100,000 characters.'),
  })
  .superRefine((data, ctx) => {
    const hasProject = Boolean(data.projectId && data.projectId.trim().length > 0);
    if (GLOBAL_ONLY_MEMORY_CATEGORIES.has(data.category) && hasProject) {
      ctx.addIssue({
        code: 'custom',
        path: ['projectId'],
        message: `${data.category} notes are global and must not be linked to a project.`,
      });
    }
    if (PROJECT_REQUIRED_MEMORY_CATEGORIES.has(data.category) && !hasProject) {
      ctx.addIssue({
        code: 'custom',
        path: ['projectId'],
        message: `${data.category} notes require selecting a registered project.`,
      });
    }
  });
export type CreateMemoryNoteInput = z.infer<typeof CreateMemoryNoteInputSchema>;

/**
 * Client-side pre-validation before sending an Obsidian vault path to the Backend (`PUT /api/v1/memory/vault`).
 * Canonical filesystem checks and symlink policies remain strictly in the Backend.
 */
export const ConnectObsidianVaultInputSchema = z.object({
  vaultPath: z
    .string()
    .trim()
    .min(1, 'Vault directory path is required.')
    .max(4096, 'Vault directory path is too long.')
    .refine(
      (value) => value.startsWith('/') || /^[A-Za-z]:[\\/]/.test(value),
      'Provide an absolute local path to the Obsidian vault directory.',
    )
    .refine(
      (value) => !value.split(/[\\/]/).includes('..'),
      'Vault path cannot contain parent traversal segments ("..").',
    ),
  includedFolders: z
    .array(z.string().trim().min(1).max(500))
    .max(20, 'At most 20 included folders are allowed.')
    .optional(),
  exportInternalNotes: z.boolean().optional(),
});
export type ConnectObsidianVaultInput = z.infer<typeof ConnectObsidianVaultInputSchema>;

export const InstalledModelSchema = z.object({
  name: z.string(),
  family: z.string().nullable().optional(),
  parameterSize: z.string().nullable().optional(),
  quantization: z.string().nullable().optional(),
  sizeBytes: z.number().nullable().optional(),
  contextWindow: z.number().nullable().optional(),
  modifiedAt: z.string().nullable().optional(),
});
export type InstalledModel = z.infer<typeof InstalledModelSchema>;

export const ModelProviderDetailSchema = z.object({
  id: z.string(),
  provider: z.string(),
  status: z.enum(['AVAILABLE', 'UNAVAILABLE', 'DEGRADED']),
  connectionState: z.enum(['CONNECTED', 'DISCONNECTED', 'ERROR']),
  selectedModel: z.string().nullable(),
  availableModels: z.array(InstalledModelSchema),
  configuration: z.object({
    backendMediatedOnly: z.literal(true),
    runtimeEndpointDisplay: z.string(),
    contextWindow: z.number(),
    maxConcurrentInferences: z.number(),
    requestTimeoutSeconds: z.number(),
  }),
  message: z.string().nullable(),
  checkedAt: z.string(),
});
export type ModelProviderDetail = z.infer<typeof ModelProviderDetailSchema>;

export const SETTING_CATEGORIES = [
  'general',
  'projects',
  'memory',
  'models',
  'agents',
  'interface',
  'system',
] as const;
export const SettingCategorySchema = z.enum(SETTING_CATEGORIES);
export type SettingCategory = z.infer<typeof SettingCategorySchema>;

export const SettingItemSchema = z.object({
  key: z.string(),
  category: SettingCategorySchema,
  label: z.string(),
  description: z.string(),
  valueType: z.enum(['BOOLEAN', 'STRING', 'NUMBER', 'SELECT']),
  value: z.union([z.boolean(), z.string(), z.number()]),
  options: z.array(z.string()).optional(),
  editable: z.boolean(),
  sensitive: z.boolean().default(false),
});
export type SettingItem = z.infer<typeof SettingItemSchema>;

export const SettingsSnapshotSchema = z.object({
  updatedAt: z.string(),
  browserSensitiveStorageAllowed: z.literal(false),
  items: z.array(SettingItemSchema),
});
export type SettingsSnapshot = z.infer<typeof SettingsSnapshotSchema>;

export const ProviderStatusSchema = z.object({
  provider: z.string(),
  status: z.enum(['AVAILABLE', 'UNAVAILABLE', 'DEGRADED']),
  selectedModel: z.string().nullable(),
  installedModelsCount: z.number(),
  message: z.string().nullable(),
});
export type ProviderStatus = z.infer<typeof ProviderStatusSchema>;

export const SystemHealthComponentSchema = z.object({
  name: z.string(),
  state: z.string(),
  detail: z.string().nullable().optional(),
});
export type SystemHealthComponent = z.infer<typeof SystemHealthComponentSchema>;

export const SystemHealthSchema = z.object({
  status: z.enum(['UP', 'DEGRADED']),
  backendVersion: z.string(),
  contractVersion: z.string().nullable().optional(),
  checkedAt: z.string().nullable().optional(),
  components: z.array(SystemHealthComponentSchema).optional(),
  provider: ProviderStatusSchema,
  memory: MemoryStatusSchema,
});
export type SystemHealth = z.infer<typeof SystemHealthSchema>;

export const OverviewSnapshotSchema = z.object({
  health: SystemHealthSchema,
  projects: z.array(ProjectSummarySchema),
  recentTasks: z.array(TaskSummarySchema),
  activeExecutions: z.array(ExecutionSummarySchema),
  agents: z.array(AgentSummarySchema),
  recentActivity: z.array(ActivityItemSchema),
});
export type OverviewSnapshot = z.infer<typeof OverviewSnapshotSchema>;

/**
 * Known SSE event names from docs/api/openapi.yaml (`0.7.0-draft`) plus legacy logical aliases.
 * RealtimeEventSchema intentionally accepts extensible string types per api-conventions.md §1
 * so new backend event types never break an older GUI client.
 */
export const KNOWN_REALTIME_EVENT_TYPES = [
  'stream.reset',
  'task.created',
  'task.state_changed',
  'task.step_started',
  'task.step_completed',
  'task.progress',
  'task.failed',
  'task.completed',
  'agent.activity',
  'tool.result',
  'execution.log',
  'review.finished',
  'analysis.state_changed',
  'memory.note_changed',
  'memory.status_changed',
  // Logical aliases from initial roadmap specification
  'task.updated',
  'execution.started',
  'execution.progress',
  'step.completed',
  'review.completed',
  'execution.failed',
  'execution.completed',
] as const;

export const RealtimeEventSchema = z.object({
  id: z.string(),
  type: z.string().min(1),
  timestamp: z.string(),
  projectId: z.string().nullable().optional(),
  taskId: z.string().nullable().optional(),
  executionId: z.string().nullable().optional(),
  payload: z.record(z.string(), z.unknown()).default({}),
});
export type RealtimeEvent = z.infer<typeof RealtimeEventSchema>;
