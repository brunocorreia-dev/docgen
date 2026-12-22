import { QueryClient } from '@tanstack/react-query';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { describe, expect, it } from 'vitest';
import { AppProviders } from '@/app/providers/AppProviders';
import { AppRoutes } from '@/app/router/AppRouter';
import { createDocGenClient } from '@/services/api/docgenClient';

function renderMemoryApp(initialRoute = '/memory') {
  const apiClient = createDocGenClient({
    baseUrl: 'http://127.0.0.1:8080',
    dataMode: 'demo',
    requestTimeoutMs: 5_000,
  });
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });

  return render(
    <AppProviders apiClient={apiClient} queryClient={queryClient} enableRealtime={false}>
      <MemoryRouter initialEntries={[initialRoute]}>
        <AppRoutes />
      </MemoryRouter>
    </AppProviders>,
  );
}

describe('Memory feature (H2 operational vs optional Obsidian vault)', () => {
  it('operates with Obsidian disconnected, connects and disconnects a vault with Zod validation and confirmation', async () => {
    const user = userEvent.setup();
    renderMemoryApp();

    const main = screen.getByRole('main');
    expect(await within(main).findByText('Operational Memory (H2)')).toBeInTheDocument();
    expect(
      within(main).getByText(/Obsidian is optional and not required to use DocGen/i),
    ).toBeInTheDocument();

    // H2 operational entries are visible even with Obsidian disconnected; Obsidian note is hidden
    const list = within(main).getByRole('list', { name: /memory entries/i });
    expect(within(list).getByText(/Local-first REST API bound strictly to 127\.0\.0\.1/i)).toBeInTheDocument();
    expect(within(list).queryByText(/Code Review Escalation Notes/i)).not.toBeInTheDocument();

    // Connect optional Obsidian vault -> validates relative path first
    await user.click(within(main).getByRole('button', { name: /connect vault/i }));
    await user.type(screen.getByLabelText('Vault Directory Path'), 'relative/vault');
    await user.click(screen.getByRole('button', { name: /^connect vault$/i }));
    expect(await screen.findByText(/provide an absolute local path/i)).toBeInTheDocument();

    // Provide valid absolute vault path -> vault connects and external Obsidian Markdown note appears
    const vaultInput = screen.getByLabelText('Vault Directory Path');
    await user.clear(vaultInput);
    await user.type(vaultInput, '/home/engineer/ObsidianVault');
    await user.click(screen.getByRole('button', { name: /^connect vault$/i }));

    await waitFor(() => {
      expect(
        within(main).getByText('Vault path: /home/engineer/ObsidianVault'),
      ).toBeInTheDocument();
    });
    expect(await within(list).findByText(/Code Review Escalation Notes/i)).toBeInTheDocument();

    // Disconnect vault requires explicit confirmation and leaves H2 memory intact
    await user.click(within(main).getByRole('button', { name: /disconnect vault/i }));
    expect(screen.getByText('Disconnect Obsidian vault?')).toBeInTheDocument();
    const confirmButtons = screen.getAllByRole('button', { name: /^disconnect vault$/i });
    await user.click(confirmButtons[confirmButtons.length - 1]!);

    await waitFor(() => {
      expect(within(main).getByText('DISCONNECTED')).toBeInTheDocument();
    });
    expect(
      within(list).getByText(/Local-first REST API bound strictly to 127\.0\.0\.1/i),
    ).toBeInTheDocument();
  });

  it('enforces Backend write/delete permissions and edits writable H2 entries safely', async () => {
    const user = userEvent.setup();
    renderMemoryApp();

    const main = screen.getByRole('main');
    const list = await within(main).findByRole('list', { name: /memory entries/i });

    // MEM-001 is writable -> Edit and Delete buttons appear
    expect(await within(main).findByRole('button', { name: /^edit$/i })).toBeInTheDocument();
    await user.click(within(main).getByRole('button', { name: /^edit$/i }));

    const editor = within(main).getByLabelText(/markdown content/i);
    await user.clear(editor);
    await user.type(editor, '# Updated Decision Note\n\nVerified loopback cookie policy.');
    await user.click(within(main).getByRole('button', { name: /save changes/i }));

    expect(
      await within(main).findByRole('heading', { name: 'Updated Decision Note', level: 1 }),
    ).toBeInTheDocument();

    // Switch to read-only global convention MEM-002 -> Edit and Delete must NOT render
    await user.click(
      within(list).getByRole('button', { name: /Untrusted AI output and repository Markdown/i }),
    );
    expect(await within(main).findByText('READ_ONLY')).toBeInTheDocument();
    expect(within(main).queryByRole('button', { name: /^edit$/i })).not.toBeInTheDocument();
    expect(within(main).queryByRole('button', { name: /^delete$/i })).not.toBeInTheDocument();
  });

  it('creates a new memory note via CreateNoteDialog and enforces B5 category/project scope rules', async () => {
    const user = userEvent.setup();
    renderMemoryApp();

    const main = screen.getByRole('main');
    expect(await within(main).findByRole('button', { name: /new note/i })).toBeInTheDocument();
    await user.click(within(main).getByRole('button', { name: /new note/i }));

    // Global category CONVENTION disables project selection and saves immediately
    expect(screen.getByLabelText(/project/i, { selector: '#create-note-project' })).toBeDisabled();
    await user.type(screen.getByLabelText(/^title$/i), 'Use strict TypeScript');
    await user.type(screen.getByLabelText(/markdown body/i), 'Always enable strict mode in tsconfig.');
    await user.click(screen.getByRole('button', { name: /^create note$/i }));

    expect(
      await within(main).findByRole('heading', { name: 'Use strict TypeScript' }),
    ).toBeInTheDocument();
  });
});
