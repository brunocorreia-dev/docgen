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

export const ProjectDetailSchema = ProjectSummarySchema.extend({
  description: z.string().nullable(),
  repositoryWriteAllowed: z.boolean(),
  createdAt: z.string(),
  structure: z.array(ProjectStructureNodeSchema),
  architecture: ProjectArchitectureInfoSchema.nullable(),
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

export const TaskSummarySchema = z.object({
  id: z.string(),
  projectId: z.string(),
  projectName: z.string(),
  title: z.string(),
  status: TaskStatusSchema,
  activeAgent: AgentRoleSchema.nullable(),
  updatedAt: z.string(),
});
export type TaskSummary = z.infer<typeof TaskSummarySchema>;

export const TaskStepStatusSchema = z.enum([
  'PENDING',
  'RUNNING',
  'COMPLETED',
  'FAILED',
  'SKIPPED',
]);
export type TaskStepStatus = z.infer<typeof TaskStepStatusSchema>;

export const TaskStepSchema = z.object({
  id: z.string(),
  order: z.number(),
  title: z.string(),
  description: z.string(),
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

export const TaskApprovalRecordSchema = z.object({
  id: z.string(),
  decision: z.enum(['APPROVED', 'CANCELLED', 'RESUMED']),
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
 * Capability flags advertised by the Backend for a specific task.
 * The GUI must never hardcode business transition rules independently of the API.
 */
export const TaskAllowedActionsSchema = z.object({
  canApprove: z.boolean(),
  canCancel: z.boolean(),
  canResume: z.boolean(),
});
export type TaskAllowedActions = z.infer<typeof TaskAllowedActionsSchema>;

export const TaskPlanSchema = z.object({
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
}

export interface TaskActionInput {
  note?: string;
}

export const ExecutionSummarySchema = z.object({
  id: z.string(),
  taskId: z.string(),
  taskTitle: z.string(),
  projectId: z.string(),
  agent: AgentRoleSchema,
  status: ExecutionStatusSchema,
  startedAt: z.string(),
  durationMs: z.number().nullable(),
  summary: z.string().nullable(),
});
export type ExecutionSummary = z.infer<typeof ExecutionSummarySchema>;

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
  }),
});
export type MemoryStatus = z.infer<typeof MemoryStatusSchema>;

export const ProviderStatusSchema = z.object({
  provider: z.string(),
  status: z.enum(['AVAILABLE', 'UNAVAILABLE', 'DEGRADED']),
  selectedModel: z.string().nullable(),
  installedModelsCount: z.number(),
  message: z.string().nullable(),
});
export type ProviderStatus = z.infer<typeof ProviderStatusSchema>;

export const SystemHealthSchema = z.object({
  status: z.enum(['UP', 'DEGRADED']),
  backendVersion: z.string(),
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

export const REALTIME_EVENT_TYPES = [
  'task.created',
  'task.updated',
  'execution.started',
  'execution.progress',
  'agent.activity',
  'step.completed',
  'review.completed',
  'execution.failed',
  'execution.completed',
] as const;

export const RealtimeEventSchema = z.object({
  id: z.string(),
  type: z.enum(REALTIME_EVENT_TYPES),
  timestamp: z.string(),
  projectId: z.string().optional(),
  taskId: z.string().optional(),
  executionId: z.string().optional(),
  payload: z.record(z.unknown()).default({}),
});
export type RealtimeEvent = z.infer<typeof RealtimeEventSchema>;
