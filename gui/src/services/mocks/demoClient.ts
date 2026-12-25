import {
  CreateMemoryNoteInputSchema,
  CreateTaskInputSchema,
  MEMORY_CATEGORIES,
  UpdateProjectInputSchema,
  type AgentDetail,
  type ArchitectureDependency,
  type CodeSnippetSearchParams,
  type CodeSnippetSearchResult,
  type ConnectObsidianVaultInput,
  type CreateMemoryNoteInput,
  type CreateTaskInput,
  type DataMode,
  type DocumentDetail,
  type DocumentFilterParams,
  type DocumentSummary,
  type ExecutionDetail,
  type ExecutionFilterParams,
  type ExecutionHistoryPage,
  type ExecutionLogEntry,
  type ExecutionSummary,
  type MemoryEntryDetail,
  type MemoryEntrySummary,
  type MemoryFilterParams,
  type MemoryHistoryItem,
  type MemoryOverview,
  type MemoryStatus,
  type MemorySyncReport,
  type ModelProviderDetail,
  type OverviewSnapshot,
  type ProjectAnalysis,
  type ProjectArchitectureView,
  type ProjectCommandPolicy,
  type ProjectDetail,
  type ProjectSummary,
  type RegisterProjectInput,
  type SettingsSnapshot,
  type StartProjectAnalysisInput,
  type TaskActionInput,
  type TaskAgentActivity,
  type TaskApprovalDecisionInput,
  type TaskDetail,
  type TaskFilterParams,
  type TaskOperation,
  type TaskOperationDetail,
  type TaskRejectionInput,
  type TaskReview,
  type TaskSummary,
  type UpdateProjectInput,
} from '@/types/domain';
import type { ApiRuntimeConfig } from '@/services/api/config';
import type { DataEnvelope, DocGenApiClient } from '@/services/api/docgenClient';
import { ApiError } from '@/services/api/errors';
import {
  OpenApiApprovalDecisionSchema,
  OpenApiRejectionDecisionSchema,
} from '@/services/api/openapiAdapters';
import {
  DEMO_AGENT_DETAILS,
  DEMO_DOCUMENT_DETAILS,
  DEMO_EXECUTION_DETAILS,
  DEMO_MEMORY_ENTRIES,
  DEMO_MEMORY_HISTORY,
  DEMO_MODEL_PROVIDERS,
  DEMO_OVERVIEW_SNAPSHOT,
  DEMO_PROJECT_ARCHITECTURES,
  DEMO_PROJECT_DETAILS,
  DEMO_SETTINGS_SNAPSHOT,
  DEMO_TASK_DETAILS,
  DEMO_TASK_OPERATIONS,
  DEMO_TASK_REVIEWS,
} from './demoFixtures';

/**
 * Explicit development-only demo client backed by isolated per-instance in-memory state.
 * Clones fixture data per instance so mutations stay local to a session or test run
 * without ever pretending to be persistent Backend storage.
 */
class DemoDocGenClient implements DocGenApiClient {
  readonly mode: DataMode = 'demo';
  readonly baseUrl: string;
  private readonly projects: Map<string, ProjectDetail>;
  private readonly tasks: Map<string, TaskDetail>;
  private readonly operationsByTask: Map<string, TaskOperationDetail[]>;
  private readonly executions: Map<string, ExecutionDetail>;
  private readonly agents: AgentDetail[];
  private readonly reviewsByTask: Map<string, TaskReview[]>;
  private readonly analysesByProject = new Map<string, ProjectAnalysis[]>();
  private readonly architectures: Map<string, ProjectArchitectureView>;
  private readonly documents: Map<string, DocumentDetail>;
  private readonly memoryEntries: Map<string, MemoryEntryDetail>;
  private readonly memoryHistory: MemoryHistoryItem[];
  private memoryStatus: MemoryStatus;
  private readonly modelProviders: ModelProviderDetail[];
  private settingsSnapshot: SettingsSnapshot;
  private readonly overviewBase: OverviewSnapshot;

  constructor(config: ApiRuntimeConfig) {
    this.baseUrl = config.baseUrl;
    this.overviewBase = structuredClone(DEMO_OVERVIEW_SNAPSHOT);
    this.projects = new Map(Object.entries(structuredClone(DEMO_PROJECT_DETAILS)));
    this.tasks = new Map(Object.entries(structuredClone(DEMO_TASK_DETAILS)));
    this.operationsByTask = new Map(Object.entries(structuredClone(DEMO_TASK_OPERATIONS)));
    this.executions = new Map(Object.entries(structuredClone(DEMO_EXECUTION_DETAILS)));
    this.agents = structuredClone(DEMO_AGENT_DETAILS);
    this.reviewsByTask = new Map(Object.entries(structuredClone(DEMO_TASK_REVIEWS)));
    this.architectures = new Map(Object.entries(structuredClone(DEMO_PROJECT_ARCHITECTURES)));
    this.documents = new Map(Object.entries(structuredClone(DEMO_DOCUMENT_DETAILS)));
    this.memoryEntries = new Map(Object.entries(structuredClone(DEMO_MEMORY_ENTRIES)));
    this.memoryHistory = structuredClone(DEMO_MEMORY_HISTORY);
    this.memoryStatus = structuredClone(DEMO_OVERVIEW_SNAPSHOT.health.memory);
    this.modelProviders = structuredClone(DEMO_MODEL_PROVIDERS);
    this.settingsSnapshot = structuredClone(DEMO_SETTINGS_SNAPSHOT);
  }

  async getOverview(): Promise<DataEnvelope<OverviewSnapshot>> {
    const projectSummaries = Array.from(this.projects.values()).map(toProjectSummary);
    const taskSummaries = Array.from(this.tasks.values()).map(toTaskSummary);
    const activeExecutions = Array.from(this.executions.values())
      .filter((exec) => exec.status === 'RUNNING' || exec.status === 'PENDING')
      .map(toExecutionSummary);
    const primaryProvider = this.modelProviders[0];

    return {
      data: {
        ...this.overviewBase,
        health: {
          ...this.overviewBase.health,
          memory: this.buildMemoryStatus(),
          provider: primaryProvider
            ? {
                provider: primaryProvider.provider,
                status: primaryProvider.status,
                selectedModel: primaryProvider.selectedModel,
                installedModelsCount: primaryProvider.availableModels.length,
                message: primaryProvider.message,
              }
            : this.overviewBase.health.provider,
        },
        projects: projectSummaries,
        recentTasks: taskSummaries,
        activeExecutions,
      },
      source: 'demo',
    };
  }

  async listProjects(): Promise<DataEnvelope<ProjectSummary[]>> {
    return {
      data: Array.from(this.projects.values()).map(toProjectSummary),
      source: 'demo',
    };
  }

  async getProject(projectId: string): Promise<DataEnvelope<ProjectDetail>> {
    const project = this.projects.get(projectId);
    if (!project) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'PROJECT_NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(project), source: 'demo' };
  }

  async registerProject(input: RegisterProjectInput): Promise<DataEnvelope<ProjectDetail>> {
    const normalizedPath =
      input.repositoryPath.trim().replace(/[\\/]+$/, '') || input.repositoryPath.trim();
    const duplicate = Array.from(this.projects.values()).find(
      (existing) => existing.repositoryPath === normalizedPath,
    );
    if (duplicate) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'REPOSITORY_ALREADY_REGISTERED',
        message: 'This repository path is already registered in another project.',
        retryable: false,
      });
    }

    const now = new Date().toISOString();
    const slug = input.name
      .trim()
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-|-$/g, '');
    const id = `proj-${slug || 'workspace'}-${this.projects.size + 1}`;

    const created: ProjectDetail = {
      id,
      name: input.name.trim(),
      repositoryPath: normalizedPath,
      repositoryStatus: 'AVAILABLE',
      analysisStatus: 'NOT_ANALYZED',
      detectedStack: [],
      createdAt: now,
      updatedAt: now,
      description: null,
      repositoryWriteAllowed: false,
      structure: [],
      architecture: null,
      recentActivity: [
        {
          id: `ACT-DEMO-${Date.now()}`,
          timestamp: now,
          projectId: id,
          projectName: input.name.trim(),
          category: 'SYSTEM',
          actor: 'Demo Fixture',
          message: 'Project registered in memory (demo mode only).',
        },
      ],
      taskCount: 0,
      activeTaskCount: 0,
    };

    this.projects.set(id, created);
    this.architectures.set(id, {
      projectId: id,
      projectName: created.name,
      analysisStatus: 'NOT_ANALYZED',
      analyzedAt: null,
      summary: null,
      technologies: [],
      components: [],
      modules: [],
      dependencies: [],
      relationships: [],
      structure: [],
    });
    return { data: structuredClone(created), source: 'demo' };
  }

  async updateProject(
    projectId: string,
    input: UpdateProjectInput,
  ): Promise<DataEnvelope<ProjectDetail>> {
    const validated = UpdateProjectInputSchema.parse(input);
    const existing = this.projects.get(projectId);
    if (!existing) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }

    const now = new Date().toISOString();
    const updated: ProjectDetail = {
      ...existing,
      name: validated.name ?? existing.name,
      repositoryWriteAllowed:
        validated.repositoryWriteAllowed ?? existing.repositoryWriteAllowed,
      updatedAt: now,
    };
    this.projects.set(projectId, updated);
    return { data: structuredClone(updated), source: 'demo' };
  }

  async removeProject(projectId: string): Promise<void> {
    const existing = this.projects.get(projectId);
    if (!existing) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }

    // Mirror OpenAPI 0.2.0-draft `DELETE /projects/{projectId}` rule: refuse with 409 TASK_ACTIVE
    // while the project still has any unfinished task.
    const hasActiveTask = Array.from(this.tasks.values()).some(
      (task) =>
        task.projectId === projectId &&
        task.status !== 'COMPLETED' &&
        task.status !== 'CANCELLED' &&
        task.status !== 'FAILED',
    );
    if (hasActiveTask) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'TASK_ACTIVE',
        message: `Project "${existing.name}" has active tasks. Cancel active tasks before removing its registration.`,
        retryable: false,
      });
    }

    this.projects.delete(projectId);
    this.architectures.delete(projectId);
  }

  async listTasks(filters?: TaskFilterParams): Promise<DataEnvelope<TaskSummary[]>> {
    const query = filters?.query?.trim().toLowerCase() ?? '';
    const items = Array.from(this.tasks.values())
      .filter((task) => !filters?.projectId || task.projectId === filters.projectId)
      .filter(
        (task) => !filters?.status || filters.status === 'ALL' || task.status === filters.status,
      )
      .filter(
        (task) =>
          !query ||
          task.id.toLowerCase().includes(query) ||
          task.title.toLowerCase().includes(query) ||
          task.projectName.toLowerCase().includes(query),
      )
      .map(toTaskSummary);

    return { data: items, source: 'demo' };
  }

  async createTask(input: CreateTaskInput): Promise<DataEnvelope<TaskDetail>> {
    const validated = CreateTaskInputSchema.parse(input);
    const project = this.projects.get(validated.projectId);
    if (!project) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Project "${validated.projectId}" was not found.`,
        retryable: false,
      });
    }

    const now = new Date().toISOString();
    const id = `TSK-DEMO-${Date.now()}`;
    const created: TaskDetail = {
      id,
      projectId: project.id,
      projectName: project.name,
      title: validated.request,
      model: validated.model?.trim() || 'qwen2.5-coder:14b',
      status: 'CREATED',
      activeAgent: null,
      updatedAt: now,
      objective: validated.request,
      context: 'Created in demo mode (not persisted to Backend).',
      createdAt: now,
      pendingApproval: null,
      failure: null,
      plan: null,
      acceptanceCriteria: [],
      steps: [],
      involvedAgents: ['Orchestrator', 'Planner'],
      affectedFiles: [],
      results: [],
      issues: [],
      approvals: [],
      history: [
        {
          id: `HIS-DEMO-${Date.now()}`,
          timestamp: now,
          actor: 'USER',
          fromStatus: null,
          toStatus: 'CREATED',
          summary: 'Task created in demo mode.',
        },
      ],
      allowedActions: {
        canApprove: false,
        canReject: false,
        canCancel: true,
        canResume: false,
      },
    };
    this.tasks.set(id, created);
    return { data: structuredClone(created), source: 'demo' };
  }

  async getTask(taskId: string): Promise<DataEnvelope<TaskDetail>> {
    const task = this.tasks.get(taskId);
    if (!task) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'TASK_NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(task), source: 'demo' };
  }

  async listTaskActivity(
    taskId: string,
    options?: { after?: number; limit?: number },
  ): Promise<DataEnvelope<TaskAgentActivity[]>> {
    const task = this.tasks.get(taskId);
    if (!task) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }

    const base: TaskAgentActivity[] = [
      {
        sequence: 1,
        agentId: 'orchestrator',
        kind: 'STARTED',
        tool: null,
        outcome: null,
        summary: 'Queued task for Planner',
        at: task.createdAt,
      },
      ...(task.plan
        ? [
            {
              sequence: 2,
              agentId: 'planner',
              kind: 'TOOL' as const,
              tool: 'search_code',
              outcome: 'SUCCEEDED' as const,
              summary: `Inspected ${task.affectedFiles.length} candidate file(s) for plan v${task.plan.version ?? 1}`,
              at: task.plan.generatedAt,
            },
            {
              sequence: 3,
              agentId: 'planner',
              kind: 'FINISHED' as const,
              tool: null,
              outcome: null,
              summary: `Proposed plan v${task.plan.version ?? 1} with ${task.steps.length} step(s)`,
              at: task.plan.generatedAt,
            },
          ]
        : []),
    ];

    const after = options?.after ?? 0;
    const limit = options?.limit ?? 100;
    return {
      data: base.filter((row) => row.sequence > after).slice(0, limit),
      source: 'demo',
    };
  }

  async createSession(): Promise<void> {
    // Demo mode runs strictly on local in-memory fixtures without a backend session cookie.
  }

  async deleteSession(): Promise<void> {
    // No-op in demo mode.
  }

  async listTaskOperations(taskId: string): Promise<DataEnvelope<TaskOperation[]>> {
    if (!this.tasks.has(taskId)) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'TASK_NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    const items = (this.operationsByTask.get(taskId) ?? []).map((op) => {
      const { diffs: _diffs, output: _output, outputCut: _outputCut, ...summary } = op;
      return summary;
    });
    return { data: structuredClone(items), source: 'demo' };
  }

  async getTaskOperation(
    taskId: string,
    operationNumber: number,
  ): Promise<DataEnvelope<TaskOperationDetail>> {
    if (!this.tasks.has(taskId)) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'TASK_NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    const found = (this.operationsByTask.get(taskId) ?? []).find(
      (op) => op.number === operationNumber,
    );
    if (!found) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Operation #${operationNumber} for task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(found), source: 'demo' };
  }

  async approveTask(
    taskId: string,
    input: TaskApprovalDecisionInput,
  ): Promise<DataEnvelope<TaskDetail>> {
    const parsed = OpenApiApprovalDecisionSchema.safeParse({
      kind: input?.kind,
      version: input?.version,
    });
    if (!parsed.success) {
      throw new ApiError({
        kind: 'VALIDATION_ERROR',
        status: 400,
        code: 'VALIDATION_FAILED',
        message: 'Explicit approval kind and integer version are required before confirming.',
        retryable: false,
      });
    }
    const task = this.tasks.get(taskId);
    if (
      task?.pendingApproval &&
      (task.pendingApproval.kind !== parsed.data.kind ||
        task.pendingApproval.version !== parsed.data.version)
    ) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'APPROVAL_OUTDATED',
        message: `Pending approval changed (expected ${task.pendingApproval.kind} #${task.pendingApproval.version}).`,
        retryable: false,
      });
    }
    return this.applyDemoTransition(taskId, 'APPROVED', input.note);
  }

  async rejectTask(taskId: string, input: TaskRejectionInput): Promise<DataEnvelope<TaskDetail>> {
    const parsed = OpenApiRejectionDecisionSchema.safeParse({
      kind: input?.kind,
      version: input?.version,
      comment: input?.comment,
    });
    if (!parsed.success) {
      const issue = parsed.error.issues[0];
      throw new ApiError({
        kind: 'VALIDATION_ERROR',
        status: 400,
        code: 'VALIDATION_FAILED',
        message: issue?.message ?? 'Explicit rejection kind, version, and comment are required.',
        retryable: false,
      });
    }
    const task = this.tasks.get(taskId);
    if (
      task?.pendingApproval &&
      (task.pendingApproval.kind !== parsed.data.kind ||
        task.pendingApproval.version !== parsed.data.version)
    ) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'APPROVAL_OUTDATED',
        message: `Pending approval changed (expected ${task.pendingApproval.kind} #${task.pendingApproval.version}).`,
        retryable: false,
      });
    }
    return this.applyDemoTransition(taskId, 'REJECTED', parsed.data.comment);
  }

  async cancelTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>> {
    return this.applyDemoTransition(taskId, 'CANCELLED', input?.note);
  }

  async resumeTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>> {
    return this.applyDemoTransition(taskId, 'RESUMED', input?.note);
  }

  async executeTask(taskId: string): Promise<DataEnvelope<ExecutionDetail>> {
    const task = this.tasks.get(taskId);
    if (!task) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'TASK_NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    const now = new Date().toISOString();
    const existingForTask = Array.from(this.executions.values()).filter(
      (exec) => exec.taskId === taskId,
    );
    const execId = `exec-demo-${Date.now()}`;
    const execution: ExecutionDetail = {
      id: execId,
      taskId: task.id,
      taskTitle: task.title,
      projectId: task.projectId,
      projectName: task.projectName,
      number: existingForTask.length + 1,
      planVersion: task.plan?.version ?? 1,
      agent: 'Executor',
      status: 'RUNNING',
      startedAt: now,
      finishedAt: null,
      durationMs: null,
      summary: `Run #${existingForTask.length + 1} (Plan v${task.plan?.version ?? 1}) started in Demo Mode`,
      result: null,
      errorMessage: null,
      steps: task.steps.map((s) => ({
        id: `${execId}-step-${s.order}`,
        order: s.order,
        origin: s.origin ?? 'PLAN',
        title: s.title,
        files: s.files,
        status: s.order === 1 ? 'RUNNING' : 'PENDING',
        startedAt: s.order === 1 ? now : null,
        finishedAt: null,
        durationMs: null,
        detail: s.description,
      })),
      logs: [
        {
          id: 'seq-1',
          sequence: 1,
          timestamp: now,
          level: 'INFO',
          message: `Execution ${existingForTask.length + 1} of plan version ${task.plan?.version ?? 1} started (Demo Mode)`,
          source: 'Executor',
        },
      ],
    };
    this.executions.set(execId, execution);
    task.status = 'EXECUTING';
    task.updatedAt = now;
    task.allowedActions = {
      canApprove: false,
      canReject: false,
      canExecute: false,
      canCancel: true,
      canResume: false,
      canReplan: false,
      canDebug: false,
    };
    return { data: structuredClone(execution), source: 'demo' };
  }

  async replanTask(taskId: string): Promise<DataEnvelope<TaskDetail>> {
    const task = this.tasks.get(taskId);
    if (!task) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'TASK_NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    task.status = 'PLANNING';
    task.failure = null;
    task.updatedAt = new Date().toISOString();
    task.allowedActions = {
      canApprove: false,
      canReject: false,
      canExecute: false,
      canCancel: true,
      canResume: false,
      canReplan: false,
      canDebug: false,
    };
    return { data: structuredClone(task), source: 'demo' };
  }

  async debugTask(taskId: string): Promise<DataEnvelope<TaskDetail>> {
    const task = this.tasks.get(taskId);
    if (!task) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'TASK_NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    task.status = 'EXECUTING';
    task.failure = null;
    task.updatedAt = new Date().toISOString();
    task.allowedActions = {
      canApprove: false,
      canReject: false,
      canExecute: false,
      canCancel: true,
      canResume: false,
      canReplan: false,
      canDebug: false,
    };
    return { data: structuredClone(task), source: 'demo' };
  }

  async listTaskExecutions(taskId: string): Promise<DataEnvelope<ExecutionSummary[]>> {
    const items = Array.from(this.executions.values())
      .filter((exec) => exec.taskId === taskId)
      .map(toExecutionSummary);
    return { data: items, source: 'demo' };
  }

  async listExecutions(
    filters?: ExecutionFilterParams,
  ): Promise<DataEnvelope<ExecutionSummary[]>> {
    const query = filters?.query?.trim().toLowerCase() ?? '';
    const items = Array.from(this.executions.values())
      .filter((exec) => !filters?.projectId || exec.projectId === filters.projectId)
      .filter((exec) => !filters?.taskId || exec.taskId === filters.taskId)
      .filter(
        (exec) => !filters?.status || filters.status === 'ALL' || exec.status === filters.status,
      )
      .filter(
        (exec) => !filters?.agent || filters.agent === 'ALL' || exec.agent === filters.agent,
      )
      .filter(
        (exec) =>
          !query ||
          exec.id.toLowerCase().includes(query) ||
          exec.taskId.toLowerCase().includes(query) ||
          exec.taskTitle.toLowerCase().includes(query) ||
          exec.agent.toLowerCase().includes(query),
      )
      .map(toExecutionSummary);

    return { data: items, source: 'demo' };
  }

  async listExecutionsPage(
    filters?: ExecutionFilterParams,
  ): Promise<DataEnvelope<ExecutionHistoryPage>> {
    const envelope = await this.listExecutions(filters);
    return {
      data: {
        items: envelope.data,
        nextCursor: null,
        scannedTasks: new Set(envelope.data.map((e) => e.taskId)).size,
      },
      source: 'demo',
      nextCursor: null,
    };
  }

  async getExecution(executionId: string): Promise<DataEnvelope<ExecutionDetail>> {
    const execution = this.executions.get(executionId);
    if (!execution) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'EXECUTION_NOT_FOUND',
        message: `Execution "${executionId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(execution), source: 'demo' };
  }

  async getExecutionLog(
    executionId: string,
    options?: { after?: number; limit?: number },
  ): Promise<DataEnvelope<ExecutionLogEntry[]>> {
    const execution = this.executions.get(executionId);
    if (!execution) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'EXECUTION_NOT_FOUND',
        message: `Execution "${executionId}" was not found.`,
        retryable: false,
      });
    }
    const after = options?.after ?? 0;
    const logs = execution.logs
      .map((entry, idx) => ({ ...entry, sequence: entry.sequence ?? idx + 1 }))
      .filter((entry) => entry.sequence > after)
      .slice(0, options?.limit ?? 100);
    return { data: structuredClone(logs), source: 'demo' };
  }

  async listAgents(): Promise<DataEnvelope<AgentDetail[]>> {
    return {
      data: structuredClone(this.agents),
      source: 'demo',
    };
  }

  async listTaskReviews(taskId: string): Promise<DataEnvelope<TaskReview[]>> {
    if (!this.tasks.has(taskId)) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    const items = this.reviewsByTask.get(taskId) ?? [];
    return { data: structuredClone(items), source: 'demo' };
  }

  async getTaskReview(taskId: string, reviewNumber: number): Promise<DataEnvelope<TaskReview>> {
    if (!this.tasks.has(taskId)) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    const found = (this.reviewsByTask.get(taskId) ?? []).find(
      (review) => review.number === reviewNumber,
    );
    if (!found) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Review #${reviewNumber} for task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(found), source: 'demo' };
  }

  async requestTaskReview(taskId: string): Promise<DataEnvelope<TaskReview>> {
    const task = this.tasks.get(taskId);
    if (!task) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }
    const isFinished =
      task.status === 'COMPLETED' || task.status === 'FAILED' || task.status === 'CANCELLED';
    if (!isFinished) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'INVALID_STATE',
        message: `Task "${taskId}" is not finished (current state: ${task.status}).`,
        retryable: false,
      });
    }
    const existing = this.reviewsByTask.get(taskId) ?? [];
    if (existing.some((r) => r.state === 'RUNNING')) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'INVALID_STATE',
        message: `Task "${taskId}" already has a review in progress.`,
        retryable: false,
      });
    }
    const nextNumber = existing.length + 1;
    const now = new Date().toISOString();
    const created: TaskReview = {
      id: `demo-rev-${taskId}-${nextNumber}`,
      taskId,
      executionId: `EXE-DEMO-${nextNumber}`,
      number: nextNumber,
      requested: true,
      model: task.model ?? 'qwen2.5-coder:14b',
      state: 'RUNNING',
      verdict: null,
      summary: null,
      findings: [],
      failure: null,
      startedAt: now,
      finishedAt: null,
    };
    this.reviewsByTask.set(taskId, [...existing, created]);
    return { data: structuredClone(created), source: 'demo' };
  }

  async getProjectCommands(projectId: string): Promise<DataEnvelope<ProjectCommandPolicy>> {
    if (!this.projects.has(projectId)) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'PROJECT_NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }
    return {
      data: {
        enabled: true,
        commands: [
          {
            name: 'test',
            line: ['./mvnw', '-q', 'test'],
            timeoutSeconds: 600,
            verification: true,
            preapproved: false,
            updatedAt: '2026-12-22T14:58:31Z',
          },
        ],
      },
      source: 'demo',
    };
  }

  async listProjectAnalyses(projectId: string): Promise<DataEnvelope<ProjectAnalysis[]>> {
    if (!this.projects.has(projectId)) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'PROJECT_NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }
    const items = (this.analysesByProject.get(projectId) ?? []).map((a) => ({
      ...structuredClone(a),
      report: null,
    }));
    return { data: items, source: 'demo' };
  }

  async startProjectAnalysis(
    projectId: string,
    input?: StartProjectAnalysisInput,
  ): Promise<DataEnvelope<ProjectAnalysis>> {
    if (!this.projects.has(projectId)) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'PROJECT_NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }
    const now = new Date().toISOString();
    const id = `analysis-demo-${Date.now()}`;
    const model = input?.model?.trim() || 'qwen3:8b';
    const created: ProjectAnalysis = {
      id,
      projectId,
      state: 'SUCCEEDED',
      model,
      createdAt: now,
      startedAt: now,
      finishedAt: now,
      progress: null,
      failure: null,
      report: {
        id: `report-${id}`,
        projectId,
        operationId: id,
        createdAt: now,
        model,
        promptVersion: '1',
        narrative: {
          summary: 'Demo architectural analysis summary (synthetic fixture).',
          architecture: 'Modular layered architecture with clear API, core, and GUI boundaries.',
          components: [
            {
              name: 'Core',
              description: 'Domain state machine and persistence layer.',
              paths: ['docgen-backend'],
            },
          ],
          observations: ['All declared secrets are redacted before leaving the repository boundary.'],
        },
        facts: {
          languages: [{ name: 'Java', files: 42, lines: 3800 }],
          manifests: [],
          technologies: [{ name: 'Spring Boot', evidence: ['pom.xml'] }],
        },
        analyzedFiles: ['README.md', 'pom.xml'],
        chunks: 1,
        context: {
          included: [
            { path: 'README.md', bytes: 1240, redactions: 0 },
            { path: 'pom.xml', bytes: 2048, redactions: 0 },
          ],
          excluded: [{ path: '.env', reason: 'SENSITIVE_FILE' }],
          bytes: 3288,
          truncated: false,
          redactions: 0,
        },
      },
    };
    const existing = this.analysesByProject.get(projectId) ?? [];
    this.analysesByProject.set(projectId, [created, ...existing]);
    return { data: structuredClone(created), source: 'demo' };
  }

  async getProjectAnalysis(
    projectId: string,
    analysisId: string,
  ): Promise<DataEnvelope<ProjectAnalysis>> {
    const found = (this.analysesByProject.get(projectId) ?? []).find((a) => a.id === analysisId);
    if (!found) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Analysis "${analysisId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(found), source: 'demo' };
  }

  async cancelProjectAnalysis(
    projectId: string,
    analysisId: string,
  ): Promise<DataEnvelope<ProjectAnalysis>> {
    const found = (this.analysesByProject.get(projectId) ?? []).find((a) => a.id === analysisId);
    if (!found) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Analysis "${analysisId}" was not found.`,
        retryable: false,
      });
    }
    found.state = 'CANCELLED';
    found.finishedAt = new Date().toISOString();
    return { data: structuredClone(found), source: 'demo' };
  }

  async getProjectArchitecture(projectId: string): Promise<DataEnvelope<ProjectArchitectureView>> {
    const architecture = this.architectures.get(projectId);
    if (!architecture) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'PROJECT_NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(architecture), source: 'demo' };
  }

  async getProjectDependencies(
    projectId: string,
    moduleManifest?: string | null,
  ): Promise<DataEnvelope<ArchitectureDependency[]>> {
    const architecture = this.architectures.get(projectId);
    if (!architecture) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }
    const items = moduleManifest
      ? architecture.dependencies.filter((dep) => dep.module === moduleManifest)
      : architecture.dependencies;
    return { data: structuredClone(items), source: 'demo' };
  }

  async searchProjectSnippets(
    projectId: string,
    params: CodeSnippetSearchParams,
  ): Promise<DataEnvelope<CodeSnippetSearchResult>> {
    const project = this.projects.get(projectId);
    if (!project) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Project "${projectId}" was not found.`,
        retryable: false,
      });
    }
    const terms = params.query
      .trim()
      .toLowerCase()
      .split(/\s+/)
      .filter(Boolean);
    const architecture = this.architectures.get(projectId);
    const matchingDocs = Array.from(this.documents.values())
      .filter((doc) => doc.projectId === projectId)
      .filter((doc) =>
        terms.some(
          (term) =>
            doc.title.toLowerCase().includes(term) ||
            doc.path.toLowerCase().includes(term) ||
            doc.content.toLowerCase().includes(term),
        ),
      );
    const snippets = matchingDocs.slice(0, params.limit ?? 10).map((doc, idx) => ({
      path: doc.path,
      startLine: 1,
      endLine: Math.min(20, doc.content.split('\n').length),
      language: 'Markdown',
      label: doc.title,
      text: doc.content.slice(0, 600),
      tokens: Math.max(1, Math.ceil(Math.min(600, doc.content.length) / 4)),
      score: Number((5.2 - idx * 0.4).toFixed(2)),
    }));
    const tokens = snippets.reduce((acc, s) => acc + s.tokens, 0);
    return {
      data: {
        terms,
        snippets: architecture?.analysisStatus === 'NOT_ANALYZED' ? [] : snippets,
        tokens,
        partial: false,
      },
      source: 'demo',
    };
  }

  async listDocuments(filters?: DocumentFilterParams): Promise<DataEnvelope<DocumentSummary[]>> {
    const query = filters?.query?.trim().toLowerCase() ?? '';
    const items = Array.from(this.documents.values())
      .filter((doc) => !filters?.projectId || doc.projectId === filters.projectId)
      .filter((doc) => !filters?.kind || filters.kind === 'ALL' || doc.kind === filters.kind)
      .filter(
        (doc) =>
          !query ||
          doc.title.toLowerCase().includes(query) ||
          doc.path.toLowerCase().includes(query) ||
          doc.projectName.toLowerCase().includes(query) ||
          doc.content.toLowerCase().includes(query),
      )
      .map(toDocumentSummary);

    return { data: items, source: 'demo' };
  }

  async getDocument(documentId: string): Promise<DataEnvelope<DocumentDetail>> {
    const doc = this.documents.get(documentId);
    if (!doc) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'DOCUMENT_NOT_FOUND',
        message: `Document "${documentId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(doc), source: 'demo' };
  }

  async getMemoryOverview(): Promise<DataEnvelope<MemoryOverview>> {
    return {
      data: this.buildMemoryOverview(),
      source: 'demo',
    };
  }

  async listMemoryEntries(
    filters?: MemoryFilterParams,
  ): Promise<DataEnvelope<MemoryEntrySummary[]>> {
    const query = filters?.query?.trim().toLowerCase() ?? '';
    const visibleEntries = this.getActiveMemoryEntries()
      .filter(
        (entry) => !filters?.source || filters.source === 'ALL' || entry.source === filters.source,
      )
      .filter(
        (entry) => !filters?.scope || filters.scope === 'ALL' || entry.scope === filters.scope,
      )
      .filter(
        (entry) =>
          !filters?.category || filters.category === 'ALL' || entry.category === filters.category,
      )
      .filter(
        (entry) =>
          !filters?.state ||
          filters.state === 'ALL' ||
          (entry.state ?? 'ACTIVE') === filters.state,
      )
      .filter(
        (entry) =>
          !filters?.projectId || entry.scope === 'GLOBAL' || entry.projectId === filters.projectId,
      )
      .filter(
        (entry) =>
          !query ||
          entry.title.toLowerCase().includes(query) ||
          entry.summary.toLowerCase().includes(query) ||
          entry.content.toLowerCase().includes(query) ||
          entry.tags.some((tag) => tag.toLowerCase().includes(query)),
      )
      .map(toMemoryEntrySummary);

    return { data: visibleEntries, source: 'demo' };
  }

  async getMemoryEntry(entryId: string): Promise<DataEnvelope<MemoryEntryDetail>> {
    const entry = this.memoryEntries.get(entryId);
    if (!entry || (entry.source === 'OBSIDIAN' && !this.memoryStatus.obsidianVault.connected)) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'MEMORY_ENTRY_NOT_FOUND',
        message: `Memory entry "${entryId}" was not found.`,
        retryable: false,
      });
    }
    return { data: structuredClone(entry), source: 'demo' };
  }

  async createMemoryNote(input: CreateMemoryNoteInput): Promise<DataEnvelope<MemoryEntryDetail>> {
    const validated = CreateMemoryNoteInputSchema.parse(input);
    const project = validated.projectId ? this.projects.get(validated.projectId) : null;
    const now = new Date().toISOString();
    const id = `MEM-DEMO-${Date.now()}`;
    const inVault = this.memoryStatus.obsidianVault.connected;
    const created: MemoryEntryDetail = {
      id,
      title: validated.title,
      source: inVault ? 'OBSIDIAN' : 'H2',
      store: inVault ? 'VAULT' : 'INTERNAL',
      state: 'ACTIVE',
      origin: 'USER',
      scope: validated.projectId ? 'PROJECT' : 'GLOBAL',
      category: validated.category,
      projectId: validated.projectId ?? null,
      projectName: project?.name ?? null,
      summary: validated.body.slice(0, 140),
      tags: [],
      createdAt: now,
      updatedAt: now,
      recordedBy: 'Local User (Demo)',
      filePath: inVault ? `DocGen/${validated.title}.md` : null,
      managed: true,
      editedOutside: false,
      contentHash: '0'.repeat(64),
      writable: true,
      deletable: false,
      content: validated.body,
    };
    this.memoryEntries.set(id, created);
    this.memoryHistory.unshift({
      id: `MH-DEMO-${Date.now()}`,
      timestamp: now,
      source: created.source,
      action: 'RECORDED',
      actor: 'Local User (Demo)',
      summary: `Created ${validated.category} note "${validated.title}".`,
    });
    return { data: structuredClone(created), source: 'demo' };
  }

  async connectObsidianVault(
    input: ConnectObsidianVaultInput,
  ): Promise<DataEnvelope<MemoryOverview>> {
    const normalizedPath = input.vaultPath.trim().replace(/[\\/]+$/, '') || input.vaultPath.trim();
    const obsidianCount = Array.from(this.memoryEntries.values()).filter(
      (entry) => entry.source === 'OBSIDIAN',
    ).length;
    const now = new Date().toISOString();

    this.memoryStatus = {
      ...this.memoryStatus,
      obsidianVault: {
        connected: true,
        optional: true,
        vaultPath: normalizedPath,
        indexStatus: 'INDEXED',
        noteCount: obsidianCount,
        includedFolders: input.includedFolders ?? [],
        available: true,
        syncedAt: now,
      },
    };

    this.memoryHistory.unshift({
      id: `MH-DEMO-${Date.now()}`,
      timestamp: now,
      source: 'OBSIDIAN',
      action: 'VAULT_CONNECTED',
      actor: 'Local Engineer (Demo)',
      summary: `Connected optional Obsidian vault at ${normalizedPath} (${obsidianCount} Markdown note indexed).`,
    });

    return {
      data: {
        ...this.buildMemoryOverview(),
        lastSyncReport: {
          files: obsidianCount,
          added: obsidianCount,
          updated: 0,
          removed: 0,
          skipped: 0,
          truncated: false,
          syncedAt: now,
        },
      },
      source: 'demo',
    };
  }

  async disconnectObsidianVault(): Promise<DataEnvelope<MemoryOverview>> {
    const previousPath = this.memoryStatus.obsidianVault.vaultPath;
    this.memoryStatus = {
      ...this.memoryStatus,
      obsidianVault: {
        connected: false,
        optional: true,
        vaultPath: null,
        indexStatus: 'DISCONNECTED',
        noteCount: null,
        includedFolders: [],
        available: undefined,
        syncedAt: null,
      },
    };

    this.memoryHistory.unshift({
      id: `MH-DEMO-${Date.now()}`,
      timestamp: new Date().toISOString(),
      source: 'OBSIDIAN',
      action: 'VAULT_DISCONNECTED',
      actor: 'Local Engineer (Demo)',
      summary: previousPath
        ? `Disconnected Obsidian vault (${previousPath}). Operational H2 memory remains active.`
        : 'Disconnected Obsidian vault. Operational H2 memory remains active.',
    });

    return { data: this.buildMemoryOverview(), source: 'demo' };
  }

  async syncObsidianVault(): Promise<DataEnvelope<MemorySyncReport>> {
    if (!this.memoryStatus.obsidianVault.connected) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'VAULT_NOT_CONNECTED',
        message: 'No Obsidian vault is currently connected.',
        retryable: false,
      });
    }
    const now = new Date().toISOString();
    const obsidianCount = Array.from(this.memoryEntries.values()).filter(
      (entry) => entry.source === 'OBSIDIAN',
    ).length;
    this.memoryStatus = {
      ...this.memoryStatus,
      obsidianVault: {
        ...this.memoryStatus.obsidianVault,
        syncedAt: now,
      },
    };
    return {
      data: {
        files: obsidianCount,
        added: 0,
        updated: 0,
        removed: 0,
        skipped: 0,
        truncated: false,
        syncedAt: now,
      },
      source: 'demo',
    };
  }

  async updateMemoryEntry(
    entryId: string,
    input: { content?: string; title?: string; baseHash?: string },
  ): Promise<DataEnvelope<MemoryEntryDetail>> {
    const entry = this.memoryEntries.get(entryId);
    if (!entry) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'MEMORY_ENTRY_NOT_FOUND',
        message: `Memory entry "${entryId}" was not found.`,
        retryable: false,
      });
    }
    if (!entry.writable) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'NOTE_READ_ONLY',
        message: 'The Backend does not authorize editing this memory entry.',
        retryable: false,
      });
    }

    const now = new Date().toISOString();
    const updated: MemoryEntryDetail = {
      ...entry,
      title: input.title?.trim() || entry.title,
      content: input.content ?? entry.content,
      updatedAt: now,
    };
    this.memoryEntries.set(entryId, updated);
    this.memoryHistory.unshift({
      id: `MH-DEMO-${Date.now()}`,
      timestamp: now,
      source: entry.source,
      action: 'UPDATED',
      actor: 'Local Engineer (Demo)',
      summary: `Updated memory entry "${updated.title}".`,
    });
    return { data: structuredClone(updated), source: 'demo' };
  }

  async approveMemoryNote(noteId: string): Promise<DataEnvelope<MemoryEntryDetail>> {
    const entry = this.memoryEntries.get(noteId);
    if (!entry) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Memory note "${noteId}" was not found.`,
        retryable: false,
      });
    }
    if (entry.state !== 'PROPOSED') {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'INVALID_STATE',
        message: 'Only proposed notes can be approved.',
        retryable: false,
      });
    }
    const now = new Date().toISOString();
    const approved: MemoryEntryDetail = {
      ...entry,
      state: 'ACTIVE',
      writable: true,
      tags: entry.tags.filter((tag) => tag !== 'PROPOSED'),
      updatedAt: now,
    };
    this.memoryEntries.set(noteId, approved);
    this.memoryHistory.unshift({
      id: `MH-DEMO-${Date.now()}`,
      timestamp: now,
      source: approved.source,
      action: 'PROPOSAL_APPROVED',
      actor: 'Local User (Demo)',
      summary: `Approved proposed note "${approved.title}".`,
    });
    return { data: structuredClone(approved), source: 'demo' };
  }

  async rejectMemoryNote(noteId: string): Promise<void> {
    const entry = this.memoryEntries.get(noteId);
    if (!entry) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'NOT_FOUND',
        message: `Memory note "${noteId}" was not found.`,
        retryable: false,
      });
    }
    this.memoryEntries.delete(noteId);
    this.memoryHistory.unshift({
      id: `MH-DEMO-${Date.now()}`,
      timestamp: new Date().toISOString(),
      source: entry.source,
      action: 'PROPOSAL_REJECTED',
      actor: 'Local User (Demo)',
      summary: `Rejected proposed note "${entry.title}".`,
    });
  }

  async deleteMemoryEntry(entryId: string): Promise<void> {
    const entry = this.memoryEntries.get(entryId);
    if (!entry) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'MEMORY_ENTRY_NOT_FOUND',
        message: `Memory entry "${entryId}" was not found.`,
        retryable: false,
      });
    }
    if (!entry.deletable) {
      throw new ApiError({
        kind: 'PERMISSION_DENIED',
        status: 403,
        code: 'MEMORY_DELETE_NOT_ALLOWED',
        message: 'The Backend does not authorize deleting this memory entry.',
        retryable: false,
      });
    }

    this.memoryEntries.delete(entryId);
    this.memoryHistory.unshift({
      id: `MH-DEMO-${Date.now()}`,
      timestamp: new Date().toISOString(),
      source: entry.source,
      action: 'DELETED',
      actor: 'Local Engineer (Demo)',
      summary: `Deleted operational memory entry "${entry.title}".`,
    });
  }

  async listModelProviders(): Promise<DataEnvelope<ModelProviderDetail[]>> {
    return {
      data: structuredClone(this.modelProviders),
      source: 'demo',
    };
  }

  async selectModel(
    providerId: string,
    modelName: string,
  ): Promise<DataEnvelope<ModelProviderDetail>> {
    const provider = this.modelProviders.find((item) => item.id === providerId);
    if (!provider) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'PROVIDER_NOT_FOUND',
        message: `AI provider "${providerId}" was not found.`,
        retryable: false,
      });
    }
    const model = provider.availableModels.find((m) => m.name === modelName);
    if (!model) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'MODEL_NOT_FOUND',
        message: `Model "${modelName}" is not installed on provider ${provider.provider}.`,
        retryable: false,
      });
    }

    provider.selectedModel = model.name;
    if (model.contextWindow) {
      provider.configuration.contextWindow = model.contextWindow;
    }
    provider.checkedAt = new Date().toISOString();
    return { data: structuredClone(provider), source: 'demo' };
  }

  async getSettings(): Promise<DataEnvelope<SettingsSnapshot>> {
    return {
      data: structuredClone(this.settingsSnapshot),
      source: 'demo',
    };
  }

  async updateSettings(
    updates: Record<string, boolean | string | number>,
  ): Promise<DataEnvelope<SettingsSnapshot>> {
    const nextItems = this.settingsSnapshot.items.map((item) => {
      if (!(item.key in updates)) {
        return item;
      }
      if (!item.editable) {
        throw new ApiError({
          kind: 'PERMISSION_DENIED',
          status: 403,
          code: 'SETTING_READ_ONLY',
          message: `Setting "${item.key}" is enforced by the Backend and cannot be changed.`,
          retryable: false,
        });
      }
      return {
        ...item,
        value: updates[item.key]!,
      };
    });

    this.settingsSnapshot = {
      ...this.settingsSnapshot,
      updatedAt: new Date().toISOString(),
      items: nextItems,
    };

    return {
      data: structuredClone(this.settingsSnapshot),
      source: 'demo',
    };
  }

  private getActiveMemoryEntries(): MemoryEntryDetail[] {
    const connected = this.memoryStatus.obsidianVault.connected;
    return Array.from(this.memoryEntries.values()).filter(
      (entry) => entry.source === 'H2' || connected,
    );
  }

  private buildMemoryStatus(): MemoryStatus {
    const h2Count = Array.from(this.memoryEntries.values()).filter(
      (entry) => entry.source === 'H2',
    ).length;
    const obsidianCount = Array.from(this.memoryEntries.values()).filter(
      (entry) => entry.source === 'OBSIDIAN',
    ).length;

    return {
      operationalH2: {
        ...this.memoryStatus.operationalH2,
        entryCount: h2Count,
      },
      obsidianVault: this.memoryStatus.obsidianVault.connected
        ? { ...this.memoryStatus.obsidianVault, noteCount: obsidianCount }
        : this.memoryStatus.obsidianVault,
    };
  }

  private buildMemoryOverview(): MemoryOverview {
    const active = this.getActiveMemoryEntries();
    const counts = new Map<string, number>();
    for (const entry of active) {
      if (entry.category) {
        counts.set(entry.category, (counts.get(entry.category) ?? 0) + 1);
      }
    }

    const activeCount = active.filter((e) => (e.state ?? 'ACTIVE') === 'ACTIVE').length;
    const proposedCount = active.filter((e) => e.state === 'PROPOSED').length;
    const internalCount = active.filter((e) => (e.store ?? (e.source === 'H2' ? 'INTERNAL' : 'VAULT')) === 'INTERNAL').length;
    const vaultCount = active.filter((e) => e.store === 'VAULT').length;
    const folderCount = active.filter((e) => e.store === 'FOLDER').length;

    return {
      status: this.buildMemoryStatus(),
      noteCounts: {
        active: activeCount,
        proposed: proposedCount,
        internal: internalCount,
        vault: vaultCount,
        folders: folderCount,
      },
      categories: MEMORY_CATEGORIES.map((category) => ({
        category,
        count: counts.get(category) ?? 0,
      })).filter((entry) => entry.count > 0),
      history: structuredClone(this.memoryHistory),
    };
  }

  private applyDemoTransition(
    taskId: string,
    decision: 'APPROVED' | 'REJECTED' | 'CANCELLED' | 'RESUMED',
    note?: string,
  ): DataEnvelope<TaskDetail> {
    const task = this.tasks.get(taskId);
    if (!task) {
      throw new ApiError({
        kind: 'NOT_FOUND',
        status: 404,
        code: 'TASK_NOT_FOUND',
        message: `Task "${taskId}" was not found.`,
        retryable: false,
      });
    }

    const canReject =
      task.allowedActions.canReject ??
      (task.status === 'WAITING_APPROVAL' && task.allowedActions.canApprove);
    const canExecute =
      (decision === 'APPROVED' && task.allowedActions.canApprove) ||
      (decision === 'REJECTED' && canReject) ||
      (decision === 'CANCELLED' && task.allowedActions.canCancel) ||
      (decision === 'RESUMED' && task.allowedActions.canResume);

    if (!canExecute) {
      throw new ApiError({
        kind: 'CONFLICT',
        status: 409,
        code: 'INVALID_TASK_TRANSITION',
        message: `Action ${decision} is not permitted for task ${taskId} in state ${task.status}.`,
        retryable: false,
      });
    }

    if (decision === 'REJECTED' && !note?.trim()) {
      throw new ApiError({
        kind: 'VALIDATION_ERROR',
        status: 400,
        code: 'VALIDATION_FAILED',
        message: 'A rejection comment is required.',
        fieldErrors: [{ field: 'comment', message: 'must not be blank' }],
        retryable: false,
      });
    }

    const now = new Date().toISOString();
    const previousStatus = task.status;
    const nextStatus =
      decision === 'APPROVED'
        ? 'APPROVED'
        : decision === 'REJECTED'
          ? 'PLANNING'
          : decision === 'CANCELLED'
            ? 'CANCELLED'
            : 'EXECUTING';

    const updated: TaskDetail = {
      ...task,
      status: nextStatus,
      updatedAt: now,
      pendingApproval: null,
      approvals: [
        ...task.approvals,
        {
          id: `APR-DEMO-${Date.now()}`,
          decision,
          decidedBy: 'Local Engineer (Demo)',
          decidedAt: now,
          note: note?.trim() || null,
        },
      ],
      history: [
        ...task.history,
        {
          id: `HIS-DEMO-${Date.now()}`,
          timestamp: now,
          actor: 'Local Engineer (Demo)',
          fromStatus: previousStatus,
          toStatus: nextStatus,
          summary: note?.trim()
            ? `${decision} in demo mode: ${note.trim()}`
            : `Task marked ${nextStatus} in demo mode.`,
        },
      ],
      allowedActions: {
        canApprove: false,
        canReject: false,
        canCancel: nextStatus !== 'CANCELLED',
        canResume: nextStatus === 'CANCELLED',
      },
    };

    this.tasks.set(taskId, updated);
    return { data: structuredClone(updated), source: 'demo' };
  }
}

function toProjectSummary(detail: ProjectDetail): ProjectSummary {
  return {
    id: detail.id,
    name: detail.name,
    repositoryPath: detail.repositoryPath,
    repositoryStatus: detail.repositoryStatus,
    analysisStatus: detail.analysisStatus,
    detectedStack: detail.detectedStack,
    updatedAt: detail.updatedAt,
  };
}

function toTaskSummary(detail: TaskDetail): TaskSummary {
  return {
    id: detail.id,
    projectId: detail.projectId,
    projectName: detail.projectName,
    title: detail.title,
    model: detail.model ?? null,
    status: detail.status,
    activeAgent: detail.activeAgent,
    updatedAt: detail.updatedAt,
  };
}

function toExecutionSummary(detail: ExecutionDetail): ExecutionSummary {
  return {
    id: detail.id,
    taskId: detail.taskId,
    taskTitle: detail.taskTitle,
    projectId: detail.projectId,
    projectName: detail.projectName,
    agent: detail.agent,
    status: detail.status,
    startedAt: detail.startedAt,
    durationMs: detail.durationMs,
    summary: detail.summary,
  };
}

function toDocumentSummary(detail: DocumentDetail): DocumentSummary {
  return {
    id: detail.id,
    projectId: detail.projectId,
    projectName: detail.projectName,
    title: detail.title,
    kind: detail.kind,
    path: detail.path,
    source: detail.source,
    generatedBy: detail.generatedBy,
    updatedAt: detail.updatedAt,
    writable: detail.writable,
  };
}

function toMemoryEntrySummary(detail: MemoryEntryDetail): MemoryEntrySummary {
  return {
    id: detail.id,
    title: detail.title,
    source: detail.source,
    store: detail.store,
    state: detail.state,
    origin: detail.origin,
    scope: detail.scope,
    category: detail.category,
    projectId: detail.projectId,
    projectName: detail.projectName,
    summary: detail.summary,
    tags: detail.tags,
    updatedAt: detail.updatedAt,
    writable: detail.writable,
    deletable: detail.deletable,
    managed: detail.managed,
    editedOutside: detail.editedOutside,
    contentHash: detail.contentHash,
    revisionOf: detail.revisionOf,
    taskId: detail.taskId,
    searchScore: detail.searchScore,
  };
}

export function createDemoDocGenClient(config: ApiRuntimeConfig): DocGenApiClient {
  return new DemoDocGenClient(config);
}
