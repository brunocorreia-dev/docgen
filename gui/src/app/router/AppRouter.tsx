import { Navigate, Route, Routes } from 'react-router-dom';
import { AppShell } from '@/app/layout/AppShell';
import { ALL_NAV_ITEMS } from '@/app/router/navigation';
import { OverviewPage } from '@/features/overview/OverviewPage';
import { ProjectDetailPage } from '@/features/projects/ProjectDetailPage';
import { ProjectsPage } from '@/features/projects/ProjectsPage';
import { PlannedSectionPage } from '@/features/shared/PlannedSectionPage';
import { TaskDetailPage } from '@/features/tasks/TaskDetailPage';
import { TasksPage } from '@/features/tasks/TasksPage';

const IMPLEMENTED_PATHS = new Set(['/overview', '/projects', '/tasks']);

export function AppRoutes() {
  const plannedSections = ALL_NAV_ITEMS.filter((item) => !IMPLEMENTED_PATHS.has(item.path));

  return (
    <AppShell>
      <Routes>
        <Route path="/" element={<Navigate to="/overview" replace />} />
        <Route path="/overview" element={<OverviewPage />} />
        <Route path="/projects" element={<ProjectsPage />} />
        <Route path="/projects/:projectId" element={<ProjectDetailPage />} />
        <Route path="/tasks" element={<TasksPage />} />
        <Route path="/tasks/:taskId" element={<TaskDetailPage />} />
        {plannedSections.map((section) => (
          <Route
            key={section.path}
            path={`${section.path}/*`}
            element={<PlannedSectionPage section={section} />}
          />
        ))}
        <Route path="*" element={<Navigate to="/overview" replace />} />
      </Routes>
    </AppShell>
  );
}
