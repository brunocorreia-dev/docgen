import { z } from 'zod';
import {
  AGENT_ROLES,
  CreateMemoryNoteInputSchema,
  CreateTaskInputSchema,
  DocumentDetailSchema,
  DocumentSummarySchema,
  MEMORY_CATEGORIES,
  ModelProviderDetailSchema,
  OpenApiAgentItemSchema,
  ProjectArchitectureViewSchema,
  ProjectDetailSchema,
  ProjectSummarySchema,
  SettingsSnapshotSchema,
  TaskDetailSchema,
  TaskSummarySchema,
  UpdateProjectInputSchema,
  type AgentDetail,
  type AgentRole,
  type AgentRuntimeState,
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
  type ExecutionLogLine,
  type ExecutionSummary,
  type MemoryEntryDetail,
  type MemoryEntrySummary,
  type MemoryFilterParams,
  type MemoryHistoryItem,
  type MemoryOverview,
  type MemoryStatus,
  type MemorySyncReport,
  type ModelProviderDetail,
  type OpenApiAgentItem,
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
} from '@/services/mocks/demoFixtures';
import type { ApiRuntimeConfig } from './config';
import { ApiError, isApiError } from './errors';
import { HttpClient } from './httpClient';
import {
  OPENAPI_TASK_ID_PREFIX_PATTERN,
  OpenApiAgentActivitySchema,
  OpenApiAnalysisCreateSchema,
  OpenApiApprovalDecisionSchema,
  OpenApiArchitectureSchema,
  OpenApiCommandPolicySchema,
  OpenApiDependencyListSchema,
  OpenApiExecutionLogLineSchema,
  OpenApiExecutionSchema,
  OpenApiMemoryStatusSchema,
  OpenApiNoteCreateSchema,
  OpenApiNoteDetailSchema,
  OpenApiNotePageSchema,
  OpenApiNoteUpdateSchema,
  OpenApiOperationDetailSchema,
  OpenApiOperationSchema,
  OpenApiPlanSchema,
  OpenApiProjectAnalysisSchema,
  OpenApiProjectInspectionSchema,
  OpenApiProjectPageSchema,
  OpenApiProjectSchema,
  OpenApiRejectionDecisionSchema,
  OpenApiReviewSchema,
  OpenApiSearchResultSchema,
  OpenApiSnippetResultSchema,
  OpenApiSyncReportSchema,
  OpenApiSystemStatusSchema,
  OpenApiTaskCreateSchema,
  OpenApiTaskPageSchema,
  OpenApiTaskSchema,
  OpenApiTaskTransitionSchema,
  OpenApiVaultConnectSchema,
  OpenApiVaultConnectedSchema,
  OpenApiVersionInfoSchema,
  normalizeOpenApiArchitecture,
  normalizeOpenApiDependencies,
  normalizeOpenApiExecutionDetail,
  normalizeOpenApiExecutionLogLine,
  normalizeOpenApiExecutionSummary,
  normalizeOpenApiMemoryOverview,
  normalizeOpenApiNoteDetail,
  normalizeOpenApiNoteSummary,
  normalizeOpenApiProjectDetail,
  normalizeOpenApiProjectSummary,
  normalizeOpenApiSystemStatus,
  normalizeOpenApiTaskDetail,
  normalizeOpenApiTaskSummary,
  type OpenApiExecution,
  type OpenApiMemoryStatus,
  type OpenApiPlan,
  type OpenApiProjectInspection,
  type OpenApiTaskTransition,
  type OpenApiVersionInfo,
} from './openapiAdapters';

export interface DataEnvelope<T> {
  data: T;
  source: DataMode;
  nextCursor?: string | null;
}

export interface DocGenApiClient {
  readonly mode: DataMode;
  readonly baseUrl: string;
  createSession(code: string): Promise<void>;
  deleteSession(): Promise<void>;
  getOverview(signal?: AbortSignal): Promise<DataEnvelope<OverviewSnapshot>>;
  listProjects(signal?: AbortSignal): Promise<DataEnvelope<ProjectSummary[]>>;
  getProject(projectId: string, signal?: AbortSignal): Promise<DataEnvelope<ProjectDetail>>;
  registerProject(input: RegisterProjectInput): Promise<DataEnvelope<ProjectDetail>>;
  updateProject(projectId: string, input: UpdateProjectInput): Promise<DataEnvelope<ProjectDetail>>;
  removeProject(projectId: string): Promise<void>;
  listTasks(filters?: TaskFilterParams, signal?: AbortSignal): Promise<DataEnvelope<TaskSummary[]>>;
  createTask(input: CreateTaskInput): Promise<DataEnvelope<TaskDetail>>;
  getTask(taskId: string, signal?: AbortSignal): Promise<DataEnvelope<TaskDetail>>;
  listTaskActivity(
    taskId: string,
    options?: { after?: number; limit?: number },
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskAgentActivity[]>>;
  listTaskOperations(
    taskId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskOperation[]>>;
  getTaskOperation(
    taskId: string,
    operationNumber: number,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskOperationDetail>>;
  approveTask(
    taskId: string,
    input: TaskApprovalDecisionInput,
  ): Promise<DataEnvelope<TaskDetail>>;
  rejectTask(taskId: string, input: TaskRejectionInput): Promise<DataEnvelope<TaskDetail>>;
  cancelTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>>;
  resumeTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>>;
  executeTask(taskId: string): Promise<DataEnvelope<ExecutionDetail>>;
  replanTask(taskId: string): Promise<DataEnvelope<TaskDetail>>;
  debugTask(taskId: string): Promise<DataEnvelope<TaskDetail>>;
  listTaskExecutions(
    taskId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionSummary[]>>;
  listExecutions(
    filters?: ExecutionFilterParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionSummary[]>>;
  listExecutionsPage(
    filters?: ExecutionFilterParams,
    options?: { cursor?: string | null; limit?: number },
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionHistoryPage>>;
  getExecution(executionId: string, signal?: AbortSignal): Promise<DataEnvelope<ExecutionDetail>>;
  getExecutionLog(
    executionId: string,
    options?: { after?: number; limit?: number },
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionLogEntry[]>>;
  listAgents(signal?: AbortSignal): Promise<DataEnvelope<AgentDetail[]>>;
  listTaskReviews(taskId: string, signal?: AbortSignal): Promise<DataEnvelope<TaskReview[]>>;
  getTaskReview(
    taskId: string,
    reviewNumber: number,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskReview>>;
  requestTaskReview(taskId: string): Promise<DataEnvelope<TaskReview>>;
  getProjectCommands(
    projectId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ProjectCommandPolicy>>;
  listProjectAnalyses(
    projectId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ProjectAnalysis[]>>;
  startProjectAnalysis(
    projectId: string,
    input?: StartProjectAnalysisInput,
  ): Promise<DataEnvelope<ProjectAnalysis>>;
  getProjectAnalysis(
    projectId: string,
    analysisId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ProjectAnalysis>>;
  cancelProjectAnalysis(
    projectId: string,
    analysisId: string,
  ): Promise<DataEnvelope<ProjectAnalysis>>;
  getProjectArchitecture(
    projectId: string,
    signal?: AbortSignal,
    options?: { refresh?: boolean },
  ): Promise<DataEnvelope<ProjectArchitectureView>>;
  getProjectDependencies(
    projectId: string,
    moduleManifest?: string | null,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ArchitectureDependency[]>>;
  searchProjectSnippets(
    projectId: string,
    params: CodeSnippetSearchParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<CodeSnippetSearchResult>>;
  listDocuments(
    filters?: DocumentFilterParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<DocumentSummary[]>>;
  getDocument(documentId: string, signal?: AbortSignal): Promise<DataEnvelope<DocumentDetail>>;
  getMemoryOverview(signal?: AbortSignal): Promise<DataEnvelope<MemoryOverview>>;
  listMemoryEntries(
    filters?: MemoryFilterParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<MemoryEntrySummary[]>>;
  getMemoryEntry(entryId: string, signal?: AbortSignal): Promise<DataEnvelope<MemoryEntryDetail>>;
  createMemoryNote(input: CreateMemoryNoteInput): Promise<DataEnvelope<MemoryEntryDetail>>;
  connectObsidianVault(input: ConnectObsidianVaultInput): Promise<DataEnvelope<MemoryOverview>>;
  disconnectObsidianVault(): Promise<DataEnvelope<MemoryOverview>>;
  syncObsidianVault(): Promise<DataEnvelope<MemorySyncReport>>;
  updateMemoryEntry(
    entryId: string,
    input: { content?: string; title?: string; baseHash?: string },
  ): Promise<DataEnvelope<MemoryEntryDetail>>;
  approveMemoryNote(noteId: string): Promise<DataEnvelope<MemoryEntryDetail>>;
  rejectMemoryNote(noteId: string): Promise<void>;
  deleteMemoryEntry(entryId: string): Promise<void>;
  listModelProviders(signal?: AbortSignal): Promise<DataEnvelope<ModelProviderDetail[]>>;
  selectModel(providerId: string, modelName: string): Promise<DataEnvelope<ModelProviderDetail>>;
  getSettings(signal?: AbortSignal): Promise<DataEnvelope<SettingsSnapshot>>;
  updateSettings(
    updates: Record<string, boolean | string | number>,
  ): Promise<DataEnvelope<SettingsSnapshot>>;
}

const AGENT_ID_TO_ROLE: Record<string, AgentRole> = {
  orchestrator: 'Orchestrator',
  planner: 'Planner',
  executor: 'Executor',
  reviewer: 'Reviewer',
  debugger: 'Debugger',
  documenter: 'Documenter',
  memory: 'Memory Agent',
  'memory-agent': 'Memory Agent',
  memory_agent: 'Memory Agent',
};

const ProjectListResponseSchema = z.union([
  OpenApiProjectPageSchema,
  z.array(ProjectSummarySchema),
]);

const ProjectSingleResponseSchema = z.union([ProjectDetailSchema, OpenApiProjectSchema]);

const TaskListResponseSchema = z.union([OpenApiTaskPageSchema, z.array(TaskSummarySchema)]);

const TaskSingleResponseSchema = z.union([TaskDetailSchema, OpenApiTaskSchema]);

/**
 * Adapts an OpenAPI 0.2.0-draft `GET /api/v1/agents` item into `AgentDetail`.
 * Enforces the operational invariant that an IDLE agent is never presented as actively working.
 */
export function normalizeOpenApiAgent(item: OpenApiAgentItem): AgentDetail {
  const matchedByName = AGENT_ROLES.find(
    (role) => role.toLowerCase() === item.name.trim().toLowerCase(),
  );
  const role: AgentRole =
    matchedByName ?? AGENT_ID_TO_ROLE[item.id.trim().toLowerCase()] ?? 'Orchestrator';

  const state: AgentRuntimeState =
    item.status === 'BUSY' || item.status === 'WORKING'
      ? 'WORKING'
      : item.status === 'ERROR'
        ? 'ERROR'
        : item.status === 'UNAVAILABLE'
          ? 'UNAVAILABLE'
          : 'IDLE';

  const isActivelyWorking = state === 'WORKING';
  const currentTaskId = isActivelyWorking ? (item.currentTaskId ?? null) : null;
  const currentExecutionId = isActivelyWorking ? (item.currentExecutionId ?? null) : null;
  const currentActivity = isActivelyWorking
    ? (item.currentActivity ?? (currentTaskId ? `Active on task ${currentTaskId}` : null))
    : null;

  return {
    id: item.id,
    role,
    responsibility: item.description,
    capabilities: item.capabilities,
    available: item.available ?? state !== 'UNAVAILABLE',
    state,
    currentTaskId,
    currentExecutionId,
    currentActivity,
    lastResult: item.lastResult ?? null,
    lastActiveAt: item.lastActiveAt ?? null,
    activityHistory: item.activityHistory ?? [],
  };
}

/**
 * Live HTTP implementation targeting the local DocGen REST API exclusively.
 * Aligned to OpenAPI 0.2.0-draft (Backend B4: System, Session, Projects, Tasks, Events)
 * while gracefully handling `x-status: planned` endpoints (`GET /agents` -> 404 until B7)
 * and keeping proposed REST clients ready for Backend phases B5–B8.
 * Never contacts Ollama or local filesystem/vault paths directly from the browser.
 */
class HttpDocGenClient implements DocGenApiClient {
  readonly mode: DataMode = 'live';
  readonly baseUrl: string;
  private readonly http: HttpClient;

  constructor(config: ApiRuntimeConfig, fetchImpl?: typeof fetch) {
    this.baseUrl = config.baseUrl;
    this.http = new HttpClient({
      baseUrl: config.baseUrl,
      timeoutMs: config.requestTimeoutMs,
      fetchImpl,
    });
  }

  async createSession(code: string): Promise<void> {
    await this.http.request<void>('/api/v1/session', {
      method: 'POST',
      body: { code },
    });
  }

  async deleteSession(): Promise<void> {
    await this.http.request<void>('/api/v1/session', {
      method: 'DELETE',
    });
  }

  /**
   * Composes the Overview workspace directly from OpenAPI 0.5.0-draft endpoints
   * (`GET /system/status`, `/system/version`, `/projects`, `/tasks`, `/agents`, and `/memory`).
   * Tolerates `404 NOT_FOUND` on `/agents` or `/memory` for older B4 servers without failing Overview.
   */
  async getOverview(signal?: AbortSignal): Promise<DataEnvelope<OverviewSnapshot>> {
    const systemStatus = await this.http.request('/api/v1/system/status', {
      method: 'GET',
      signal,
      schema: OpenApiSystemStatusSchema,
    });

    const [versionResult, projectsEnvelope, tasksEnvelope, agentsEnvelope, memoryStatus] =
      await Promise.all([
        this.http
          .request<OpenApiVersionInfo>('/api/v1/system/version', {
            method: 'GET',
            signal,
            schema: OpenApiVersionInfoSchema,
          })
          .catch(() => null),
        this.listProjects(signal),
        this.listTasks(undefined, signal),
        this.listAgents(signal).catch((error: unknown) => {
          if (isApiError(error) && error.kind === 'NOT_FOUND') {
            return { data: [] as AgentDetail[], source: 'live' as const };
          }
          throw error;
        }),
        this.http
          .request<OpenApiMemoryStatus>('/api/v1/memory', {
            method: 'GET',
            signal,
            schema: OpenApiMemoryStatusSchema,
          })
          .catch((error: unknown) => {
            if (isApiError(error) && error.kind === 'NOT_FOUND') {
              return null;
            }
            return null;
          }),
      ]);

    const projectNames = new Map(projectsEnvelope.data.map((project) => [project.id, project.name]));
    const recentTasks = tasksEnvelope.data.map((task) => ({
      ...task,
      projectName: projectNames.get(task.projectId) ?? task.projectName,
    }));

    return {
      data: {
        health: normalizeOpenApiSystemStatus(systemStatus, versionResult, memoryStatus),
        projects: projectsEnvelope.data,
        recentTasks,
        activeExecutions: [],
        agents: agentsEnvelope.data.map((agent) => ({
          role: agent.role,
          responsibility: agent.responsibility,
          available: agent.available,
          state: agent.state,
          currentTaskId: agent.currentTaskId,
          currentActivity: agent.currentActivity,
          lastResult: agent.lastResult,
          lastActiveAt: agent.lastActiveAt,
        })),
        recentActivity: [],
      },
      source: 'live',
    };
  }

  async listProjects(signal?: AbortSignal): Promise<DataEnvelope<ProjectSummary[]>> {
    const raw = await this.http.request('/api/v1/projects', {
      method: 'GET',
      signal,
      schema: ProjectListResponseSchema,
    });
    if (Array.isArray(raw)) {
      return { data: raw, source: 'live', nextCursor: null };
    }
    return {
      data: raw.items.map((item) => normalizeOpenApiProjectSummary(item)),
      source: 'live',
      nextCursor: raw.nextCursor,
    };
  }

  async getProject(projectId: string, signal?: AbortSignal): Promise<DataEnvelope<ProjectDetail>> {
    const encodedId = encodeURIComponent(projectId);
    const raw = await this.http.request(`/api/v1/projects/${encodedId}`, {
      method: 'GET',
      signal,
      schema: ProjectSingleResponseSchema,
    });

    if ('structure' in raw) {
      return { data: raw, source: 'live' };
    }

    let inspection: OpenApiProjectInspection | null = null;
    let repositoryUnavailable = false;
    try {
      inspection = await this.http.request(`/api/v1/projects/${encodedId}/inspection`, {
        method: 'GET',
        signal,
        schema: OpenApiProjectInspectionSchema,
      });
    } catch (error) {
      if (isApiError(error) && error.code === 'REPOSITORY_UNAVAILABLE') {
        repositoryUnavailable = true;
      } else if (!isApiError(error) || error.kind !== 'NOT_FOUND') {
        throw error;
      }
    }

    return {
      data: normalizeOpenApiProjectDetail(raw, inspection, { repositoryUnavailable }),
      source: 'live',
    };
  }

  async registerProject(input: RegisterProjectInput): Promise<DataEnvelope<ProjectDetail>> {
    // OpenAPI 0.2.0-draft `ProjectCreate` enforces `additionalProperties: false` with `{ path, name }`.
    const payload: { path: string; name?: string } = {
      path: input.repositoryPath,
    };
    if (input.name.trim()) {
      payload.name = input.name.trim();
    }
    const raw = await this.http.request('/api/v1/projects', {
      method: 'POST',
      body: payload,
      schema: ProjectSingleResponseSchema,
    });
    const detail = 'structure' in raw ? raw : normalizeOpenApiProjectDetail(raw);
    return { data: detail, source: 'live' };
  }

  async updateProject(
    projectId: string,
    input: UpdateProjectInput,
  ): Promise<DataEnvelope<ProjectDetail>> {
    // OpenAPI 0.2.0-draft `ProjectUpdate` uses JSON merge semantics with `additionalProperties: false`.
    const validated = UpdateProjectInputSchema.parse(input);
    const body: Record<string, unknown> = {};
    if (validated.name !== undefined) body.name = validated.name;
    if (validated.repositoryWriteAllowed !== undefined) {
      body.repositoryWriteAllowed = validated.repositoryWriteAllowed;
    }

    const raw = await this.http.request(`/api/v1/projects/${encodeURIComponent(projectId)}`, {
      method: 'PATCH',
      body,
      schema: ProjectSingleResponseSchema,
    });
    const detail = 'structure' in raw ? raw : normalizeOpenApiProjectDetail(raw);
    return { data: detail, source: 'live' };
  }

  async removeProject(projectId: string): Promise<void> {
    await this.http.request<void>(`/api/v1/projects/${encodeURIComponent(projectId)}`, {
      method: 'DELETE',
    });
  }

  async listTasks(
    filters?: TaskFilterParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskSummary[]>> {
    const params = new URLSearchParams();
    if (filters?.projectId) params.set('projectId', filters.projectId);
    // OpenAPI 0.2.0-draft `GET /tasks` filters by repeated `state` query parameter.
    if (filters?.status && filters.status !== 'ALL') params.set('state', filters.status);

    // OpenAPI 0.2.0-draft `idPrefix` matches short CLI hex IDs (8 hex chars) / UUID prefixes.
    // Require >= 4 chars with at least one digit or hyphen so plain words like "add" stay text search.
    const trimmedQuery = filters?.query?.trim() ?? '';
    const usedServerIdPrefix =
      trimmedQuery.length >= 4 &&
      /[0-9-]/.test(trimmedQuery) &&
      OPENAPI_TASK_ID_PREFIX_PATTERN.test(trimmedQuery);
    if (usedServerIdPrefix) {
      params.set('idPrefix', trimmedQuery);
    }
    if (filters?.cursor) {
      params.set('cursor', filters.cursor);
    }
    if (filters?.limit !== undefined && Number.isFinite(filters.limit)) {
      const clamped = Math.min(100, Math.max(1, Math.trunc(filters.limit)));
      params.set('limit', String(clamped));
    }

    const querySuffix = params.toString() ? `?${params.toString()}` : '';
    const raw = await this.http.request(`/api/v1/tasks${querySuffix}`, {
      method: 'GET',
      signal,
      schema: TaskListResponseSchema,
    });

    const nextCursor = Array.isArray(raw) ? null : raw.nextCursor;
    let tasks: TaskSummary[] = Array.isArray(raw)
      ? raw
      : raw.items.map((item) => normalizeOpenApiTaskSummary(item));

    const queryText = trimmedQuery.toLowerCase();
    if (queryText && !usedServerIdPrefix) {
      tasks = tasks.filter(
        (task) =>
          task.id.toLowerCase().includes(queryText) ||
          task.title.toLowerCase().includes(queryText) ||
          task.projectName.toLowerCase().includes(queryText),
      );
    }

    return { data: tasks, source: 'live', nextCursor };
  }

  async createTask(input: CreateTaskInput): Promise<DataEnvelope<TaskDetail>> {
    // OpenAPI 0.5.0-draft `TaskCreate` (`POST /api/v1/tasks`, `additionalProperties: false`).
    const validated = CreateTaskInputSchema.parse(input);
    const body = OpenApiTaskCreateSchema.parse({
      projectId: validated.projectId,
      request: validated.request,
      ...(validated.model?.trim() ? { model: validated.model.trim() } : {}),
    });
    const raw = await this.http.request('/api/v1/tasks', {
      method: 'POST',
      body,
      schema: TaskSingleResponseSchema,
    });
    const detail = 'allowedActions' in raw ? raw : normalizeOpenApiTaskDetail(raw);
    return { data: detail, source: 'live' };
  }

  async getTask(taskId: string, signal?: AbortSignal): Promise<DataEnvelope<TaskDetail>> {
    const encodedId = encodeURIComponent(taskId);
    const raw = await this.http.request(`/api/v1/tasks/${encodedId}`, {
      method: 'GET',
      signal,
      schema: TaskSingleResponseSchema,
    });

    if ('allowedActions' in raw) {
      return { data: raw, source: 'live' };
    }

    const [plan, transitions, executions] = await Promise.all([
      this.http
        .request<OpenApiPlan>(`/api/v1/tasks/${encodedId}/plan`, {
          method: 'GET',
          signal,
          schema: OpenApiPlanSchema,
        })
        .catch((error: unknown) => {
          if (isApiError(error) && error.kind === 'NOT_FOUND') return null;
          throw error;
        }),
      this.http
        .request<OpenApiTaskTransition[]>(`/api/v1/tasks/${encodedId}/transitions`, {
          method: 'GET',
          signal,
          schema: z.array(OpenApiTaskTransitionSchema),
        })
        .catch((error: unknown) => {
          if (isApiError(error) && error.kind === 'NOT_FOUND') return [];
          throw error;
        }),
      this.http
        .request<OpenApiExecution[]>(`/api/v1/tasks/${encodedId}/executions`, {
          method: 'GET',
          signal,
          schema: z.array(OpenApiExecutionSchema),
        })
        .catch((error: unknown) => {
          // Older 0.5.0-draft servers do not expose /executions yet; degrade gracefully.
          if (isApiError(error) && (error.kind === 'NOT_FOUND' || error.status === 405)) return [];
          throw error;
        }),
    ]);

    return {
      data: normalizeOpenApiTaskDetail(raw, { plan, transitions, executions }),
      source: 'live',
    };
  }

  async listTaskActivity(
    taskId: string,
    options?: { after?: number; limit?: number },
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskAgentActivity[]>> {
    const params = new URLSearchParams();
    if (options?.after !== undefined && options.after > 0) {
      params.set('after', String(options.after));
    }
    if (options?.limit !== undefined) {
      params.set('limit', String(options.limit));
    }
    const querySuffix = params.toString() ? `?${params.toString()}` : '';
    const data = await this.http.request<TaskAgentActivity[]>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/activity${querySuffix}`,
      {
        method: 'GET',
        signal,
        schema: z.array(OpenApiAgentActivitySchema),
      },
    );
    return { data, source: 'live' };
  }

  async listTaskOperations(
    taskId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskOperation[]>> {
    const data = await this.http.request<TaskOperation[]>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/operations`,
      {
        method: 'GET',
        signal,
        schema: z.array(OpenApiOperationSchema),
      },
    );
    return { data, source: 'live' };
  }

  async getTaskOperation(
    taskId: string,
    operationNumber: number,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskOperationDetail>> {
    if (!Number.isInteger(operationNumber) || operationNumber < 1) {
      throw new ApiError({
        kind: 'VALIDATION_ERROR',
        status: 400,
        code: 'VALIDATION_FAILED',
        message: 'Operation number must be a positive integer.',
        retryable: false,
      });
    }
    const data = await this.http.request<TaskOperationDetail>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/operations/${operationNumber}`,
      {
        method: 'GET',
        signal,
        schema: OpenApiOperationDetailSchema,
      },
    );
    return { data, source: 'live' };
  }

  async approveTask(
    taskId: string,
    input: TaskApprovalDecisionInput,
  ): Promise<DataEnvelope<TaskDetail>> {
    // OpenAPI `ApprovalDecision` enforces `additionalProperties: false` with explicit `{ kind, version }`.
    // Never default missing kind or version — sending a guessed consent payload is unsafe.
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
    const raw = await this.http.request(`/api/v1/tasks/${encodeURIComponent(taskId)}/approve`, {
      method: 'POST',
      body: parsed.data,
      schema: TaskSingleResponseSchema,
    });
    const detail = 'allowedActions' in raw ? raw : normalizeOpenApiTaskDetail(raw);
    return { data: detail, source: 'live' };
  }

  async rejectTask(taskId: string, input: TaskRejectionInput): Promise<DataEnvelope<TaskDetail>> {
    // OpenAPI `RejectionDecision` enforces explicit `{ kind, version, comment }` (1..4000 chars).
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
    const raw = await this.http.request(`/api/v1/tasks/${encodeURIComponent(taskId)}/reject`, {
      method: 'POST',
      body: parsed.data,
      schema: TaskSingleResponseSchema,
    });
    const detail = 'allowedActions' in raw ? raw : normalizeOpenApiTaskDetail(raw);
    return { data: detail, source: 'live' };
  }

  async cancelTask(taskId: string): Promise<DataEnvelope<TaskDetail>> {
    // OpenAPI 0.1.1-draft `POST /tasks/{taskId}/cancel` takes no body and responds with 202 + Task.
    const raw = await this.http.request(`/api/v1/tasks/${encodeURIComponent(taskId)}/cancel`, {
      method: 'POST',
      schema: TaskSingleResponseSchema,
    });
    const detail = 'allowedActions' in raw ? raw : normalizeOpenApiTaskDetail(raw);
    return { data: detail, source: 'live' };
  }

  async resumeTask(taskId: string): Promise<DataEnvelope<TaskDetail>> {
    // OpenAPI 0.1.1-draft `POST /tasks/{taskId}/resume` takes no body and responds with 200 + Task.
    const raw = await this.http.request(`/api/v1/tasks/${encodeURIComponent(taskId)}/resume`, {
      method: 'POST',
      schema: TaskSingleResponseSchema,
    });
    const detail = 'allowedActions' in raw ? raw : normalizeOpenApiTaskDetail(raw);
    return { data: detail, source: 'live' };
  }

  async executeTask(taskId: string): Promise<DataEnvelope<ExecutionDetail>> {
    // OpenAPI 0.6.0-draft `POST /tasks/{taskId}/execute` takes no body and responds with 201 + Execution.
    const raw = await this.http.request<OpenApiExecution>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/execute`,
      {
        method: 'POST',
        schema: OpenApiExecutionSchema,
      },
    );
    return { data: normalizeOpenApiExecutionDetail(raw, []), source: 'live' };
  }

  async replanTask(taskId: string): Promise<DataEnvelope<TaskDetail>> {
    // OpenAPI 0.6.0-draft `POST /tasks/{taskId}/replan` takes no body and responds with 200 + Task.
    const raw = await this.http.request(`/api/v1/tasks/${encodeURIComponent(taskId)}/replan`, {
      method: 'POST',
      schema: TaskSingleResponseSchema,
    });
    const detail = 'allowedActions' in raw ? raw : normalizeOpenApiTaskDetail(raw);
    return { data: detail, source: 'live' };
  }

  async debugTask(taskId: string): Promise<DataEnvelope<TaskDetail>> {
    // OpenAPI 0.7.0-draft `POST /tasks/{taskId}/debug` takes no body and responds with 200 + Task.
    const raw = await this.http.request(`/api/v1/tasks/${encodeURIComponent(taskId)}/debug`, {
      method: 'POST',
      schema: TaskSingleResponseSchema,
    });
    const detail = 'allowedActions' in raw ? raw : normalizeOpenApiTaskDetail(raw);
    return { data: detail, source: 'live' };
  }

  async listTaskExecutions(
    taskId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionSummary[]>> {
    const raw = await this.http.request<OpenApiExecution[]>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/executions`,
      {
        method: 'GET',
        signal,
        schema: z.array(OpenApiExecutionSchema),
      },
    );
    return {
      data: raw.map((exec) => normalizeOpenApiExecutionSummary(exec)),
      source: 'live',
    };
  }

  private async fetchExecutionsForTasks(
    tasks: Array<{ id: string; title: string; projectId: string; projectName: string }>,
    signal?: AbortSignal,
    maxConcurrency = 6,
  ): Promise<ExecutionSummary[]> {
    if (tasks.length === 0) return [];
    const results: ExecutionSummary[][] = new Array(tasks.length);
    let nextIndex = 0;

    const worker = async () => {
      while (true) {
        if (signal?.aborted) {
          throw new DOMException('The operation was aborted.', 'AbortError');
        }
        const current = nextIndex;
        nextIndex += 1;
        if (current >= tasks.length) return;
        const task = tasks[current]!;
        try {
          const raw = await this.http.request<OpenApiExecution[]>(
            `/api/v1/tasks/${encodeURIComponent(task.id)}/executions`,
            {
              method: 'GET',
              signal,
              schema: z.array(OpenApiExecutionSchema),
            },
          );
          results[current] = raw.map((exec) =>
            normalizeOpenApiExecutionSummary(exec, {
              taskTitle: task.title,
              projectId: task.projectId,
              projectName: task.projectName,
            }),
          );
        } catch (error) {
          if (isApiError(error) && (error.kind === 'NOT_FOUND' || error.status === 405)) {
            results[current] = [];
            continue;
          }
          throw error;
        }
      }
    };

    const workerCount = Math.min(Math.max(1, maxConcurrency), tasks.length);
    await Promise.all(Array.from({ length: workerCount }, () => worker()));
    return results.flat();
  }

  private filterAndDedupeExecutions(
    executions: ExecutionSummary[],
    filters?: ExecutionFilterParams,
  ): ExecutionSummary[] {
    const query = filters?.query?.trim().toLowerCase() ?? '';
    const byId = new Map<string, ExecutionSummary>();
    for (const exec of executions) {
      if (!byId.has(exec.id)) {
        byId.set(exec.id, exec);
      }
    }
    return Array.from(byId.values())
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
      .sort((a, b) => Date.parse(b.startedAt) - Date.parse(a.startedAt));
  }

  private async fetchDirectTaskExecutions(
    taskId: string,
    filters?: ExecutionFilterParams,
    signal?: AbortSignal,
  ): Promise<ExecutionSummary[]> {
    // Direct lookup per P2-01: never scan task pages when taskId is already known.
    // Query task metadata first so nonexistent taskId propagates 404 NOT_FOUND distinctly
    // from an existing task with zero executions, and incompatible projectId returns empty.
    const rawTask = await this.http.request(`/api/v1/tasks/${encodeURIComponent(taskId)}`, {
      method: 'GET',
      signal,
      schema: TaskSingleResponseSchema,
    });
    const taskProjectId = rawTask.projectId;
    if (filters?.projectId && taskProjectId !== filters.projectId) {
      return [];
    }
    const taskTitle =
      'request' in rawTask ? rawTask.request : 'title' in rawTask ? rawTask.title : taskId;
    const projectName =
      'projectName' in rawTask && typeof rawTask.projectName === 'string'
        ? rawTask.projectName
        : taskProjectId;

    let rawExecutions: OpenApiExecution[];
    try {
      rawExecutions = await this.http.request<OpenApiExecution[]>(
        `/api/v1/tasks/${encodeURIComponent(taskId)}/executions`,
        {
          method: 'GET',
          signal,
          schema: z.array(OpenApiExecutionSchema),
        },
      );
    } catch (error) {
      if (isApiError(error) && (error.kind === 'NOT_FOUND' || error.status === 405)) {
        return [];
      }
      throw error;
    }

    const mapped = rawExecutions.map((exec) =>
      normalizeOpenApiExecutionSummary(exec, {
        taskTitle,
        projectId: taskProjectId,
        projectName,
      }),
    );
    return this.filterAndDedupeExecutions(mapped, filters);
  }

  async listExecutionsPage(
    filters?: ExecutionFilterParams,
    options?: { cursor?: string | null; limit?: number },
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionHistoryPage>> {
    const trimmedTaskId = filters?.taskId?.trim();
    if (trimmedTaskId) {
      const items = await this.fetchDirectTaskExecutions(trimmedTaskId, filters, signal);
      return {
        data: { items, nextCursor: null, scannedTasks: 1 },
        source: 'live',
        nextCursor: null,
      };
    }

    const tasksEnvelope = await this.listTasks(
      {
        projectId: filters?.projectId ?? undefined,
        ...(options?.cursor ? { cursor: options.cursor } : {}),
        ...(options?.limit !== undefined ? { limit: options.limit } : {}),
      },
      signal,
    );

    const uniqueTasks: TaskSummary[] = [];
    const seenTaskIds = new Set<string>();
    for (const task of tasksEnvelope.data) {
      if (!seenTaskIds.has(task.id)) {
        seenTaskIds.add(task.id);
        uniqueTasks.push(task);
      }
    }

    const rawItems = await this.fetchExecutionsForTasks(uniqueTasks, signal);
    const items = this.filterAndDedupeExecutions(rawItems, filters);
    const nextCursor = tasksEnvelope.nextCursor ?? null;

    return {
      data: {
        items,
        nextCursor,
        scannedTasks: uniqueTasks.length,
      },
      source: 'live',
      nextCursor,
    };
  }

  async listExecutions(
    filters?: ExecutionFilterParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionSummary[]>> {
    // OpenAPI 0.6.0/0.7.0-draft has no global GET /executions endpoint — executions are listed
    // per task via GET /api/v1/tasks/{taskId}/executions.
    const trimmedTaskId = filters?.taskId?.trim();
    if (trimmedTaskId) {
      const items = await this.fetchDirectTaskExecutions(trimmedTaskId, filters, signal);
      return { data: items, source: 'live' };
    }

    const allTasks: TaskSummary[] = [];
    const seenTaskIds = new Set<string>();
    const seenCursors = new Set<string>();
    let cursor: string | null = null;

    // Traverse all cursor pages with loop guard so tasks beyond page 1 (default limit 25)
    // are never silently hidden.
    while (true) {
      if (signal?.aborted) {
        throw new DOMException('The operation was aborted.', 'AbortError');
      }
      const page = await this.listTasks(
        {
          projectId: filters?.projectId ?? undefined,
          ...(cursor ? { cursor, limit: 100 } : {}),
        },
        signal,
      );
      for (const task of page.data) {
        if (!seenTaskIds.has(task.id)) {
          seenTaskIds.add(task.id);
          allTasks.push(task);
        }
      }

      const nextCursor = page.nextCursor ?? null;
      if (!nextCursor || nextCursor.trim().length === 0 || seenCursors.has(nextCursor)) {
        break;
      }
      seenCursors.add(nextCursor);
      cursor = nextCursor;
    }

    const rawExecutions = await this.fetchExecutionsForTasks(allTasks, signal);
    const items = this.filterAndDedupeExecutions(rawExecutions, filters);
    return { data: items, source: 'live' };
  }

  async getExecution(
    executionId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionDetail>> {
    const encodedId = encodeURIComponent(executionId);
    const fetchAllPersistedLogLines = async (): Promise<ExecutionLogLine[]> => {
      const MAX_LOG_PAGE = 500;
      const collected: ExecutionLogLine[] = [];
      let after = 0;

      while (true) {
        if (signal?.aborted) {
          throw new DOMException('The operation was aborted.', 'AbortError');
        }
        const query = after > 0 ? `?after=${after}&limit=${MAX_LOG_PAGE}` : `?limit=${MAX_LOG_PAGE}`;
        const page = await this.http
          .request<ExecutionLogLine[]>(`/api/v1/executions/${encodedId}/log${query}`, {
            method: 'GET',
            signal,
            schema: z.array(OpenApiExecutionLogLineSchema),
          })
          .catch((error: unknown) => {
            if (
              after === 0 &&
              isApiError(error) &&
              (error.kind === 'NOT_FOUND' || error.status === 405)
            ) {
              return [] as ExecutionLogLine[];
            }
            throw error;
          });

        if (page.length === 0) break;
        collected.push(...page);
        const maxSeq = page.reduce((acc, line) => (line.sequence > acc ? line.sequence : acc), after);
        if (page.length < MAX_LOG_PAGE || maxSeq <= after) {
          break;
        }
        after = maxSeq;
      }
      return collected;
    };

    const [rawExec, rawLogs] = await Promise.all([
      this.http.request<OpenApiExecution>(`/api/v1/executions/${encodedId}`, {
        method: 'GET',
        signal,
        schema: OpenApiExecutionSchema,
      }),
      fetchAllPersistedLogLines(),
    ]);

    const taskMeta = await this.http
      .request(`/api/v1/tasks/${encodeURIComponent(rawExec.taskId)}`, {
        method: 'GET',
        signal,
        schema: TaskSingleResponseSchema,
      })
      .catch(() => null);

    const taskTitle =
      taskMeta && 'request' in taskMeta
        ? taskMeta.request
        : taskMeta && 'title' in taskMeta
          ? taskMeta.title
          : undefined;
    const projectId = taskMeta?.projectId;
    const projectName =
      taskMeta && 'projectName' in taskMeta ? taskMeta.projectName : undefined;

    return {
      data: normalizeOpenApiExecutionDetail(rawExec, rawLogs, {
        taskTitle,
        projectId,
        projectName,
      }),
      source: 'live',
    };
  }

  async getExecutionLog(
    executionId: string,
    options?: { after?: number; limit?: number },
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ExecutionLogEntry[]>> {
    const params = new URLSearchParams();
    if (options?.after !== undefined && options.after > 0) {
      params.set('after', String(options.after));
    }
    if (options?.limit !== undefined && Number.isFinite(options.limit)) {
      const clamped = Math.min(500, Math.max(1, Math.trunc(options.limit)));
      params.set('limit', String(clamped));
    }
    const querySuffix = params.toString() ? `?${params.toString()}` : '';
    const lines = await this.http.request<ExecutionLogLine[]>(
      `/api/v1/executions/${encodeURIComponent(executionId)}/log${querySuffix}`,
      {
        method: 'GET',
        signal,
        schema: z.array(OpenApiExecutionLogLineSchema),
      },
    );
    return {
      data: lines.map(normalizeOpenApiExecutionLogLine),
      source: 'live',
    };
  }

  async listAgents(signal?: AbortSignal): Promise<DataEnvelope<AgentDetail[]>> {
    const rawAgents = await this.http.request<OpenApiAgentItem[]>('/api/v1/agents', {
      method: 'GET',
      signal,
      schema: z.array(OpenApiAgentItemSchema),
    });
    return {
      data: rawAgents.map(normalizeOpenApiAgent),
      source: 'live',
    };
  }

  async listTaskReviews(
    taskId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskReview[]>> {
    const data = await this.http.request<TaskReview[]>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/reviews`,
      {
        method: 'GET',
        signal,
        schema: z.array(OpenApiReviewSchema),
      },
    );
    return { data, source: 'live' };
  }

  async getTaskReview(
    taskId: string,
    reviewNumber: number,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskReview>> {
    if (!Number.isInteger(reviewNumber) || reviewNumber < 1) {
      throw new ApiError({
        kind: 'VALIDATION_ERROR',
        status: 400,
        code: 'VALIDATION_FAILED',
        message: 'Review number must be a positive integer.',
        retryable: false,
      });
    }
    const data = await this.http.request<TaskReview>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/reviews/${reviewNumber}`,
      {
        method: 'GET',
        signal,
        schema: OpenApiReviewSchema,
      },
    );
    return { data, source: 'live' };
  }

  async requestTaskReview(taskId: string): Promise<DataEnvelope<TaskReview>> {
    const data = await this.http.request<TaskReview>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/reviews`,
      {
        method: 'POST',
        schema: OpenApiReviewSchema,
      },
    );
    return { data, source: 'live' };
  }

  async getProjectCommands(
    projectId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ProjectCommandPolicy>> {
    // Strictly read-only in GUI per docs/api/frontend-integration.md §11 (writes return 403 TOKEN_REQUIRED).
    const data = await this.http.request<ProjectCommandPolicy>(
      `/api/v1/projects/${encodeURIComponent(projectId)}/commands`,
      {
        method: 'GET',
        signal,
        schema: OpenApiCommandPolicySchema,
      },
    );
    return { data, source: 'live' };
  }

  async listProjectAnalyses(
    projectId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ProjectAnalysis[]>> {
    const data = await this.http.request<ProjectAnalysis[]>(
      `/api/v1/projects/${encodeURIComponent(projectId)}/analyses`,
      {
        method: 'GET',
        signal,
        schema: z.array(OpenApiProjectAnalysisSchema),
      },
    );
    return { data, source: 'live' };
  }

  async startProjectAnalysis(
    projectId: string,
    input?: StartProjectAnalysisInput,
  ): Promise<DataEnvelope<ProjectAnalysis>> {
    const parsed = OpenApiAnalysisCreateSchema.safeParse(input ?? {});
    if (!parsed.success) {
      throw new ApiError({
        kind: 'VALIDATION_ERROR',
        status: 400,
        code: 'VALIDATION_FAILED',
        message: parsed.error.issues[0]?.message ?? 'Invalid analysis request.',
        retryable: false,
      });
    }
    const body = parsed.data.model ? { model: parsed.data.model } : {};
    const data = await this.http.request<ProjectAnalysis>(
      `/api/v1/projects/${encodeURIComponent(projectId)}/analyses`,
      {
        method: 'POST',
        body,
        schema: OpenApiProjectAnalysisSchema,
      },
    );
    return { data, source: 'live' };
  }

  async getProjectAnalysis(
    projectId: string,
    analysisId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ProjectAnalysis>> {
    const data = await this.http.request<ProjectAnalysis>(
      `/api/v1/projects/${encodeURIComponent(projectId)}/analyses/${encodeURIComponent(analysisId)}`,
      {
        method: 'GET',
        signal,
        schema: OpenApiProjectAnalysisSchema,
      },
    );
    return { data, source: 'live' };
  }

  async cancelProjectAnalysis(
    projectId: string,
    analysisId: string,
  ): Promise<DataEnvelope<ProjectAnalysis>> {
    const data = await this.http.request<ProjectAnalysis>(
      `/api/v1/projects/${encodeURIComponent(projectId)}/analyses/${encodeURIComponent(analysisId)}/cancel`,
      {
        method: 'POST',
        schema: OpenApiProjectAnalysisSchema,
      },
    );
    return { data, source: 'live' };
  }

  async getProjectArchitecture(
    projectId: string,
    signal?: AbortSignal,
    options?: { refresh?: boolean },
  ): Promise<DataEnvelope<ProjectArchitectureView>> {
    const encodedId = encodeURIComponent(projectId);
    const refreshSuffix = options?.refresh ? '?refresh=true' : '';
    const ArchitectureResponseSchema = z.union([
      ProjectArchitectureViewSchema,
      OpenApiArchitectureSchema,
    ]);
    const raw = await this.http.request(
      `/api/v1/projects/${encodedId}/architecture${refreshSuffix}`,
      {
        method: 'GET',
        signal,
        schema: ArchitectureResponseSchema,
      },
    );

    if ('analysisStatus' in raw) {
      return { data: raw, source: 'live' };
    }

    // Fetch project name + full manifest dependencies in parallel (best-effort so map still renders).
    const [projectName, dependencies] = await Promise.all([
      this.http
        .request(`/api/v1/projects/${encodedId}`, {
          method: 'GET',
          signal,
          schema: OpenApiProjectSchema,
        })
        .then((proj) => proj.name)
        .catch(() => projectId),
      this.http
        .request(`/api/v1/projects/${encodedId}/architecture/dependencies`, {
          method: 'GET',
          signal,
          schema: OpenApiDependencyListSchema,
        })
        .catch(() => null),
    ]);

    return {
      data: normalizeOpenApiArchitecture(raw, { projectName, dependencies }),
      source: 'live',
    };
  }

  async getProjectDependencies(
    projectId: string,
    moduleManifest?: string | null,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<ArchitectureDependency[]>> {
    const encodedId = encodeURIComponent(projectId);
    const querySuffix = moduleManifest ? `?module=${encodeURIComponent(moduleManifest)}` : '';
    const list = await this.http.request(
      `/api/v1/projects/${encodedId}/architecture/dependencies${querySuffix}`,
      {
        method: 'GET',
        signal,
        schema: OpenApiDependencyListSchema,
      },
    );
    return {
      data: normalizeOpenApiDependencies(list),
      source: 'live',
    };
  }

  async searchProjectSnippets(
    projectId: string,
    params: CodeSnippetSearchParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<CodeSnippetSearchResult>> {
    const encodedId = encodeURIComponent(projectId);
    const search = new URLSearchParams();
    search.set('q', params.query.trim());
    if (params.limit !== undefined) search.set('limit', String(params.limit));
    if (params.maxTokens !== undefined) search.set('maxTokens', String(params.maxTokens));

    const data = await this.http.request<CodeSnippetSearchResult>(
      `/api/v1/projects/${encodedId}/snippets?${search.toString()}`,
      {
        method: 'GET',
        signal,
        schema: OpenApiSnippetResultSchema,
      },
    );
    return { data, source: 'live' };
  }

  async listDocuments(
    filters?: DocumentFilterParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<DocumentSummary[]>> {
    const params = new URLSearchParams();
    if (filters?.projectId) params.set('projectId', filters.projectId);
    if (filters?.kind && filters.kind !== 'ALL') params.set('kind', filters.kind);
    if (filters?.query?.trim()) params.set('q', filters.query.trim());

    const querySuffix = params.toString() ? `?${params.toString()}` : '';
    const data = await this.http.request<DocumentSummary[]>(`/api/v1/documents${querySuffix}`, {
      method: 'GET',
      signal,
      schema: z.array(DocumentSummarySchema),
    });
    return { data, source: 'live' };
  }

  async getDocument(
    documentId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<DocumentDetail>> {
    const data = await this.http.request<DocumentDetail>(
      `/api/v1/documents/${encodeURIComponent(documentId)}`,
      {
        method: 'GET',
        signal,
        schema: DocumentDetailSchema,
      },
    );
    return { data, source: 'live' };
  }

  async getMemoryOverview(signal?: AbortSignal): Promise<DataEnvelope<MemoryOverview>> {
    const status = await this.http.request('/api/v1/memory', {
      method: 'GET',
      signal,
      schema: OpenApiMemoryStatusSchema,
    });
    return {
      data: normalizeOpenApiMemoryOverview(status),
      source: 'live',
    };
  }

  async listMemoryEntries(
    filters?: MemoryFilterParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<MemoryEntrySummary[]>> {
    const trimmedQuery = filters?.query?.trim() ?? '';
    const isIdPrefix =
      trimmedQuery.length >= 4 &&
      /[0-9-]/.test(trimmedQuery) &&
      OPENAPI_TASK_ID_PREFIX_PATTERN.test(trimmedQuery);

    // Per OpenAPI 0.3.0-draft: `GET /memory/search` performs BM25 lexical search over ACTIVE notes
    // (including global notes when projectId is set), while `GET /memory/notes` lists paginated notes
    // including `state=PROPOSED` and short hex `idPrefix` lookups.
    const useSearch = Boolean(trimmedQuery) && !isIdPrefix && filters?.state !== 'PROPOSED';

    let entries: MemoryEntrySummary[] = [];
    let nextCursor: string | null = null;

    if (useSearch) {
      const params = new URLSearchParams();
      params.set('q', trimmedQuery);
      if (filters?.projectId && filters.scope !== 'GLOBAL') {
        params.set('projectId', filters.projectId);
      }
      if (filters?.category && filters.category !== 'ALL') {
        params.set('category', filters.category);
      }
      params.set('limit', '50');

      const result = await this.http.request(`/api/v1/memory/search?${params.toString()}`, {
        method: 'GET',
        signal,
        schema: OpenApiSearchResultSchema,
      });
      entries = result.hits.map((hit) =>
        normalizeOpenApiNoteSummary(hit.note, {
          snippet: hit.snippet,
          score: hit.score,
        }),
      );
    } else {
      const buildNotesParams = (projectIdOverride?: string | null) => {
        const params = new URLSearchParams();
        params.set('limit', '100');
        if (projectIdOverride) {
          params.set('projectId', projectIdOverride);
        }
        if (filters?.category && filters.category !== 'ALL') {
          params.set('category', filters.category);
        }
        if (filters?.state && filters.state !== 'ALL') {
          params.set('state', filters.state);
        }
        if (isIdPrefix) {
          params.set('idPrefix', trimmedQuery);
        }
        return params.toString();
      };

      // Per OpenAPI 0.3.0-draft, `GET /memory/notes?projectId=...` is exact and omits global notes.
      // When the UI scope is `ALL` ("GLOBAL + PROJECT") with an active project selected, merge
      // that project's notes with global notes (`projectId === null`) so global conventions/notes
      // remain visible alongside project-scoped notes (matching `GET /memory/search` semantics).
      if (filters?.projectId && (!filters.scope || filters.scope === 'ALL')) {
        const [projectPage, allPage] = await Promise.all([
          this.http.request(`/api/v1/memory/notes?${buildNotesParams(filters.projectId)}`, {
            method: 'GET',
            signal,
            schema: OpenApiNotePageSchema,
          }),
          this.http.request(`/api/v1/memory/notes?${buildNotesParams(null)}`, {
            method: 'GET',
            signal,
            schema: OpenApiNotePageSchema,
          }),
        ]);
        nextCursor = projectPage.nextCursor ?? allPage.nextCursor;
        const merged = new Map<string, MemoryEntrySummary>();
        for (const note of projectPage.items) {
          merged.set(note.id, normalizeOpenApiNoteSummary(note));
        }
        for (const note of allPage.items) {
          if (note.projectId === null && !merged.has(note.id)) {
            merged.set(note.id, normalizeOpenApiNoteSummary(note));
          }
        }
        entries = Array.from(merged.values()).sort((a, b) =>
          b.updatedAt.localeCompare(a.updatedAt),
        );
      } else {
        const projectParam =
          filters?.scope === 'GLOBAL' ? null : (filters?.projectId ?? null);
        const page = await this.http.request(
          `/api/v1/memory/notes?${buildNotesParams(projectParam)}`,
          {
            method: 'GET',
            signal,
            schema: OpenApiNotePageSchema,
          },
        );
        nextCursor = page.nextCursor;
        entries = page.items.map((note) => normalizeOpenApiNoteSummary(note));
      }
    }

    // Apply client-side source/scope narrowing and proposal text match when not natively supported.
    if (filters?.source && filters.source !== 'ALL') {
      entries = entries.filter((entry) => entry.source === filters.source);
    }
    if (filters?.scope && filters.scope !== 'ALL') {
      entries = entries.filter((entry) => entry.scope === filters.scope);
    }
    if (!useSearch && trimmedQuery && !isIdPrefix) {
      const lowered = trimmedQuery.toLowerCase();
      entries = entries.filter(
        (entry) =>
          entry.title.toLowerCase().includes(lowered) ||
          entry.summary.toLowerCase().includes(lowered),
      );
    }

    return { data: entries, source: 'live', nextCursor };
  }

  async getMemoryEntry(
    entryId: string,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<MemoryEntryDetail>> {
    const note = await this.http.request(`/api/v1/memory/notes/${encodeURIComponent(entryId)}`, {
      method: 'GET',
      signal,
      schema: OpenApiNoteDetailSchema,
    });
    return {
      data: normalizeOpenApiNoteDetail(note),
      source: 'live',
    };
  }

  async createMemoryNote(input: CreateMemoryNoteInput): Promise<DataEnvelope<MemoryEntryDetail>> {
    const validated = CreateMemoryNoteInputSchema.parse(input);
    const body = OpenApiNoteCreateSchema.parse({
      category: validated.category,
      projectId: validated.projectId ?? null,
      title: validated.title,
      body: validated.body,
    });
    const note = await this.http.request('/api/v1/memory/notes', {
      method: 'POST',
      body,
      schema: OpenApiNoteDetailSchema,
    });
    return {
      data: normalizeOpenApiNoteDetail(note),
      source: 'live',
    };
  }

  async connectObsidianVault(
    input: ConnectObsidianVaultInput,
  ): Promise<DataEnvelope<MemoryOverview>> {
    // OpenAPI 0.3.0-draft `PUT /api/v1/memory/vault` (`VaultConnect`, `additionalProperties: false`).
    const body = OpenApiVaultConnectSchema.parse({
      path: input.vaultPath.trim(),
      ...(input.includedFolders ? { includedFolders: input.includedFolders } : {}),
      ...(input.exportInternalNotes !== undefined
        ? { exportInternalNotes: input.exportInternalNotes }
        : {}),
    });
    const connected = await this.http.request('/api/v1/memory/vault', {
      method: 'PUT',
      body,
      schema: OpenApiVaultConnectedSchema,
    });
    return {
      data: normalizeOpenApiMemoryOverview(connected.status, {
        lastSyncReport: connected.sync,
      }),
      source: 'live',
    };
  }

  async disconnectObsidianVault(): Promise<DataEnvelope<MemoryOverview>> {
    const status = await this.http.request('/api/v1/memory/vault', {
      method: 'DELETE',
      schema: OpenApiMemoryStatusSchema,
    });
    return {
      data: normalizeOpenApiMemoryOverview(status),
      source: 'live',
    };
  }

  async syncObsidianVault(): Promise<DataEnvelope<MemorySyncReport>> {
    const report = await this.http.request('/api/v1/memory/vault/sync', {
      method: 'POST',
      schema: OpenApiSyncReportSchema,
    });
    return { data: report, source: 'live' };
  }

  async updateMemoryEntry(
    entryId: string,
    input: { content?: string; title?: string; baseHash?: string },
  ): Promise<DataEnvelope<MemoryEntryDetail>> {
    if (!input.baseHash) {
      throw new ApiError({
        kind: 'VALIDATION_ERROR',
        status: 400,
        code: 'VALIDATION_FAILED',
        message: 'Reload the note before saving: missing contentHash (baseHash).',
        retryable: false,
      });
    }
    const body = OpenApiNoteUpdateSchema.parse({
      ...(input.title !== undefined ? { title: input.title } : {}),
      ...(input.content !== undefined ? { body: input.content } : {}),
      baseHash: input.baseHash,
    });
    const note = await this.http.request(`/api/v1/memory/notes/${encodeURIComponent(entryId)}`, {
      method: 'PATCH',
      body,
      schema: OpenApiNoteDetailSchema,
    });
    return {
      data: normalizeOpenApiNoteDetail(note),
      source: 'live',
    };
  }

  async approveMemoryNote(noteId: string): Promise<DataEnvelope<MemoryEntryDetail>> {
    const note = await this.http.request(
      `/api/v1/memory/notes/${encodeURIComponent(noteId)}/approve`,
      {
        method: 'POST',
        schema: OpenApiNoteDetailSchema,
      },
    );
    return {
      data: normalizeOpenApiNoteDetail(note),
      source: 'live',
    };
  }

  async rejectMemoryNote(noteId: string): Promise<void> {
    await this.http.request<void>(`/api/v1/memory/notes/${encodeURIComponent(noteId)}/reject`, {
      method: 'POST',
    });
  }

  async deleteMemoryEntry(entryId: string): Promise<void> {
    // OpenAPI 0.3.0-draft rejects proposals via POST /reject; active notes are not deleted in this version.
    await this.rejectMemoryNote(entryId);
  }

  async listModelProviders(signal?: AbortSignal): Promise<DataEnvelope<ModelProviderDetail[]>> {
    const data = await this.http.request<ModelProviderDetail[]>('/api/v1/models/providers', {
      method: 'GET',
      signal,
      schema: z.array(ModelProviderDetailSchema),
    });
    return { data, source: 'live' };
  }

  async selectModel(
    providerId: string,
    modelName: string,
  ): Promise<DataEnvelope<ModelProviderDetail>> {
    const data = await this.http.request<ModelProviderDetail>('/api/v1/models/selection', {
      method: 'PATCH',
      body: { providerId, model: modelName },
      schema: ModelProviderDetailSchema,
    });
    return { data, source: 'live' };
  }

  async getSettings(signal?: AbortSignal): Promise<DataEnvelope<SettingsSnapshot>> {
    const data = await this.http.request<SettingsSnapshot>('/api/v1/settings', {
      method: 'GET',
      signal,
      schema: SettingsSnapshotSchema,
    });
    return { data, source: 'live' };
  }

  async updateSettings(
    updates: Record<string, boolean | string | number>,
  ): Promise<DataEnvelope<SettingsSnapshot>> {
    const data = await this.http.request<SettingsSnapshot>('/api/v1/settings', {
      method: 'PATCH',
      body: { updates },
      schema: SettingsSnapshotSchema,
    });
    return { data, source: 'live' };
  }
}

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

export function createDocGenClient(
  config: ApiRuntimeConfig,
  fetchImpl?: typeof fetch,
): DocGenApiClient {
  if (config.dataMode === 'demo') {
    return new DemoDocGenClient(config);
  }
  return new HttpDocGenClient(config, fetchImpl);
}
