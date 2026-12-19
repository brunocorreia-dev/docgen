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
  analysisStatus: z.enum(['NOT_ANALYZED', 'ANALYZING', 'ANALYZED', 'FAILED']),
  detectedStack: z.array(z.string()),
  updatedAt: z.string(),
});
export type ProjectSummary = z.infer<typeof ProjectSummarySchema>;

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
