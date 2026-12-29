import {
  Activity,
  Bot,
  Boxes,
  CheckSquare,
  Cpu,
  Database,
  FileText,
  FolderKanban,
  LayoutDashboard,
  PlayCircle,
  Settings,
  ShieldAlert,
  ShieldCheck,
  Stethoscope,
  type LucideIcon,
} from 'lucide-react';
import type { TranslationKey } from '@/i18n';

export interface NavItemConfig {
  path: string;
  label: string;
  labelKey: TranslationKey;
  group: 'Workspace' | 'Engineering' | 'Knowledge' | 'System';
  icon: LucideIcon;
  implementedInStage: number;
  summary: string;
  proposedEndpoints: string[];
}

export const NAV_GROUPS: Array<{
  title: NavItemConfig['group'];
  titleKey: TranslationKey;
  items: NavItemConfig[];
}> = [
  {
    title: 'Workspace',
    titleKey: 'nav.group.Workspace',
    items: [
      {
        path: '/overview',
        label: 'Overview',
        labelKey: 'nav.overview',
        group: 'Workspace',
        icon: LayoutDashboard,
        implementedInStage: 1,
        summary: 'Operational view of the current workspace, projects, tasks, executions, agents, memory, and AI provider.',
        proposedEndpoints: ['GET /api/v1/overview', 'GET /api/v1/health'],
      },
      {
        path: '/projects',
        label: 'Projects',
        labelKey: 'nav.projects',
        group: 'Workspace',
        icon: FolderKanban,
        implementedInStage: 2,
        summary: 'Project registry, stack detection, repository structure, analysis status, architecture context, and activity history.',
        proposedEndpoints: ['GET /api/v1/projects', 'POST /api/v1/projects', 'GET /api/v1/projects/{projectId}'],
      },
    ],
  },
  {
    title: 'Engineering',
    titleKey: 'nav.group.Engineering',
    items: [
      {
        path: '/tasks',
        label: 'Tasks',
        labelKey: 'nav.tasks',
        group: 'Engineering',
        icon: CheckSquare,
        implementedInStage: 2,
        summary: 'Task lifecycle list across all 11 Backend states, filtering, plans, acceptance criteria, and approval controls.',
        proposedEndpoints: [
          'GET /api/v1/tasks',
          'GET /api/v1/tasks/{taskId}',
          'POST /api/v1/tasks/{taskId}/approve',
          'POST /api/v1/tasks/{taskId}/cancel',
          'POST /api/v1/tasks/{taskId}/resume',
        ],
      },
      {
        path: '/approvals',
        label: 'Approvals',
        labelKey: 'nav.approvals',
        group: 'Engineering',
        icon: ShieldAlert,
        implementedInStage: 12,
        summary: 'Centralized queue of tasks waiting for explicit human approval and proposed memory notes.',
        proposedEndpoints: ['GET /api/v1/tasks?status=WAITING_APPROVAL', 'GET /api/v1/memory/notes?state=PROPOSED'],
      },
      {
        path: '/executions',
        label: 'Executions',
        labelKey: 'nav.executions',
        group: 'Engineering',
        icon: PlayCircle,
        implementedInStage: 3,
        summary: 'Active and historical agent executions, step breakdown, logs, and live SSE progress streaming.',
        proposedEndpoints: ['GET /api/v1/executions', 'GET /api/v1/executions/{executionId}', 'GET /api/v1/events'],
      },
      {
        path: '/agents',
        label: 'Agents',
        labelKey: 'nav.agents',
        group: 'Engineering',
        icon: Bot,
        implementedInStage: 3,
        summary: 'Live operational view of the 7 specialized agents (Orchestrator, Planner, Executor, Reviewer, Debugger, Documenter, Memory Agent).',
        proposedEndpoints: ['GET /api/v1/agents'],
      },
      {
        path: '/reviews',
        label: 'Reviews',
        labelKey: 'nav.reviews',
        group: 'Engineering',
        icon: ShieldCheck,
        implementedInStage: 4,
        summary: 'Task-scoped technical reviews, Backend-computed verdicts, and deterministic vs model findings.',
        proposedEndpoints: [
          'GET /api/v1/tasks/{taskId}/reviews',
          'GET /api/v1/tasks/{taskId}/reviews/{number}',
          'POST /api/v1/tasks/{taskId}/reviews',
        ],
      },
    ],
  },
  {
    title: 'Knowledge',
    titleKey: 'nav.group.Knowledge',
    items: [
      {
        path: '/architecture',
        label: 'Architecture',
        labelKey: 'nav.architecture',
        group: 'Knowledge',
        icon: Boxes,
        implementedInStage: 4,
        summary: 'Real project components, modules, dependencies, relationships, and detected technologies.',
        proposedEndpoints: ['GET /api/v1/projects/{projectId}/architecture'],
      },
      {
        path: '/documentation',
        label: 'Documentation',
        labelKey: 'nav.documentation',
        group: 'Knowledge',
        icon: FileText,
        implementedInStage: 4,
        summary: 'Searchable read-only Markdown documentation viewer with untrusted-content safeguards and references.',
        proposedEndpoints: ['GET /api/v1/documents', 'GET /api/v1/documents/{docId}'],
      },
      {
        path: '/memory',
        label: 'Memory',
        labelKey: 'nav.memory',
        group: 'Knowledge',
        icon: Database,
        implementedInStage: 5,
        summary: 'Persistent knowledge management separating operational H2 memory and optional Obsidian Markdown vault.',
        proposedEndpoints: [
          'GET /api/v1/memory/status',
          'GET /api/v1/memory/entries',
          'POST /api/v1/memory/obsidian/connect',
          'POST /api/v1/memory/obsidian/disconnect',
        ],
      },
    ],
  },
  {
    title: 'System',
    titleKey: 'nav.group.System',
    items: [
      {
        path: '/models',
        label: 'Models',
        labelKey: 'nav.models',
        group: 'System',
        icon: Cpu,
        implementedInStage: 5,
        summary: 'Local AI provider management (Ollama via Backend), availability, installed models, and active model selection.',
        proposedEndpoints: ['GET /api/v1/models/providers', 'PATCH /api/v1/models/selection'],
      },
      {
        path: '/diagnostics',
        label: 'Diagnostics',
        labelKey: 'nav.diagnostics',
        group: 'System',
        icon: Stethoscope,
        implementedInStage: 12,
        summary: 'Environment health verification, honest component statuses, and sanitized local diagnostic exports.',
        proposedEndpoints: ['GET /api/v1/system/status', 'GET /api/v1/system/version', 'GET /api/v1/memory'],
      },
      {
        path: '/settings',
        label: 'Settings',
        labelKey: 'nav.settings',
        group: 'System',
        icon: Settings,
        implementedInStage: 5,
        summary: 'Categorized local configuration for General, Projects, Memory, Models, Agents, Interface, and System.',
        proposedEndpoints: ['GET /api/v1/settings', 'PATCH /api/v1/settings'],
      },
    ],
  },
];

export const ALL_NAV_ITEMS: NavItemConfig[] = NAV_GROUPS.flatMap((group) => group.items);

export function findNavItem(pathname: string): NavItemConfig | undefined {
  return ALL_NAV_ITEMS.find(
    (item) => pathname === item.path || pathname.startsWith(`${item.path}/`),
  );
}

export { Activity };
