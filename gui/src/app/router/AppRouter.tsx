import { lazy, Suspense } from 'react';
import { Navigate, Route, Routes } from 'react-router-dom';
import { AppShell } from '@/app/layout/AppShell';
import { LoadingState } from '@/components/feedback/StateViews';
import { OverviewPage } from '@/features/overview/OverviewPage';

// Lazy-load secondary feature routes to keep the initial local console bundle compact.
const ProjectsPage = lazy(() =>
  import('@/features/projects/ProjectsPage').then((m) => ({ default: m.ProjectsPage })),
);
const ProjectDetailPage = lazy(() =>
  import('@/features/projects/ProjectDetailPage').then((m) => ({ default: m.ProjectDetailPage })),
);
const TasksPage = lazy(() =>
  import('@/features/tasks/TasksPage').then((m) => ({ default: m.TasksPage })),
);
const TaskDetailPage = lazy(() =>
  import('@/features/tasks/TaskDetailPage').then((m) => ({ default: m.TaskDetailPage })),
);
const ApprovalsCenterPage = lazy(() =>
  import('@/features/approvals/ApprovalsCenterPage').then((m) => ({
    default: m.ApprovalsCenterPage,
  })),
);
const ExecutionsPage = lazy(() =>
  import('@/features/executions/ExecutionsPage').then((m) => ({ default: m.ExecutionsPage })),
);
const ExecutionDetailPage = lazy(() =>
  import('@/features/executions/ExecutionDetailPage').then((m) => ({
    default: m.ExecutionDetailPage,
  })),
);
const AgentsPage = lazy(() =>
  import('@/features/agents/AgentsPage').then((m) => ({ default: m.AgentsPage })),
);
const ReviewsPage = lazy(() =>
  import('@/features/reviews/ReviewsPage').then((m) => ({ default: m.ReviewsPage })),
);
const ReviewDetailPage = lazy(() =>
  import('@/features/reviews/ReviewDetailPage').then((m) => ({ default: m.ReviewDetailPage })),
);
const ArchitecturePage = lazy(() =>
  import('@/features/architecture/ArchitecturePage').then((m) => ({ default: m.ArchitecturePage })),
);
const DocumentationPage = lazy(() =>
  import('@/features/documentation/DocumentationPage').then((m) => ({
    default: m.DocumentationPage,
  })),
);
const MemoryPage = lazy(() =>
  import('@/features/memory/MemoryPage').then((m) => ({ default: m.MemoryPage })),
);
const ModelsPage = lazy(() =>
  import('@/features/models/ModelsPage').then((m) => ({ default: m.ModelsPage })),
);
const DiagnosticsPage = lazy(() =>
  import('@/features/diagnostics/DiagnosticsPage').then((m) => ({ default: m.DiagnosticsPage })),
);
const SettingsPage = lazy(() =>
  import('@/features/settings/SettingsPage').then((m) => ({ default: m.SettingsPage })),
);

export function AppRoutes() {
  return (
    <AppShell>
      <Suspense fallback={<LoadingState label="Loading view…" />}>
        <Routes>
          <Route path="/" element={<Navigate to="/overview" replace />} />
          <Route path="/overview" element={<OverviewPage />} />
          <Route path="/projects" element={<ProjectsPage />} />
          <Route path="/projects/:projectId" element={<ProjectDetailPage />} />
          <Route path="/tasks" element={<TasksPage />} />
          <Route path="/tasks/:taskId" element={<TaskDetailPage />} />
          <Route path="/tasks/:taskId/reviews/:reviewNumber" element={<ReviewDetailPage />} />
          <Route path="/approvals" element={<ApprovalsCenterPage />} />
          <Route path="/executions" element={<ExecutionsPage />} />
          <Route path="/executions/:executionId" element={<ExecutionDetailPage />} />
          <Route path="/agents" element={<AgentsPage />} />
          <Route path="/reviews" element={<ReviewsPage />} />
          <Route path="/reviews/:taskId/:reviewNumber" element={<ReviewDetailPage />} />
          <Route path="/architecture" element={<ArchitecturePage />} />
          <Route path="/documentation" element={<DocumentationPage />} />
          <Route path="/documentation/:documentId" element={<DocumentationPage />} />
          <Route path="/memory" element={<MemoryPage />} />
          <Route path="/models" element={<ModelsPage />} />
          <Route path="/diagnostics" element={<DiagnosticsPage />} />
          <Route path="/settings" element={<SettingsPage />} />
          <Route path="*" element={<Navigate to="/overview" replace />} />
        </Routes>
      </Suspense>
    </AppShell>
  );
}
