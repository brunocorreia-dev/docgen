import type {
  AgentDetail,
  DocumentDetail,
  ExecutionDetail,
  MemoryEntryDetail,
  MemoryHistoryItem,
  ModelProviderDetail,
  OverviewSnapshot,
  ProjectArchitectureView,
  ProjectDetail,
  ReviewDetail,
  SettingsSnapshot,
  TaskDetail,
} from '@/types/domain';

/**
 * Development-only demonstration fixtures.
 * Used exclusively when VITE_DOCGEN_DATA_MODE=demo while docs/api/openapi.yaml
 * is not yet available. Clearly identified as DEMO data in the UI.
 */
export const DEMO_OVERVIEW_SNAPSHOT: OverviewSnapshot = {
  health: {
    status: 'UP',
    backendVersion: '0.2.0-dev (demo fixture)',
    provider: {
      provider: 'Ollama (via Backend)',
      status: 'AVAILABLE',
      selectedModel: 'qwen2.5-coder:14b',
      installedModelsCount: 3,
      message: 'Connected locally via DocGen Backend',
    },
    memory: {
      operationalH2: {
        status: 'HEALTHY',
        entryCount: 42,
        lastUpdatedAt: '2026-12-18T21:40:00Z',
      },
      obsidianVault: {
        connected: false,
        optional: true,
        vaultPath: null,
        indexStatus: 'DISCONNECTED',
        noteCount: null,
      },
    },
  },
  projects: [
    {
      id: 'proj-docgen-core',
      name: 'docgen-core',
      repositoryPath: '/workspace/brunocorreia-dev/docgen',
      repositoryStatus: 'AVAILABLE',
      analysisStatus: 'ANALYZED',
      detectedStack: ['Java 21', 'Spring Boot', 'Python 3.12', 'FastAPI', 'H2'],
      updatedAt: '2026-12-18T21:35:00Z',
    },
    {
      id: 'proj-billing-api',
      name: 'billing-service',
      repositoryPath: '/workspace/acme/billing-service',
      repositoryStatus: 'AVAILABLE',
      analysisStatus: 'NOT_ANALYZED',
      detectedStack: ['TypeScript', 'Node.js', 'PostgreSQL'],
      updatedAt: '2026-12-17T18:10:00Z',
    },
  ],
  recentTasks: [
    {
      id: 'TSK-042',
      projectId: 'proj-docgen-core',
      projectName: 'docgen-core',
      title: 'Expose REST endpoints for task lifecycle and SSE event stream',
      status: 'WAITING_APPROVAL',
      activeAgent: 'Planner',
      updatedAt: '2026-12-18T21:38:00Z',
    },
    {
      id: 'TSK-041',
      projectId: 'proj-docgen-core',
      projectName: 'docgen-core',
      title: 'Index technical decisions in operational H2 memory store',
      status: 'REVIEWING',
      activeAgent: 'Reviewer',
      updatedAt: '2026-12-18T21:15:00Z',
    },
    {
      id: 'TSK-040',
      projectId: 'proj-docgen-core',
      projectName: 'docgen-core',
      title: 'Validate Ollama fallback behavior on model timeout',
      status: 'FAILED',
      activeAgent: 'Debugger',
      updatedAt: '2026-12-18T20:20:00Z',
    },
    {
      id: 'TSK-039',
      projectId: 'proj-docgen-core',
      projectName: 'docgen-core',
      title: 'Refresh architecture overview documentation after engine v1.4',
      status: 'COMPLETED',
      activeAgent: null,
      updatedAt: '2026-12-18T19:02:00Z',
    },
    {
      id: 'TSK-038',
      projectId: 'proj-billing-api',
      projectName: 'billing-service',
      title: 'Initial repository inventory and stack detection',
      status: 'CREATED',
      activeAgent: null,
      updatedAt: '2026-12-17T18:12:00Z',
    },
  ],
  activeExecutions: [
    {
      id: 'EXE-109',
      taskId: 'TSK-041',
      taskTitle: 'Index technical decisions in operational H2 memory store',
      projectId: 'proj-docgen-core',
      agent: 'Reviewer',
      status: 'RUNNING',
      startedAt: '2026-12-18T21:37:00Z',
      durationMs: 48_000,
      summary: 'Evaluating acceptance criteria and schema constraints (static demo snapshot)',
    },
  ],
  agents: [
    {
      role: 'Orchestrator',
      responsibility: 'Coordinates task lifecycle, delegation, and approval gates',
      available: true,
      state: 'IDLE',
      currentActivity: null,
      lastResult: 'Routed TSK-042 plan for human approval',
      lastActiveAt: '2026-12-18T21:38:00Z',
    },
    {
      role: 'Planner',
      responsibility: 'Produces structured execution plans and acceptance criteria',
      available: true,
      state: 'IDLE',
      currentActivity: null,
      lastResult: 'Drafted 4-step plan for TSK-042',
      lastActiveAt: '2026-12-18T21:38:00Z',
    },
    {
      role: 'Executor',
      responsibility: 'Applies approved implementation steps under repository policy',
      available: true,
      state: 'IDLE',
      currentActivity: null,
      lastResult: 'Completed changes for TSK-041',
      lastActiveAt: '2026-12-18T21:14:00Z',
    },
    {
      role: 'Reviewer',
      responsibility: 'Audits diffs, acceptance criteria, and regressions',
      available: true,
      state: 'WORKING',
      currentActivity: 'EXE-109 · Reviewing TSK-041 acceptance criteria',
      lastResult: 'Approved TSK-039 with 0 critical issues',
      lastActiveAt: '2026-12-18T21:37:00Z',
    },
    {
      role: 'Debugger',
      responsibility: 'Diagnoses test failures, stack traces, and runtime regressions',
      available: true,
      state: 'IDLE',
      currentActivity: null,
      lastResult: 'Captured timeout diagnostics on TSK-040',
      lastActiveAt: '2026-12-18T20:20:00Z',
    },
    {
      role: 'Documenter',
      responsibility: 'Generates and updates repository documentation from verified context',
      available: true,
      state: 'IDLE',
      currentActivity: null,
      lastResult: 'Updated architecture docs for TSK-039',
      lastActiveAt: '2026-12-18T19:02:00Z',
    },
    {
      role: 'Memory Agent',
      responsibility: 'Maintains operational H2 memory and optional Obsidian Markdown vault',
      available: true,
      state: 'IDLE',
      currentActivity: null,
      lastResult: '42 operational entries indexed in H2',
      lastActiveAt: '2026-12-18T21:40:00Z',
    },
  ],
  recentActivity: [
    {
      id: 'ACT-901',
      timestamp: '2026-12-18T21:38:00Z',
      projectId: 'proj-docgen-core',
      projectName: 'docgen-core',
      category: 'TASK',
      actor: 'Planner',
      message: 'TSK-042 transitioned to WAITING_APPROVAL with 4 planned steps.',
    },
    {
      id: 'ACT-900',
      timestamp: '2026-12-18T21:37:00Z',
      projectId: 'proj-docgen-core',
      projectName: 'docgen-core',
      category: 'EXECUTION',
      actor: 'Reviewer',
      message: 'Started execution EXE-109 to validate TSK-041.',
    },
    {
      id: 'ACT-899',
      timestamp: '2026-12-18T21:15:00Z',
      projectId: 'proj-docgen-core',
      projectName: 'docgen-core',
      category: 'MEMORY',
      actor: 'Memory Agent',
      message: 'Recorded decision ADR-ref in operational H2 store (Obsidian vault disconnected).',
    },
    {
      id: 'ACT-898',
      timestamp: '2026-12-18T19:02:00Z',
      projectId: 'proj-docgen-core',
      projectName: 'docgen-core',
      category: 'REVIEW',
      actor: 'Documenter',
      message: 'Completed TSK-039 with zero critical findings.',
    },
  ],
};

export const DEMO_PROJECT_DETAILS: Record<string, ProjectDetail> = {
  'proj-docgen-core': {
    id: 'proj-docgen-core',
    name: 'docgen-core',
    repositoryPath: '/workspace/brunocorreia-dev/docgen',
    repositoryStatus: 'AVAILABLE',
    analysisStatus: 'ANALYZED',
    detectedStack: ['Java 21', 'Spring Boot', 'Python 3.12', 'FastAPI', 'H2'],
    updatedAt: '2026-12-18T21:35:00Z',
    createdAt: '2026-12-10T14:00:00Z',
    description:
      'CLI-first local software engineering platform with specialized agents and persistent memory.',
    repositoryWriteAllowed: false,
    taskCount: 4,
    activeTaskCount: 2,
    structure: [
      { path: 'docgen-backend/', kind: 'DIRECTORY', summary: 'Java 21 Spring Boot authority, H2 persistence, file guardian' },
      { path: 'docgen-ai/', kind: 'DIRECTORY', summary: 'Python FastAPI local AI engine communicating with Ollama' },
      { path: 'contracts/engine-api/v1/', kind: 'DIRECTORY', summary: 'Internal OpenAPI 3.1 Java <-> Python contract' },
      { path: 'gui/', kind: 'DIRECTORY', summary: 'Local React + TypeScript web interface' },
      { path: 'docs/', kind: 'DIRECTORY', summary: 'ADRs, architecture diagrams, API specs, and frontend guides' },
    ],
    architecture: {
      summary:
        'Java Core holds authoritative state, security policies, and H2 operational persistence while delegating local LLM inference to the isolated Python engine over authenticated loopback HTTP.',
      updatedAt: '2026-12-18T19:02:00Z',
      components: [
        {
          name: 'Backend Core',
          kind: 'Java Service',
          responsibility: 'Workspace registry, task orchestration, file access policy, and H2/Flyway storage',
          modulePath: 'docgen-backend',
        },
        {
          name: 'AI Engine',
          kind: 'Python FastAPI',
          responsibility: 'Stateless pipelines, prompt templates, structured output validation, and Ollama runtime adapter',
          modulePath: 'docgen-ai',
        },
        {
          name: 'Local Web GUI',
          kind: 'React SPA',
          responsibility: 'Visual representation of tasks, agents, executions, reviews, and persistent memory',
          modulePath: 'gui',
        },
      ],
    },
    recentActivity: DEMO_OVERVIEW_SNAPSHOT.recentActivity.filter(
      (item) => item.projectId === 'proj-docgen-core',
    ),
  },
  'proj-billing-api': {
    id: 'proj-billing-api',
    name: 'billing-service',
    repositoryPath: '/workspace/acme/billing-service',
    repositoryStatus: 'AVAILABLE',
    analysisStatus: 'NOT_ANALYZED',
    detectedStack: ['TypeScript', 'Node.js', 'PostgreSQL'],
    updatedAt: '2026-12-17T18:10:00Z',
    createdAt: '2026-12-17T18:10:00Z',
    description: null,
    repositoryWriteAllowed: false,
    taskCount: 1,
    activeTaskCount: 1,
    structure: [
      { path: 'src/', kind: 'DIRECTORY', summary: 'Application source tree (pending deep analysis)' },
      { path: 'package.json', kind: 'FILE', summary: 'Node.js manifest detected during initial scan' },
    ],
    architecture: null,
    recentActivity: [],
  },
};

export const DEMO_TASK_DETAILS: Record<string, TaskDetail> = {
  'TSK-042': {
    id: 'TSK-042',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    title: 'Expose REST endpoints for task lifecycle and SSE event stream',
    status: 'WAITING_APPROVAL',
    activeAgent: 'Planner',
    createdAt: '2026-12-18T21:10:00Z',
    updatedAt: '2026-12-18T21:38:00Z',
    objective:
      'Publish the local loopback REST API and Server-Sent Events stream defined in docs/api/openapi.yaml so both CLI inspection and the local Web GUI observe identical task and execution state.',
    context:
      'The GUI frontend is currently running with explicit development fixtures while Backend REST endpoints are finalized. All writes remain guarded by human confirmation and loopback-only binding.',
    pendingApproval: {
      kind: 'PLAN',
      version: 2,
      requestedAt: '2026-12-18T21:38:00Z',
    },
    plan: {
      version: 2,
      summary:
        'Introduce read/write task controllers, bind SSE event publishing to domain state transitions, and verify contract schemas against OpenAPI 3.1.',
      approach:
        'Keep business logic inside existing application services; controllers act strictly as thin transport adapters with Bean Validation and consistent error envelopes.',
      generatedBy: 'Planner',
      generatedAt: '2026-12-18T21:36:00Z',
    },
    acceptanceCriteria: [
      {
        id: 'AC-1',
        description: 'GET /api/v1/tasks returns all 11 official lifecycle states with project and status filters.',
        satisfied: false,
      },
      {
        id: 'AC-2',
        description: 'POST /api/v1/tasks/{id}/approve requires explicit confirmation and records an audit entry.',
        satisfied: false,
      },
      {
        id: 'AC-3',
        description: 'GET /api/v1/events streams deduplicatable event IDs for task and execution transitions.',
        satisfied: false,
      },
    ],
    steps: [
      {
        id: 'STP-1',
        order: 1,
        title: 'Publish OpenAPI 3.1 specification in docs/api/openapi.yaml',
        description: 'Define request/response schemas and SSE event envelopes.',
        agent: 'Planner',
        status: 'COMPLETED',
        durationMs: 14_200,
      },
      {
        id: 'STP-2',
        order: 2,
        title: 'Implement loopback REST controllers for projects and tasks',
        description: 'Expose read endpoints and transition actions bound to 127.0.0.1.',
        agent: 'Executor',
        status: 'PENDING',
        durationMs: null,
      },
      {
        id: 'STP-3',
        order: 3,
        title: 'Wire SSE emitter to task and execution lifecycle events',
        description: 'Emit monotonic event IDs to support client reconnection without duplicates.',
        agent: 'Executor',
        status: 'PENDING',
        durationMs: null,
      },
      {
        id: 'STP-4',
        order: 4,
        title: 'Run contract and security regression review',
        description: 'Verify loopback restrictions, validation errors, and OpenAPI parity.',
        agent: 'Reviewer',
        status: 'PENDING',
        durationMs: null,
      },
    ],
    involvedAgents: ['Orchestrator', 'Planner', 'Executor', 'Reviewer'],
    affectedFiles: [
      {
        path: 'docs/api/openapi.yaml',
        operation: 'CREATE',
        summary: 'Official OpenAPI 3.1 contract shared between Backend and GUI',
      },
      {
        path: 'docgen-backend/src/main/java/.../api/TaskController.java',
        operation: 'CREATE',
        summary: 'REST transport adapter for task queries and approval transitions',
      },
      {
        path: 'docgen-backend/src/main/java/.../api/EventStreamController.java',
        operation: 'CREATE',
        summary: 'Loopback SSE endpoint emitting lifecycle updates',
      },
    ],
    results: [
      'Structured 4-step plan validated by Orchestrator and queued for human approval.',
    ],
    issues: [
      {
        id: 'ISS-1',
        severity: 'WARNING',
        title: 'CORS policy for local Vite dev server must stay restricted to 127.0.0.1',
        description:
          'Allowing wildcard origins on loopback exposes local API routes to arbitrary browser tabs.',
        filePath: 'docs/api/frontend-integration.md',
      },
    ],
    approvals: [],
    history: [
      {
        id: 'HIS-1',
        timestamp: '2026-12-18T21:10:00Z',
        actor: 'CLI User',
        fromStatus: null,
        toStatus: 'CREATED',
        summary: 'Task created via CLI.',
      },
      {
        id: 'HIS-2',
        timestamp: '2026-12-18T21:14:00Z',
        actor: 'Orchestrator',
        fromStatus: 'CREATED',
        toStatus: 'ANALYZING',
        summary: 'Collected repository context and architecture constraints.',
      },
      {
        id: 'HIS-3',
        timestamp: '2026-12-18T21:25:00Z',
        actor: 'Planner',
        fromStatus: 'ANALYZING',
        toStatus: 'PLANNING',
        summary: 'Drafting implementation plan and acceptance criteria.',
      },
      {
        id: 'HIS-4',
        timestamp: '2026-12-18T21:38:00Z',
        actor: 'Planner',
        fromStatus: 'PLANNING',
        toStatus: 'WAITING_APPROVAL',
        summary: 'Plan ready for human review and explicit approval.',
      },
    ],
    allowedActions: {
      canApprove: true,
      canReject: true,
      canCancel: true,
      canResume: false,
    },
  },
  'TSK-041': {
    id: 'TSK-041',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    title: 'Index technical decisions in operational H2 memory store',
    status: 'REVIEWING',
    activeAgent: 'Reviewer',
    createdAt: '2026-12-18T19:45:00Z',
    updatedAt: '2026-12-18T21:15:00Z',
    objective:
      'Persist technical decisions in the operational H2 database independently of whether an external Obsidian vault is connected.',
    context:
      'Obsidian integration must remain optional. Agents need deterministic operational memory even in clean local setups.',
    plan: {
      summary: 'Add Flyway migration for operational memory entries and expose query filters by scope.',
      approach: 'Store normalized records in H2 and emit optional Markdown sync events only when a vault is configured.',
      generatedBy: 'Planner',
      generatedAt: '2026-12-18T19:52:00Z',
    },
    acceptanceCriteria: [
      {
        id: 'AC-1',
        description: 'Memory queries succeed with Obsidian disconnected.',
        satisfied: true,
      },
      {
        id: 'AC-2',
        description: 'Each entry explicitly records its origin (H2 vs Obsidian).',
        satisfied: true,
      },
    ],
    steps: [
      {
        id: 'STP-1',
        order: 1,
        title: 'Create operational memory schema migration',
        description: 'Add Flyway table with project scope and category indexes.',
        agent: 'Executor',
        status: 'COMPLETED',
        durationMs: 21_500,
      },
      {
        id: 'STP-2',
        order: 2,
        title: 'Verify review criteria and unit tests',
        description: 'Reviewer checking isolation between H2 and optional vault adapter.',
        agent: 'Reviewer',
        status: 'RUNNING',
        durationMs: 48_000,
      },
    ],
    involvedAgents: ['Orchestrator', 'Planner', 'Executor', 'Reviewer', 'Memory Agent'],
    affectedFiles: [
      {
        path: 'docgen-backend/src/main/resources/db/migration/V5__operational_memory.sql',
        operation: 'CREATE',
        summary: 'Operational H2 memory table definition',
      },
    ],
    results: [
      'Migration applied cleanly in temporary H2 integration tests.',
    ],
    issues: [],
    approvals: [
      {
        id: 'APR-1',
        decision: 'APPROVED',
        decidedBy: 'Local Engineer',
        decidedAt: '2026-12-18T20:00:00Z',
        note: 'Approved plan; keep Obsidian strictly optional.',
      },
    ],
    history: [
      {
        id: 'HIS-1',
        timestamp: '2026-12-18T20:00:00Z',
        actor: 'Local Engineer',
        fromStatus: 'WAITING_APPROVAL',
        toStatus: 'APPROVED',
        summary: 'Plan approved for execution.',
      },
      {
        id: 'HIS-2',
        timestamp: '2026-12-18T21:15:00Z',
        actor: 'Reviewer',
        fromStatus: 'VALIDATING',
        toStatus: 'REVIEWING',
        summary: 'Review started on completed implementation.',
      },
    ],
    allowedActions: {
      canApprove: false,
      canCancel: true,
      canResume: false,
    },
  },
  'TSK-040': {
    id: 'TSK-040',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    title: 'Validate Ollama fallback behavior on model timeout',
    status: 'FAILED',
    activeAgent: 'Debugger',
    createdAt: '2026-12-18T19:50:00Z',
    updatedAt: '2026-12-18T20:20:00Z',
    objective:
      'Ensure stream inactivity timeout produces a deterministic TIMEOUT error without stalling subsequent operations.',
    context:
      'Large context packages can exceed default model latency on constrained laptops.',
    plan: {
      summary: 'Exercise simulated stalled stream and assert clean cancellation cleanup.',
      approach: 'Run integration harness against FakeProvider with controlled token delay.',
      generatedBy: 'Planner',
      generatedAt: '2026-12-18T19:55:00Z',
    },
    acceptanceCriteria: [
      {
        id: 'AC-1',
        description: 'Stalled operation transitions cleanly to FAILED(TIMEOUT).',
        satisfied: false,
      },
    ],
    steps: [
      {
        id: 'STP-1',
        order: 1,
        title: 'Run timeout cancellation harness',
        description: 'Verify stream teardown and queue unlock.',
        agent: 'Debugger',
        status: 'FAILED',
        durationMs: 60_000,
      },
    ],
    involvedAgents: ['Orchestrator', 'Debugger'],
    affectedFiles: [
      {
        path: 'docgen-ai/src/docgen_ai/runtime/operations.py',
        operation: 'READ',
        summary: 'Inspected cancellation lock release path',
      },
    ],
    results: [],
    issues: [
      {
        id: 'ISS-2',
        severity: 'CRITICAL',
        title: 'Operation lock remained held for 1.5s after cancellation',
        description: 'Subsequent inference check returned OPERATION_ALREADY_RUNNING intermittently.',
        filePath: 'docgen-ai/src/docgen_ai/runtime/operations.py',
      },
    ],
    approvals: [],
    history: [
      {
        id: 'HIS-1',
        timestamp: '2026-12-18T20:20:00Z',
        actor: 'Debugger',
        fromStatus: 'VALIDATING',
        toStatus: 'FAILED',
        summary: 'Validation failed due to intermittent lock release race.',
      },
    ],
    allowedActions: {
      canApprove: false,
      canCancel: false,
      canResume: true,
    },
  },
  'TSK-039': {
    id: 'TSK-039',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    title: 'Refresh architecture overview documentation after engine v1.4',
    status: 'COMPLETED',
    activeAgent: null,
    createdAt: '2026-12-18T18:10:00Z',
    updatedAt: '2026-12-18T19:02:00Z',
    objective: 'Synchronize architecture overview docs with engine contract v1.4.',
    context: 'Engine v1.4 introduced requirements review pipeline.',
    plan: {
      summary: 'Update architecture reference sections and verify links.',
      approach: 'Generate draft via Documenter and apply after human diff review.',
      generatedBy: 'Planner',
      generatedAt: '2026-12-18T18:15:00Z',
    },
    acceptanceCriteria: [
      {
        id: 'AC-1',
        description: 'All references to engine contract version updated to v1.4.',
        satisfied: true,
      },
    ],
    steps: [
      {
        id: 'STP-1',
        order: 1,
        title: 'Update architecture documentation draft',
        description: 'Document engine v1.4 capabilities.',
        agent: 'Documenter',
        status: 'COMPLETED',
        durationMs: 18_400,
      },
    ],
    involvedAgents: ['Planner', 'Documenter', 'Reviewer'],
    affectedFiles: [
      {
        path: 'docs/arquitetura/arquitetura-geral.md',
        operation: 'MODIFY',
        summary: 'Documented v1.4 pipeline updates',
      },
    ],
    results: ['Documentation updated and verified with zero critical review findings.'],
    issues: [],
    approvals: [
      {
        id: 'APR-2',
        decision: 'APPROVED',
        decidedBy: 'Local Engineer',
        decidedAt: '2026-12-18T18:20:00Z',
        note: null,
      },
    ],
    history: [
      {
        id: 'HIS-1',
        timestamp: '2026-12-18T19:02:00Z',
        actor: 'Orchestrator',
        fromStatus: 'REVIEWING',
        toStatus: 'COMPLETED',
        summary: 'Task completed.',
      },
    ],
    allowedActions: {
      canApprove: false,
      canCancel: false,
      canResume: false,
    },
  },
  'TSK-038': {
    id: 'TSK-038',
    projectId: 'proj-billing-api',
    projectName: 'billing-service',
    title: 'Initial repository inventory and stack detection',
    status: 'CREATED',
    activeAgent: null,
    createdAt: '2026-12-17T18:12:00Z',
    updatedAt: '2026-12-17T18:12:00Z',
    objective: 'Scan repository structure and identify languages, frameworks, and key modules.',
    context: 'Newly registered local repository awaiting first analysis pass.',
    plan: null,
    acceptanceCriteria: [],
    steps: [],
    involvedAgents: ['Orchestrator'],
    affectedFiles: [],
    results: [],
    issues: [],
    approvals: [],
    history: [
      {
        id: 'HIS-1',
        timestamp: '2026-12-17T18:12:00Z',
        actor: 'CLI User',
        fromStatus: null,
        toStatus: 'CREATED',
        summary: 'Task created after registering billing-service.',
      },
    ],
    allowedActions: {
      canApprove: false,
      canCancel: true,
      canResume: false,
    },
  },
};

/**
 * Static execution fixtures for development demo mode.
 * Realtime SSE logs are intentionally NOT simulated in demo mode.
 */
export const DEMO_EXECUTION_DETAILS: Record<string, ExecutionDetail> = {
  'EXE-109': {
    id: 'EXE-109',
    taskId: 'TSK-041',
    taskTitle: 'Index technical decisions in operational H2 memory store',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    agent: 'Reviewer',
    status: 'RUNNING',
    startedAt: '2026-12-18T21:37:00Z',
    finishedAt: null,
    durationMs: 48_000,
    summary: 'Evaluating acceptance criteria and schema constraints (static demo snapshot)',
    result: null,
    errorMessage: null,
    steps: [
      {
        id: 'EXS-1',
        order: 1,
        title: 'Load diff and Flyway migration V5__operational_memory.sql',
        status: 'COMPLETED',
        startedAt: '2026-12-18T21:37:00Z',
        finishedAt: '2026-12-18T21:37:12Z',
        durationMs: 12_000,
        detail: 'Verified migration naming convention and additive-only SQL constraints.',
      },
      {
        id: 'EXS-2',
        order: 2,
        title: 'Verify H2 operational memory isolation from optional Obsidian vault',
        status: 'RUNNING',
        startedAt: '2026-12-18T21:37:12Z',
        finishedAt: null,
        durationMs: 36_000,
        detail: 'Checking repository query coverage when vaultPath is null.',
      },
      {
        id: 'EXS-3',
        order: 3,
        title: 'Compile review verdict and severity summary',
        status: 'PENDING',
        startedAt: null,
        finishedAt: null,
        durationMs: null,
        detail: null,
      },
    ],
    logs: [
      {
        id: 'LOG-109-1',
        timestamp: '2026-12-18T21:37:01Z',
        level: 'INFO',
        source: 'Reviewer',
        message: 'Execution EXE-109 started for task TSK-041 (project docgen-core).',
      },
      {
        id: 'LOG-109-2',
        timestamp: '2026-12-18T21:37:12Z',
        level: 'INFO',
        source: 'Reviewer',
        message: 'Validated Flyway migration V5__operational_memory.sql: primary keys and indexes present.',
      },
      {
        id: 'LOG-109-3',
        timestamp: '2026-12-18T21:37:44Z',
        level: 'INFO',
        source: 'Reviewer',
        message: 'Checking acceptance criterion AC-2 (explicit source tagging H2 vs Obsidian).',
      },
    ],
  },
  'EXE-108': {
    id: 'EXE-108',
    taskId: 'TSK-042',
    taskTitle: 'Expose REST endpoints for task lifecycle and SSE event stream',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    agent: 'Planner',
    status: 'COMPLETED',
    startedAt: '2026-12-18T21:25:00Z',
    finishedAt: '2026-12-18T21:36:14Z',
    durationMs: 674_000,
    summary: 'Produced 4-step implementation plan and queued task for WAITING_APPROVAL',
    result: 'Plan version 2 published with 3 acceptance criteria and 4 implementation steps.',
    errorMessage: null,
    steps: [
      {
        id: 'EXS-108-1',
        order: 1,
        title: 'Inspect repository boundaries and ADR 0012',
        status: 'COMPLETED',
        startedAt: '2026-12-18T21:25:00Z',
        finishedAt: '2026-12-18T21:29:00Z',
        durationMs: 240_000,
        detail: 'Confirmed loopback-only binding and cookie session authentication rules.',
      },
      {
        id: 'EXS-108-2',
        order: 2,
        title: 'Synthesize execution steps and risk notes',
        status: 'COMPLETED',
        startedAt: '2026-12-18T21:29:00Z',
        finishedAt: '2026-12-18T21:36:14Z',
        durationMs: 434_000,
        detail: 'Flagged local Origin/Host enforcement warning for dev proxy.',
      },
    ],
    logs: [
      {
        id: 'LOG-108-1',
        timestamp: '2026-12-18T21:25:01Z',
        level: 'INFO',
        source: 'Planner',
        message: 'Collected project context package (412 included files, 0 secrets leaked).',
      },
      {
        id: 'LOG-108-2',
        timestamp: '2026-12-18T21:36:14Z',
        level: 'INFO',
        source: 'Planner',
        message: 'Plan v2 persisted; transitioning TSK-042 to WAITING_APPROVAL.',
      },
    ],
  },
  'EXE-107': {
    id: 'EXE-107',
    taskId: 'TSK-040',
    taskTitle: 'Validate Ollama fallback behavior on model timeout',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    agent: 'Debugger',
    status: 'FAILED',
    startedAt: '2026-12-18T20:19:00Z',
    finishedAt: '2026-12-18T20:20:00Z',
    durationMs: 60_000,
    summary: 'Intermittent lock release race reproduced after stream cancellation',
    result: null,
    errorMessage:
      'TIMEOUT_CANCELLATION_RACE: Operation lock remained held for 1.5s after cancellation request.',
    steps: [
      {
        id: 'EXS-107-1',
        order: 1,
        title: 'Run stalled-stream cancellation harness',
        status: 'FAILED',
        startedAt: '2026-12-18T20:19:00Z',
        finishedAt: '2026-12-18T20:20:00Z',
        durationMs: 60_000,
        detail: 'Follow-up inference test received 409 OPERATION_ALREADY_RUNNING.',
      },
    ],
    logs: [
      {
        id: 'LOG-107-1',
        timestamp: '2026-12-18T20:19:02Z',
        level: 'INFO',
        source: 'Debugger',
        message: 'Running FakeProvider delay harness with 60s inactivity threshold.',
      },
      {
        id: 'LOG-107-2',
        timestamp: '2026-12-18T20:19:58Z',
        level: 'WARN',
        source: 'Debugger',
        message: 'Cancellation accepted (202), waiting for worker lock release.',
      },
      {
        id: 'LOG-107-3',
        timestamp: '2026-12-18T20:20:00Z',
        level: 'ERROR',
        source: 'Debugger',
        message: 'Lock still active after cancel teardown; marking execution FAILED (recoverable).',
      },
    ],
  },
  'EXE-105': {
    id: 'EXE-105',
    taskId: 'TSK-039',
    taskTitle: 'Refresh architecture overview documentation after engine v1.4',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    agent: 'Documenter',
    status: 'COMPLETED',
    startedAt: '2026-12-18T18:58:00Z',
    finishedAt: '2026-12-18T19:01:40Z',
    durationMs: 220_000,
    summary: 'Generated updated architecture draft verified by human diff review',
    result: 'Updated docs/arquitetura/arquitetura-geral.md with zero critical review findings.',
    errorMessage: null,
    steps: [
      {
        id: 'EXS-105-1',
        order: 1,
        title: 'Generate Markdown documentation draft from engine contract v1.4',
        status: 'COMPLETED',
        startedAt: '2026-12-18T18:58:00Z',
        finishedAt: '2026-12-18T19:01:40Z',
        durationMs: 220_000,
        detail: 'Draft saved to document store and applied after confirmation.',
      },
    ],
    logs: [
      {
        id: 'LOG-105-1',
        timestamp: '2026-12-18T18:58:02Z',
        level: 'INFO',
        source: 'Documenter',
        message: 'Loaded engine contract v1.4 metadata.',
      },
      {
        id: 'LOG-105-2',
        timestamp: '2026-12-18T19:01:40Z',
        level: 'INFO',
        source: 'Documenter',
        message: 'Documentation draft completed and handed over to Reviewer.',
      },
    ],
  },
};

/**
 * Full details for all 7 specialized DocGen agents in development demo mode.
 * Strict invariant: only `Reviewer` has state WORKING because it owns active execution EXE-109.
 * All other 6 agents are explicitly IDLE with currentActivity = null.
 */
export const DEMO_AGENT_DETAILS: AgentDetail[] = [
  {
    id: 'orchestrator',
    role: 'Orchestrator',
    responsibility: 'Coordinates task lifecycle, delegation, and approval gates',
    capabilities: ['ROUTE_TASKS', 'ENFORCE_APPROVALS', 'DISPATCH_AGENTS'],
    available: true,
    state: 'IDLE',
    currentTaskId: null,
    currentExecutionId: null,
    currentActivity: null,
    lastResult: 'Routed TSK-042 plan for human approval',
    lastActiveAt: '2026-12-18T21:38:00Z',
    activityHistory: [
      {
        id: 'AGH-1',
        timestamp: '2026-12-18T21:38:00Z',
        taskId: 'TSK-042',
        executionId: 'EXE-108',
        summary: 'Transitioned TSK-042 to WAITING_APPROVAL after plan v2 validation.',
        outcome: 'SUCCEEDED',
      },
      {
        id: 'AGH-2',
        timestamp: '2026-12-18T21:37:00Z',
        taskId: 'TSK-041',
        executionId: 'EXE-109',
        summary: 'Dispatched Reviewer agent to audit TSK-041 acceptance criteria.',
        outcome: 'SUCCEEDED',
      },
    ],
  },
  {
    id: 'planner',
    role: 'Planner',
    responsibility: 'Produces structured execution plans and acceptance criteria',
    capabilities: ['READ_SNIPPETS', 'SEARCH_MEMORY', 'PROPOSE_PLAN'],
    available: true,
    state: 'IDLE',
    currentTaskId: null,
    currentExecutionId: null,
    currentActivity: null,
    lastResult: 'Drafted 4-step plan for TSK-042',
    lastActiveAt: '2026-12-18T21:36:14Z',
    activityHistory: [
      {
        id: 'AGH-3',
        timestamp: '2026-12-18T21:36:14Z',
        taskId: 'TSK-042',
        executionId: 'EXE-108',
        summary: 'Generated plan v2 with 4 steps and 3 acceptance criteria.',
        outcome: 'SUCCEEDED',
      },
    ],
  },
  {
    id: 'executor',
    role: 'Executor',
    responsibility: 'Applies approved implementation steps under repository policy',
    capabilities: ['READ_FILES', 'PROPOSE_DIFF', 'RUN_VALIDATORS'],
    available: true,
    state: 'IDLE',
    currentTaskId: null,
    currentExecutionId: null,
    currentActivity: null,
    lastResult: 'Completed changes for TSK-041',
    lastActiveAt: '2026-12-18T21:14:00Z',
    activityHistory: [
      {
        id: 'AGH-4',
        timestamp: '2026-12-18T21:14:00Z',
        taskId: 'TSK-041',
        executionId: null,
        summary: 'Prepared Flyway migration V5__operational_memory.sql under write policy.',
        outcome: 'SUCCEEDED',
      },
    ],
  },
  {
    id: 'reviewer',
    role: 'Reviewer',
    responsibility: 'Audits diffs, acceptance criteria, and regressions',
    capabilities: ['READ_DIFFS', 'VERIFY_CRITERIA', 'REPORT_FINDINGS'],
    available: true,
    state: 'WORKING',
    currentTaskId: 'TSK-041',
    currentExecutionId: 'EXE-109',
    currentActivity: 'EXE-109 · Reviewing TSK-041 acceptance criteria',
    lastResult: 'Approved TSK-039 with 0 critical issues',
    lastActiveAt: '2026-12-18T21:37:00Z',
    activityHistory: [
      {
        id: 'AGH-5',
        timestamp: '2026-12-18T21:37:00Z',
        taskId: 'TSK-041',
        executionId: 'EXE-109',
        summary: 'Auditing operational H2 memory migration and isolation tests.',
        outcome: 'RUNNING',
      },
      {
        id: 'AGH-6',
        timestamp: '2026-12-18T19:02:00Z',
        taskId: 'TSK-039',
        executionId: 'EXE-105',
        summary: 'Completed documentation review with 0 critical issues.',
        outcome: 'SUCCEEDED',
      },
    ],
  },
  {
    id: 'debugger',
    role: 'Debugger',
    responsibility: 'Diagnoses test failures, stack traces, and runtime regressions',
    capabilities: ['INSPECT_LOGS', 'ANALYZE_FAILURES', 'PROPOSE_FIX'],
    available: true,
    state: 'IDLE',
    currentTaskId: null,
    currentExecutionId: null,
    currentActivity: null,
    lastResult: 'Captured timeout diagnostics on TSK-040',
    lastActiveAt: '2026-12-18T20:20:00Z',
    activityHistory: [
      {
        id: 'AGH-7',
        timestamp: '2026-12-18T20:20:00Z',
        taskId: 'TSK-040',
        executionId: 'EXE-107',
        summary: 'Reproduced lock release race during cancellation timeout.',
        outcome: 'FAILED',
      },
    ],
  },
  {
    id: 'documenter',
    role: 'Documenter',
    responsibility: 'Generates and updates repository documentation from verified context',
    capabilities: ['READ_CONTEXT', 'GENERATE_MARKDOWN', 'LINK_REFERENCES'],
    available: true,
    state: 'IDLE',
    currentTaskId: null,
    currentExecutionId: null,
    currentActivity: null,
    lastResult: 'Updated architecture docs for TSK-039',
    lastActiveAt: '2026-12-18T19:01:40Z',
    activityHistory: [
      {
        id: 'AGH-8',
        timestamp: '2026-12-18T19:01:40Z',
        taskId: 'TSK-039',
        executionId: 'EXE-105',
        summary: 'Drafted engine v1.4 architecture overview updates.',
        outcome: 'SUCCEEDED',
      },
    ],
  },
  {
    id: 'memory',
    role: 'Memory Agent',
    responsibility: 'Maintains operational H2 memory and optional Obsidian Markdown vault',
    capabilities: ['QUERY_H2_MEMORY', 'RECORD_DECISIONS', 'INDEX_OBSIDIAN_OPTIONAL'],
    available: true,
    state: 'IDLE',
    currentTaskId: null,
    currentExecutionId: null,
    currentActivity: null,
    lastResult: '42 operational entries indexed in H2',
    lastActiveAt: '2026-12-18T21:40:00Z',
    activityHistory: [
      {
        id: 'AGH-9',
        timestamp: '2026-12-18T21:15:00Z',
        taskId: 'TSK-041',
        executionId: null,
        summary: 'Indexed ADR decision reference in operational H2 memory (Obsidian disconnected).',
        outcome: 'SUCCEEDED',
      },
    ],
  },
];

/**
 * Static review fixtures for development demo mode.
 */
export const DEMO_REVIEW_DETAILS: Record<string, ReviewDetail> = {
  'REV-021': {
    id: 'REV-021',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    taskId: 'TSK-040',
    taskTitle: 'Validate Ollama fallback behavior on model timeout',
    reviewerAgent: 'Reviewer',
    verdict: 'CHANGES_REQUESTED',
    summary:
      'Cancellation lock teardown exhibits a race window under 60s timeout stress; critical fix required before release.',
    criticalCount: 1,
    warningCount: 1,
    observationCount: 1,
    createdAt: '2026-12-18T20:24:00Z',
    evaluatedCriteria: [
      {
        id: 'RC-1',
        label: 'Stalled stream transitions cleanly to FAILED(TIMEOUT)',
        passed: true,
        notes: 'Error envelope code TIMEOUT verified.',
      },
      {
        id: 'RC-2',
        label: 'Operation lock releases immediately after cancellation completes',
        passed: false,
        notes: '1.5s race window caused intermittent 409 OPERATION_ALREADY_RUNNING.',
      },
      {
        id: 'RC-3',
        label: 'Logs contain no session tokens or full file contents',
        passed: true,
        notes: 'Verified operation_id sanitization in cancellation log.',
      },
    ],
    findings: [
      {
        id: 'FND-1',
        severity: 'CRITICAL',
        title: 'Operation lock held past cancellation acknowledgment',
        description:
          'Active operation registry entry is cleared in a background coroutine after returning HTTP 202, permitting immediate retry calls to collide with 409.',
        filePath: 'docgen-ai/src/docgen_ai/runtime/operations.py',
        line: 142,
        recommendation:
          'Await task cancellation cleanup or mark operation slot releasing atomically before releasing the caller gate.',
      },
      {
        id: 'FND-2',
        severity: 'WARNING',
        title: 'Missing explicit timeout unit test with FakeProvider delay > 1000ms',
        description:
          'Existing unit suite covers normal cancellation but does not assert consecutive inference after timeout.',
        filePath: 'docgen-ai/tests/unit/test_operations.py',
        line: 88,
        recommendation:
          'Add a deterministic regression test running a second inference immediately after a timed-out stream.',
      },
      {
        id: 'FND-3',
        severity: 'OBSERVATION',
        title: 'Consider emitting elapsed duration in cancellation audit log',
        description:
          'Including elapsed milliseconds helps engineers diagnose hardware-constrained local Ollama timeouts.',
        filePath: 'docgen-ai/src/docgen_ai/api/routes.py',
        line: 211,
        recommendation: 'Append duration_ms structured field without user input content.',
      },
    ],
    relatedFiles: [
      'docgen-ai/src/docgen_ai/runtime/operations.py',
      'docgen-ai/src/docgen_ai/api/routes.py',
      'docgen-ai/tests/unit/test_operations.py',
    ],
    recommendations: [
      'Serialize operation slot release before returning final error event on stream teardown.',
      'Add automated regression test reproducing consecutive run after cancellation.',
    ],
  },
  'REV-020': {
    id: 'REV-020',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    taskId: 'TSK-039',
    taskTitle: 'Refresh architecture overview documentation after engine v1.4',
    reviewerAgent: 'Reviewer',
    verdict: 'APPROVED',
    summary:
      'Architecture documentation matches engine contract v1.4 with accurate security boundaries and zero critical findings.',
    criticalCount: 0,
    warningCount: 0,
    observationCount: 1,
    createdAt: '2026-12-18T19:02:00Z',
    evaluatedCriteria: [
      {
        id: 'RC-4',
        label: 'All contract references updated to engine-api v1.4',
        passed: true,
        notes: null,
      },
      {
        id: 'RC-5',
        label: 'No planned features described as already implemented',
        passed: true,
        notes: null,
      },
    ],
    findings: [
      {
        id: 'FND-4',
        severity: 'OBSERVATION',
        title: 'Cross-link ADR 0010 from document version retention paragraph',
        description: 'Adding a direct relative link makes version retention rationale easier to locate.',
        filePath: 'docs/arquitetura/arquitetura-geral.md',
        line: 274,
        recommendation: 'Keep link relative to docs/adr/0010-arquivo-substituido-como-versao.md.',
      },
    ],
    relatedFiles: ['docs/arquitetura/arquitetura-geral.md'],
    recommendations: ['Ready to merge; minor cross-link suggestion is optional.'],
  },
};

/**
 * Static project architecture fixtures for development demo mode.
 * Notice `proj-billing-api` has analysisStatus = NOT_ANALYZED and empty arrays:
 * DocGen must NEVER invent components or dependencies when analysis has not run.
 */
export const DEMO_PROJECT_ARCHITECTURES: Record<string, ProjectArchitectureView> = {
  'proj-docgen-core': {
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    analysisStatus: 'ANALYZED',
    analyzedAt: '2026-12-18T19:02:00Z',
    summary:
      'Local-first multi-process architecture: Java Core owns authoritative state, H2 operational memory, file security policy, and local REST/SSE API; Python Engine runs stateless AI pipelines against local Ollama; Web GUI provides a visual console over loopback HTTP/SSE.',
    technologies: ['Java 21', 'Spring Boot', 'H2 + Flyway', 'Python 3.12', 'FastAPI', 'Pydantic', 'React 19', 'TypeScript', 'Ollama (local)'],
    components: [
      {
        id: 'comp-gui',
        name: 'Local Web GUI',
        kind: 'Frontend SPA',
        modulePath: 'gui/',
        responsibility: 'Visual console for projects, tasks, approvals, executions, agents, reviews, docs, and memory.',
        technologies: ['React 19', 'TypeScript', 'Vite', 'TanStack Query'],
      },
      {
        id: 'comp-backend',
        name: 'DocGen Backend Core',
        kind: 'Java Service',
        modulePath: 'docgen-backend/',
        responsibility: 'Authoritative state machine, file guardian, H2 persistence, agent orchestration, and loopback REST/SSE server.',
        technologies: ['Java 21', 'Spring Boot', 'H2', 'Flyway'],
      },
      {
        id: 'comp-engine',
        name: 'DocGen AI Engine',
        kind: 'Python Process',
        modulePath: 'docgen-ai/',
        responsibility: 'Stateless analysis pipelines, prompt templates, Pydantic output validation, and Ollama runtime adapter.',
        technologies: ['Python 3.12', 'FastAPI', 'Pydantic'],
      },
      {
        id: 'comp-memory',
        name: 'Persistent Memory Layer',
        kind: 'Storage Subsystem',
        modulePath: 'docgen-backend/src/main/resources/db/migration/',
        responsibility: 'Operational H2 database storage plus optional external Obsidian Markdown vault indexing.',
        technologies: ['H2', 'Flyway', 'Markdown'],
      },
    ],
    modules: [
      {
        path: 'docgen-backend/workspace',
        layer: 'Core Domain',
        description: 'Project registration, repository path validation, and workspace metadata.',
        fileCount: 14,
      },
      {
        path: 'docgen-backend/files',
        layer: 'Security Boundary',
        description: 'Canonical path checks, .gitignore rules, secret redaction, and atomic writes.',
        fileCount: 19,
      },
      {
        path: 'docgen-backend/engine',
        layer: 'Process Integration',
        description: 'Python process lifecycle, stdin bearer token handshake, and NDJSON client.',
        fileCount: 12,
      },
      {
        path: 'docgen-ai/pipelines',
        layer: 'AI Execution',
        description: 'Code analysis, documentation generation, and structured output validation.',
        fileCount: 16,
      },
      {
        path: 'gui/src',
        layer: 'Presentation',
        description: 'Local engineering UI, design tokens, HTTP/SSE service layer, and Vitest suite.',
        fileCount: 44,
      },
    ],
    dependencies: [
      { id: 'dep-1', name: 'spring-boot', version: '3.4.x', scope: 'runtime', ecosystem: 'Maven / Java' },
      { id: 'dep-2', name: 'h2', version: '2.3.x', scope: 'runtime', ecosystem: 'Maven / Java' },
      { id: 'dep-3', name: 'flyway-core', version: '10.x', scope: 'runtime', ecosystem: 'Maven / Java' },
      { id: 'dep-4', name: 'fastapi', version: '0.115.x', scope: 'runtime', ecosystem: 'Python / uv' },
      { id: 'dep-5', name: 'pydantic', version: '2.x', scope: 'runtime', ecosystem: 'Python / uv' },
      { id: 'dep-6', name: '@tanstack/react-query', version: '5.66.0', scope: 'runtime', ecosystem: 'npm / GUI' },
    ],
    relationships: [
      {
        id: 'rel-1',
        fromComponentId: 'comp-gui',
        toComponentId: 'comp-backend',
        kind: 'CONSUMES_API',
        protocol: 'HTTP REST + SSE (127.0.0.1)',
        description: 'Reads workspace state, triggers human-approved transitions, and subscribes to /api/v1/events.',
      },
      {
        id: 'rel-2',
        fromComponentId: 'comp-backend',
        toComponentId: 'comp-engine',
        kind: 'ORCHESTRATES',
        protocol: 'Loopback HTTP + NDJSON (Bearer stdin token)',
        description: 'Sends filtered context packages and streams structured inference results from local models.',
      },
      {
        id: 'rel-3',
        fromComponentId: 'comp-backend',
        toComponentId: 'comp-memory',
        kind: 'PERSISTS',
        protocol: 'Embedded JDBC (H2) / Optional Vault Adapter',
        description: 'Persists projects, tasks, transitions, and operational memory entries locally.',
      },
    ],
    structure: [
      { path: 'docgen-backend/', kind: 'DIRECTORY', summary: 'Java 21 Spring Boot Core & H2/Flyway' },
      { path: 'docgen-ai/', kind: 'DIRECTORY', summary: 'Python FastAPI local AI engine' },
      { path: 'contracts/engine-api/v1/', kind: 'DIRECTORY', summary: 'Internal Java <-> Python OpenAPI 3.1 contract' },
      { path: 'gui/', kind: 'DIRECTORY', summary: 'Local Web GUI (React + TypeScript + Vite)' },
      { path: 'docs/', kind: 'DIRECTORY', summary: 'Architecture, ADRs, API specs, and frontend guides' },
    ],
  },
  'proj-billing-api': {
    projectId: 'proj-billing-api',
    projectName: 'billing-service',
    analysisStatus: 'NOT_ANALYZED',
    analyzedAt: null,
    summary: null,
    technologies: ['TypeScript', 'Node.js', 'PostgreSQL'],
    components: [],
    modules: [],
    dependencies: [],
    relationships: [],
    structure: [
      { path: 'src/', kind: 'DIRECTORY', summary: 'Source tree (pending analysis)' },
      { path: 'package.json', kind: 'FILE', summary: 'Node.js package manifest' },
    ],
  },
};

/**
 * Static documentation fixtures for development demo mode.
 * Documents are strictly read-only (`writable: false`) unless a Backend edit endpoint exists.
 */
export const DEMO_DOCUMENT_DETAILS: Record<string, DocumentDetail> = {
  'DOC-001': {
    id: 'DOC-001',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    title: 'DocGen Architecture Overview',
    kind: 'ARCHITECTURE',
    path: 'docs/arquitetura/arquitetura-geral.md',
    source: 'GENERATED',
    generatedBy: 'Documenter',
    updatedAt: '2026-12-18T19:02:00Z',
    writable: false,
    references: [
      { label: 'Engine API Contract v1.4', targetPath: 'contracts/engine-api/v1/openapi.yaml', kind: 'CONTRACT' },
      { label: 'ADR 0003 — Local H2 + Flyway', targetPath: 'docs/adr/0003-persistencia-local-h2-flyway.md', kind: 'ADR' },
      { label: 'ADR 0010 — Versioned File Writes', targetPath: 'docs/adr/0010-arquivo-substituido-como-versao.md', kind: 'ADR' },
    ],
    content: `# DocGen Architecture Overview

DocGen operates strictly **local-first** on \`127.0.0.1\`. No repository source code or conversations leave the user's machine.

## Core Process Boundaries

- **Java Backend Core** owns projects, task state transitions, file security policies, and H2 operational persistence.
- **Python AI Engine** runs stateless analysis and documentation pipelines against local Ollama.
- **Local Web GUI** provides a visual engineering console synchronized with the CLI.

> Every AI-generated draft requires explicit human review before any file is written to a repository.

### Security Controls Summary

| Boundary | Enforcement | Owner |
| --- | --- | --- |
| Loopback API | \`127.0.0.1\` + Host/Origin validation | Backend |
| File Access | Canonical path containment + secret redaction | Backend |
| Markdown Preview | No raw HTML execution, no external image loading | GUI |

\`\`\`text
CLI / Web GUI  ──HTTP REST + SSE (127.0.0.1)──►  Java Core  ──NDJSON──►  Python Engine  ──►  Ollama
\`\`\`

See [ADR 0010](docs/adr/0010-arquivo-substituido-como-versao.md) for version retention rules.
![External diagram blocked by local-first policy](https://example.invalid/exfiltrate.png)
`,
  },
  'DOC-002': {
    id: 'DOC-002',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    title: 'Local API Integration Guide (Draft)',
    kind: 'API',
    path: 'docs/frontend/api-integration.md',
    source: 'REPOSITORY',
    generatedBy: null,
    updatedAt: '2026-12-18T21:45:00Z',
    writable: false,
    references: [
      { label: 'Frontend Architecture', targetPath: 'docs/frontend/architecture.md', kind: 'DOC' },
      { label: 'Implementation Roadmap', targetPath: 'docs/frontend/implementation-roadmap.md', kind: 'DOC' },
    ],
    content: `# Local API Integration Guide

1. The GUI communicates exclusively with the local DocGen Backend over \`127.0.0.1\`.
2. Errors follow **RFC 9457 Problem Details** with stable machine-readable \`code\` and \`traceId\`.
3. Server-Sent Events stream monotonic IDs to allow lossless reconnection and \`stream.reset\` recovery.

---

Never invoke Ollama directly from the browser; model management is mediated by the Backend.
`,
  },
  'DOC-003': {
    id: 'DOC-003',
    projectId: 'proj-billing-api',
    projectName: 'billing-service',
    title: 'Billing Service README',
    kind: 'README',
    path: 'README.md',
    source: 'REPOSITORY',
    generatedBy: null,
    updatedAt: '2026-12-17T18:10:00Z',
    writable: false,
    references: [
      { label: 'Package Manifest', targetPath: 'package.json', kind: 'FILE' },
    ],
    content: `# billing-service

Local repository registered in DocGen. Run \`docgen analyze\` to generate architectural documentation and dependency maps.
`,
  },
};

/**
 * Static persistent memory fixtures for development demo mode.
 * Clearly distinguishes operational H2 entries (always available) from external
 * Obsidian Markdown notes (strictly optional).
 */
export const DEMO_MEMORY_ENTRIES: Record<string, MemoryEntryDetail> = {
  'MEM-001': {
    id: 'MEM-001',
    title: 'Local-first REST API bound strictly to 127.0.0.1 with HttpOnly session cookie',
    source: 'H2',
    store: 'INTERNAL',
    state: 'ACTIVE',
    origin: 'AGENT',
    scope: 'PROJECT',
    category: 'DECISION',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    summary: 'Backend serves REST/SSE on loopback only; GUI authenticates via one-time launch code exchanged for an HttpOnly SameSite=Strict cookie.',
    tags: ['ADR-0012', 'security', 'loopback', 'session'],
    createdAt: '2026-12-18T14:00:00Z',
    updatedAt: '2026-12-18T21:40:00Z',
    recordedBy: 'Memory Agent',
    filePath: null,
    managed: true,
    editedOutside: false,
    contentHash: '9f2c4e6a8b0d1f3a5c7e9b1d3f5a7c9e1b3d5f7a9c1e3b5d7f9a1c3e5b7d9f1a',
    writable: true,
    deletable: true,
    content: `# Technical Decision: Loopback Local API & Session Auth

- **Storage origin:** Operational H2 database (does not depend on Obsidian).
- **Decision:** The local API binds strictly to \`127.0.0.1\`, validates \`Host\` and \`Origin\`, and uses an \`HttpOnly; SameSite=Strict\` cookie (\`docgen_session\`).
- **Consequence for GUI:** Never persist session tokens or secrets in \`localStorage\` or \`sessionStorage\`.
`,
  },
  'MEM-002': {
    id: 'MEM-002',
    title: 'Untrusted AI output and repository Markdown rendering policy (D-13)',
    source: 'H2',
    store: 'INTERNAL',
    state: 'ACTIVE',
    origin: 'USER',
    scope: 'GLOBAL',
    category: 'CONVENTION',
    projectId: null,
    projectName: null,
    summary: 'All Markdown from AI drafts or repositories must render without raw HTML execution or external image requests.',
    tags: ['D-13', 'markdown', 'prompt-injection', 'global'],
    createdAt: '2026-12-12T10:30:00Z',
    updatedAt: '2026-12-18T19:02:00Z',
    recordedBy: 'Memory Agent',
    filePath: null,
    managed: false,
    editedOutside: false,
    contentHash: '5c7e9b1d3f5a7c9e1b3d5f7a9c1e3b5d7f9a1c3e5b7d9f1a9f2c4e6a8b0d1f3a',
    writable: false,
    deletable: false,
    content: `# Global Security Convention: Untrusted Markdown (D-13)

1. Treat generated documents, logs, and repository Markdown as **untrusted text**.
2. Never render raw HTML tags or execute inline scripts.
3. Block remote image URLs so prompt-injected Markdown cannot exfiltrate local context.
`,
  },
  'MEM-003': {
    id: 'MEM-003',
    title: 'Ollama stream inactivity timeout troubleshooting checklist',
    source: 'H2',
    store: 'INTERNAL',
    state: 'ACTIVE',
    origin: 'AGENT',
    scope: 'PROJECT',
    category: 'PROBLEM',
    projectId: 'proj-docgen-core',
    projectName: 'docgen-core',
    summary: 'How to diagnose 60s stream inactivity timeouts on constrained local GPUs/CPUs.',
    tags: ['ollama', 'timeout', 'engine'],
    createdAt: '2026-12-18T20:25:00Z',
    updatedAt: '2026-12-18T20:25:00Z',
    recordedBy: 'Debugger',
    filePath: null,
    managed: true,
    editedOutside: false,
    contentHash: '1b3d5f7a9c1e3b5d7f9a1c3e5b7d9f1a9f2c4e6a8b0d1f3a5c7e9b1d3f5a7c9e',
    writable: true,
    deletable: true,
    content: `# Troubleshooting: Ollama Stream Inactivity Timeout

- Verify \`waiting_for_model\` keep-alive progress events are emitted every 10 seconds by \`docgen-ai\`.
- Prefer quantized 7B–14B models when running on CPU-only developer laptops.
- Confirm single-inference serialization (D-24) is active so local RAM is not saturated.
`,
  },
  'MEM-OBS-001': {
    id: 'MEM-OBS-001',
    title: 'Engineering Playbook — Code Review Escalation Notes',
    source: 'OBSIDIAN',
    store: 'FOLDER',
    state: 'ACTIVE',
    origin: 'EXTERNAL',
    scope: 'GLOBAL',
    category: 'PREFERENCE',
    projectId: null,
    projectName: null,
    summary: 'Personal Markdown note indexed from the connected Obsidian vault (read-only until Backend enables vault writes).',
    tags: ['obsidian', 'reviews', 'playbook'],
    createdAt: '2026-12-15T09:00:00Z',
    updatedAt: '2026-12-18T16:10:00Z',
    recordedBy: 'Obsidian Vault Indexer',
    filePath: 'Engineering/DocGen/Code-Review-Playbook.md',
    managed: false,
    editedOutside: false,
    contentHash: '2c4e6a8b0d1f3a5c7e9b1d3f5a7c9e1b3d5f7a9c1e3b5d7f9a1c3e5b7d9f1a9f',
    writable: false,
    deletable: false,
    content: `# Code Review Escalation Notes

> Indexed externally from Markdown files inside the optional Obsidian vault.

- Always triage **CRITICAL** findings before **WARNING** or **OBSERVATION** notes.
- Require explicit human confirmation before applying approved repository changes.
`,
  },
};

export const DEMO_MEMORY_HISTORY: MemoryHistoryItem[] = [
  {
    id: 'MH-103',
    timestamp: '2026-12-18T21:40:00Z',
    source: 'H2',
    action: 'RECORDED',
    actor: 'Memory Agent',
    summary: 'Recorded ADR-0012 loopback session decision in operational H2 store.',
  },
  {
    id: 'MH-102',
    timestamp: '2026-12-18T20:25:00Z',
    source: 'H2',
    action: 'RECORDED',
    actor: 'Debugger',
    summary: 'Stored Ollama timeout diagnostic note under docgen-core.',
  },
  {
    id: 'MH-101',
    timestamp: '2026-12-18T19:02:00Z',
    source: 'H2',
    action: 'UPDATED',
    actor: 'Memory Agent',
    summary: 'Verified global D-13 Markdown convention entry (42 operational entries indexed).',
  },
];

/**
 * Static AI provider fixtures for development demo mode.
 * The GUI NEVER communicates directly with Ollama; all data comes via DocGen Backend.
 */
export const DEMO_MODEL_PROVIDERS: ModelProviderDetail[] = [
  {
    id: 'ollama',
    provider: 'Ollama (via Backend)',
    status: 'AVAILABLE',
    connectionState: 'CONNECTED',
    selectedModel: 'qwen2.5-coder:14b',
    availableModels: [
      {
        name: 'qwen2.5-coder:14b',
        family: 'qwen2',
        parameterSize: '14.8B',
        quantization: 'Q4_K_M',
        sizeBytes: 9_000_000_000,
        contextWindow: 32768,
        modifiedAt: '2026-12-16T12:00:00Z',
      },
      {
        name: 'llama3.1:8b',
        family: 'llama',
        parameterSize: '8.0B',
        quantization: 'Q4_0',
        sizeBytes: 4_700_000_000,
        contextWindow: 16384,
        modifiedAt: '2026-12-14T08:30:00Z',
      },
      {
        name: 'deepseek-r1:7b',
        family: 'qwen2',
        parameterSize: '7.6B',
        quantization: 'Q4_K_M',
        sizeBytes: 4_680_000_000,
        contextWindow: 16384,
        modifiedAt: '2026-12-11T19:45:00Z',
      },
    ],
    configuration: {
      backendMediatedOnly: true,
      runtimeEndpointDisplay: 'Managed by DocGen Backend -> Python Engine -> local Ollama',
      contextWindow: 32768,
      maxConcurrentInferences: 1,
      requestTimeoutSeconds: 60,
    },
    message: 'Connected locally via DocGen Backend (single-inference queue active per D-24).',
    checkedAt: '2026-12-18T21:40:00Z',
  },
];

/**
 * Static categorized Settings fixtures for development demo mode.
 * Covers all 7 required categories without persisting sensitive data in the browser.
 */
export const DEMO_SETTINGS_SNAPSHOT: SettingsSnapshot = {
  updatedAt: '2026-12-18T21:30:00Z',
  browserSensitiveStorageAllowed: false,
  items: [
    // General
    {
      key: 'general.locale',
      category: 'general',
      label: 'Interface Language',
      description: 'Default language used by DocGen CLI reports and local Web UI.',
      valueType: 'SELECT',
      value: 'en',
      options: ['en', 'pt-BR'],
      editable: true,
      sensitive: false,
    },
    {
      key: 'general.requireExplicitApproval',
      category: 'general',
      label: 'Require Explicit Plan Approval',
      description: 'Pause every task in WAITING_APPROVAL before Executor applies changes.',
      valueType: 'BOOLEAN',
      value: true,
      editable: true,
      sensitive: false,
    },
    // Projects
    {
      key: 'projects.defaultWriteAllowed',
      category: 'projects',
      label: 'Allow Repository Writes by Default',
      description: 'New projects default to read-only unless explicitly authorized (ADR 0010).',
      valueType: 'BOOLEAN',
      value: false,
      editable: true,
      sensitive: false,
    },
    {
      key: 'projects.respectGitignore',
      category: 'projects',
      label: 'Respect .gitignore Rules',
      description: 'Exclude ignored build artifacts and vendor folders during repository scans.',
      valueType: 'BOOLEAN',
      value: true,
      editable: true,
      sensitive: false,
    },
    // Memory
    {
      key: 'memory.operationalStore',
      category: 'memory',
      label: 'Operational Memory Store',
      description: 'Authoritative embedded H2 database managed locally by DocGen Backend.',
      valueType: 'STRING',
      value: 'H2 Embedded (encrypted at rest via OS Key Vault)',
      editable: false,
      sensitive: false,
    },
    {
      key: 'memory.autoRecordDecisions',
      category: 'memory',
      label: 'Auto-Record Approved Technical Decisions',
      description: 'Allow Memory Agent to record approved task outcomes in H2 operational memory.',
      valueType: 'BOOLEAN',
      value: true,
      editable: true,
      sensitive: false,
    },
    // Models
    {
      key: 'models.defaultProvider',
      category: 'models',
      label: 'Active Local Provider',
      description: 'AI runtime orchestrated exclusively by the Backend Python engine.',
      valueType: 'SELECT',
      value: 'ollama',
      options: ['ollama'],
      editable: false,
      sensitive: false,
    },
    {
      key: 'models.streamTimeoutSeconds',
      category: 'models',
      label: 'Stream Inactivity Timeout (seconds)',
      description: 'Maximum idle wait before marking a stalled model stream as TIMEOUT.',
      valueType: 'NUMBER',
      value: 60,
      editable: true,
      sensitive: false,
    },
    // Agents
    {
      key: 'agents.maxPlanIterations',
      category: 'agents',
      label: 'Maximum Review/Fix Iterations',
      description: 'Upper bound on automated Planner/Executor/Reviewer cycles per task.',
      valueType: 'NUMBER',
      value: 3,
      editable: true,
      sensitive: false,
    },
    {
      key: 'agents.showCapabilitiesInRoster',
      category: 'agents',
      label: 'Display Declared Agent Capabilities',
      description: 'Show read/write capability flags reported by GET /api/v1/agents.',
      valueType: 'BOOLEAN',
      value: true,
      editable: true,
      sensitive: false,
    },
    // Interface
    {
      key: 'interface.theme',
      category: 'interface',
      label: 'Color Theme',
      description: 'DocGen ships dark-first for sustained engineering readability.',
      valueType: 'SELECT',
      value: 'dark',
      options: ['dark'],
      editable: false,
      sensitive: false,
    },
    {
      key: 'interface.compactTables',
      category: 'interface',
      label: 'Dense Operational Tables',
      description: 'Keep tabular data compact for high information clarity.',
      valueType: 'BOOLEAN',
      value: true,
      editable: true,
      sensitive: false,
    },
    // System
    {
      key: 'system.bindAddress',
      category: 'system',
      label: 'Local API Bind Address',
      description: 'Fixed loopback binding enforced by ADR 0012 (never exposed to LAN).',
      valueType: 'STRING',
      value: '127.0.0.1',
      editable: false,
      sensitive: false,
    },
    {
      key: 'system.telemetryEnabled',
      category: 'system',
      label: 'External Telemetry / Analytics',
      description: 'Strict local-first policy: zero external telemetry or analytics.',
      valueType: 'BOOLEAN',
      value: false,
      editable: false,
      sensitive: false,
    },
  ],
};
