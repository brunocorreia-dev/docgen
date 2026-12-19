import { BrowserRouter } from 'react-router-dom';
import { AppProviders, type AppProvidersProps } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';

export function App(props: Omit<AppProvidersProps, 'children'> = {}) {
  return (
    <AppProviders {...props}>
      <BrowserRouter>
        <AppRoutes />
      </BrowserRouter>
    </AppProviders>
  );
}
