import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';
import { UiPreferencesProvider } from '@/preferences/UiPreferencesContext';
import { ModuleDependencyGraph } from './ModuleDependencyGraph';

describe('ModuleDependencyGraph', () => {
  it('renders verified module nodes and edges and supports keyboard selection & reset', async () => {
    const user = userEvent.setup();
    const onSelect = vi.fn();

    render(
      <UiPreferencesProvider initialPreferences={{ locale: 'en-US' }}>
        <ModuleDependencyGraph
          components={[
            {
              id: 'core',
              name: 'docgen-core',
              kind: 'MODULE',
              modulePath: 'docgen-core',
              responsibility: 'Core engine',
              technologies: ['Java'],
            },
            {
              id: 'api',
              name: 'docgen-api',
              kind: 'MODULE',
              modulePath: 'docgen-api',
              responsibility: 'REST layer',
              technologies: ['Spring Boot'],
            },
          ]}
          relationships={[
            {
              id: 'rel-1',
              fromComponentId: 'api',
              toComponentId: 'core',
              kind: 'DEPENDS_ON',
              description: 'Maven module dependency',
            },
          ]}
          selectedComponentId="api"
          onSelectComponent={onSelect}
        />
      </UiPreferencesProvider>,
    );

    expect(screen.getByRole('img', { name: /Interactive Module Dependency Graph/i })).toBeInTheDocument();
    await user.selectOptions(
      screen.getByRole('combobox', { name: /Highlight module in dependency graph/i }),
      'core',
    );
    expect(onSelect).toHaveBeenCalledWith('core');

    await user.click(screen.getByRole('button', { name: /Show all edges/i }));
    expect(onSelect).toHaveBeenCalledWith(null);
  });
});
