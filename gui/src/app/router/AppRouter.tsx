import { Navigate, Route, Routes } from 'react-router-dom';
import { AppShell } from '@/app/layout/AppShell';
import { ALL_NAV_ITEMS } from '@/app/router/navigation';
import { OverviewPage } from '@/features/overview/OverviewPage';
import { PlannedSectionPage } from '@/features/shared/PlannedSectionPage';

export function AppRoutes() {
  const plannedSections = ALL_NAV_ITEMS.filter((item) => item.path !== '/overview');

  return (
    <AppShell>
      <Routes>
        <Route path="/" element={<Navigate to="/overview" replace />} />
        <Route path="/overview" element={<OverviewPage />} />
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
