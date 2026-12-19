import { z } from 'zod';
import {
  OverviewSnapshotSchema,
  ProjectDetailSchema,
  ProjectSummarySchema,
  TaskDetailSchema,
  TaskSummarySchema,
  type DataMode,
  type OverviewSnapshot,
  type ProjectDetail,
  type ProjectSummary,
  type RegisterProjectInput,
  type TaskActionInput,
  type TaskDetail,
  type TaskFilterParams,
  type TaskSummary,
} from '@/types/domain';
import {
  DEMO_OVERVIEW_SNAPSHOT,
  DEMO_PROJECT_DETAILS,
  DEMO_TASK_DETAILS,
} from '@/services/mocks/demoFixtures';
import type { ApiRuntimeConfig } from './config';
import { ApiError } from './errors';
import { HttpClient } from './httpClient';

export interface DataEnvelope<T> {
  data: T;
  source: DataMode;
}

export interface DocGenApiClient {
  readonly mode: DataMode;
  readonly baseUrl: string;
  getOverview(signal?: AbortSignal): Promise<DataEnvelope<OverviewSnapshot>>;
  listProjects(signal?: AbortSignal): Promise<DataEnvelope<ProjectSummary[]>>;
  getProject(projectId: string, signal?: AbortSignal): Promise<DataEnvelope<ProjectDetail>>;
  registerProject(input: RegisterProjectInput): Promise<DataEnvelope<ProjectDetail>>;
  listTasks(filters?: TaskFilterParams, signal?: AbortSignal): Promise<DataEnvelope<TaskSummary[]>>;
  getTask(taskId: string, signal?: AbortSignal): Promise<DataEnvelope<TaskDetail>>;
  approveTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>>;
  cancelTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>>;
  resumeTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>>;
}

/**
 * Live HTTP implementation aligned with the proposed Backend REST paths
 * documented in docs/frontend/api-integration.md. Paths and response schemas
 * will be aligned verbatim once docs/api/openapi.yaml is published.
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

  async getOverview(signal?: AbortSignal): Promise<DataEnvelope<OverviewSnapshot>> {
    const data = await this.http.request<OverviewSnapshot>('/api/v1/overview', {
      method: 'GET',
      signal,
      schema: OverviewSnapshotSchema,
    });
    return { data, source: 'live' };
  }

  async listProjects(signal?: AbortSignal): Promise<DataEnvelope<ProjectSummary[]>> {
    const data = await this.http.request<ProjectSummary[]>('/api/v1/projects', {
      method: 'GET',
      signal,
      schema: z.array(ProjectSummarySchema),
    });
    return { data, source: 'live' };
  }

  async getProject(projectId: string, signal?: AbortSignal): Promise<DataEnvelope<ProjectDetail>> {
    const data = await this.http.request<ProjectDetail>(
      `/api/v1/projects/${encodeURIComponent(projectId)}`,
      {
        method: 'GET',
        signal,
        schema: ProjectDetailSchema,
      },
    );
    return { data, source: 'live' };
  }

  async registerProject(input: RegisterProjectInput): Promise<DataEnvelope<ProjectDetail>> {
    const data = await this.http.request<ProjectDetail>('/api/v1/projects', {
      method: 'POST',
      body: input,
      schema: ProjectDetailSchema,
    });
    return { data, source: 'live' };
  }

  async listTasks(
    filters?: TaskFilterParams,
    signal?: AbortSignal,
  ): Promise<DataEnvelope<TaskSummary[]>> {
    const params = new URLSearchParams();
    if (filters?.projectId) params.set('projectId', filters.projectId);
    if (filters?.status && filters.status !== 'ALL') params.set('status', filters.status);
    if (filters?.query?.trim()) params.set('q', filters.query.trim());

    const querySuffix = params.toString() ? `?${params.toString()}` : '';
    const data = await this.http.request<TaskSummary[]>(`/api/v1/tasks${querySuffix}`, {
      method: 'GET',
      signal,
      schema: z.array(TaskSummarySchema),
    });
    return { data, source: 'live' };
  }

  async getTask(taskId: string, signal?: AbortSignal): Promise<DataEnvelope<TaskDetail>> {
    const data = await this.http.request<TaskDetail>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}`,
      {
        method: 'GET',
        signal,
        schema: TaskDetailSchema,
      },
    );
    return { data, source: 'live' };
  }

  async approveTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>> {
    const data = await this.http.request<TaskDetail>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/approve`,
      {
        method: 'POST',
        body: { confirmed: true, note: input?.note ?? null },
        schema: TaskDetailSchema,
      },
    );
    return { data, source: 'live' };
  }

  async cancelTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>> {
    const data = await this.http.request<TaskDetail>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/cancel`,
      {
        method: 'POST',
        body: { confirmed: true, note: input?.note ?? null },
        schema: TaskDetailSchema,
      },
    );
    return { data, source: 'live' };
  }

  async resumeTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>> {
    const data = await this.http.request<TaskDetail>(
      `/api/v1/tasks/${encodeURIComponent(taskId)}/resume`,
      {
        method: 'POST',
        body: { confirmed: true, note: input?.note ?? null },
        schema: TaskDetailSchema,
      },
    );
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
  private readonly overviewBase: OverviewSnapshot;

  constructor(config: ApiRuntimeConfig) {
    this.baseUrl = config.baseUrl;
    this.overviewBase = structuredClone(DEMO_OVERVIEW_SNAPSHOT);
    this.projects = new Map(
      Object.entries(structuredClone(DEMO_PROJECT_DETAILS)),
    );
    this.tasks = new Map(
      Object.entries(structuredClone(DEMO_TASK_DETAILS)),
    );
  }

  async getOverview(): Promise<DataEnvelope<OverviewSnapshot>> {
    const projectSummaries = Array.from(this.projects.values()).map(toProjectSummary);
    const taskSummaries = Array.from(this.tasks.values()).map(toTaskSummary);
    return {
      data: {
        ...this.overviewBase,
        projects: projectSummaries,
        recentTasks: taskSummaries,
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
    const normalizedPath = input.repositoryPath.trim().replace(/[\\/]+$/, '') || input.repositoryPath.trim();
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
    return { data: structuredClone(created), source: 'demo' };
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

  async approveTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>> {
    return this.applyDemoTransition(taskId, 'APPROVED', input?.note);
  }

  async cancelTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>> {
    return this.applyDemoTransition(taskId, 'CANCELLED', input?.note);
  }

  async resumeTask(taskId: string, input?: TaskActionInput): Promise<DataEnvelope<TaskDetail>> {
    return this.applyDemoTransition(taskId, 'RESUMED', input?.note);
  }

  private applyDemoTransition(
    taskId: string,
    decision: 'APPROVED' | 'CANCELLED' | 'RESUMED',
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

    const canExecute =
      (decision === 'APPROVED' && task.allowedActions.canApprove) ||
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

    const now = new Date().toISOString();
    const previousStatus = task.status;
    const nextStatus =
      decision === 'APPROVED'
        ? 'APPROVED'
        : decision === 'CANCELLED'
          ? 'CANCELLED'
          : 'EXECUTING';

    const updated: TaskDetail = {
      ...task,
      status: nextStatus,
      updatedAt: now,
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
    status: detail.status,
    activeAgent: detail.activeAgent,
    updatedAt: detail.updatedAt,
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
