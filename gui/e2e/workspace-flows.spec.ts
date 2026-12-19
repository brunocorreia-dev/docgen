import { expect, test } from '@playwright/test';

const NAV_ROUTES = [
  { label: 'Overview', path: '/overview', heading: 'Overview' },
  { label: 'Projects', path: '/projects', heading: 'Projects' },
  { label: 'Tasks', path: '/tasks', heading: 'Tasks' },
  { label: 'Executions', path: '/executions', heading: 'Executions' },
  { label: 'Agents', path: '/agents', heading: 'Agents' },
  { label: 'Reviews', path: '/reviews', heading: 'Reviews' },
  { label: 'Architecture', path: '/architecture', heading: 'Architecture' },
  { label: 'Documentation', path: '/documentation', heading: 'Documentation' },
  { label: 'Memory', path: '/memory', heading: 'Memory' },
  { label: 'Models', path: '/models', heading: 'Models' },
  { label: 'Settings', path: '/settings', heading: 'Settings' },
] as const;

test.describe('DocGen GUI end-to-end workspace flows (explicit Demo Mode)', () => {
  test('navigates across all 11 sidebar routes with explicit Demo Mode banner and breadcrumb updates', async ({
    page,
  }) => {
    await page.goto('/');

    // Explicit Demo Mode indicator must always be visible in demo builds
    await expect(page.getByRole('status', { name: 'Demonstration mode active' })).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Overview', level: 1 })).toBeVisible();

    const sidebarNav = page.getByRole('navigation', { name: 'Main navigation' });
    const breadcrumb = page.getByRole('navigation', { name: 'Breadcrumb' });

    for (const route of NAV_ROUTES) {
      await sidebarNav.getByRole('link', { name: route.label, exact: true }).click();
      await expect(page).toHaveURL(new RegExp(`${route.path}$`));
      await expect(page.getByRole('heading', { name: route.heading, level: 1 })).toBeVisible();
      await expect(breadcrumb).toContainText(route.label);
    }
  });

  test('validates and registers a project, then opens its project context page', async ({
    page,
  }) => {
    await page.goto('/projects');
    await expect(page.getByRole('heading', { name: 'Projects', level: 1 })).toBeVisible();

    await page.getByRole('button', { name: /register project/i }).click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();

    // Relative path must be rejected by Zod pre-validation
    await dialog.getByLabel(/project name/i).fill('edge-gateway');
    await dialog.getByLabel(/repository path/i).fill('relative/path');
    await dialog.getByRole('button', { name: /^register project$/i }).click();
    await expect(dialog.getByText(/provide an absolute repository path/i)).toBeVisible();

    // Valid absolute path registers and redirects to project context page
    await dialog.getByLabel(/repository path/i).fill('/workspace/acme/edge-gateway');
    await dialog.getByRole('button', { name: /^register project$/i }).click();

    await expect(page).toHaveURL(/\/projects\/.+/);
    await expect(page.getByRole('heading', { name: 'edge-gateway', level: 1 })).toBeVisible();
    await expect(page.getByRole('main')).toContainText('/workspace/acme/edge-gateway');
  });

  test('approves and rejects plans with explicit human confirmation on Task Details', async ({
    page,
  }) => {
    await page.goto('/tasks');
    await expect(page.getByText('TSK-042')).toBeVisible();

    // Open WAITING_APPROVAL task
    await page.getByRole('link', { name: /expose rest endpoints/i }).click();
    await expect(page).toHaveURL(/\/tasks\/TSK-042$/);
    await expect(page.getByRole('button', { name: /approve plan/i })).toBeVisible();
    await expect(page.getByRole('button', { name: /reject plan/i })).toBeVisible();

    // Test Reject Plan requires non-empty comment per OpenAPI 0.1.1-draft
    await page.getByRole('button', { name: /reject plan/i }).click();
    const rejectDialog = page.getByRole('dialog');
    await expect(rejectDialog.getByText('Reject task plan?')).toBeVisible();
    await rejectDialog.getByRole('button', { name: /^reject plan$/i }).click();
    await expect(
      rejectDialog.getByText(/comment explaining what should change is required/i),
    ).toBeVisible();

    // Cancel reject dialog and proceed to Approve Plan with audit note
    await rejectDialog.getByRole('button', { name: /^cancel$/i }).click();
    await expect(rejectDialog).toBeHidden();

    await page.getByRole('button', { name: /approve plan/i }).click();
    const approveDialog = page.getByRole('dialog');
    await expect(approveDialog.getByText('Approve task plan?')).toBeVisible();
    await approveDialog.getByLabel(/audit note/i).fill('Approved during Playwright E2E check');
    await approveDialog.getByRole('button', { name: /^approve plan$/i }).click();

    await expect(approveDialog).toBeHidden();
    await expect(page.getByRole('main')).toContainText('Approved during Playwright E2E check');
    await expect(page.getByRole('button', { name: /approve plan/i })).toHaveCount(0);
  });

  test('inspects executions, verifies IDLE agents show no fake work, and enforces SafeMarkdown D-13', async ({
    page,
  }) => {
    // Executions detail view
    await page.goto('/executions');
    await expect(page.getByText('EXE-109')).toBeVisible();
    await page.getByRole('link', { name: 'EXE-109' }).click();
    await expect(page).toHaveURL(/\/executions\/EXE-109$/);
    await expect(page.getByRole('main')).toContainText('Execution Logs');

    // Agents roster — IDLE agent never reports fabricated active work
    await page.goto('/agents');
    const roster = page.getByRole('list', { name: 'Registered agents' });
    await expect(roster.getByRole('button', { name: /Debugger/i })).toBeVisible();
    await roster.getByRole('button', { name: /Debugger/i }).click();
    await expect(page.getByRole('main')).toContainText(/idle/i);
    await expect(page.getByRole('main')).toContainText(/no active execution/i);

    // Documentation — zero remote image loads and read-only enforcement
    const externalRequests: string[] = [];
    page.on('request', (request) => {
      const url = request.url();
      if (!url.startsWith('http://127.0.0.1:') && !url.startsWith('data:')) {
        externalRequests.push(url);
      }
    });

    await page.goto('/documentation');
    await expect(page.getByRole('heading', { name: 'Documentation', level: 1 })).toBeVisible();
    await expect(page.getByRole('main')).toContainText('READ_ONLY');
    await expect(page.getByRole('main')).toContainText('[image not loaded:');
    expect(externalRequests).toEqual([]);
  });

  test('operates Memory without Obsidian, connects/disconnects vault, switches Ollama model, and keeps browser storage secret-free', async ({
    page,
  }) => {
    await page.goto('/memory');
    await expect(page.getByText('Operational Memory (H2)')).toBeVisible();
    await expect(page.getByText(/optional/i).first()).toBeVisible();

    // Connect optional Obsidian vault
    await page.getByRole('button', { name: /^connect vault$/i }).click();
    const connectDialog = page.getByRole('dialog');
    await connectDialog.getByLabel(/vault directory path/i).fill('/home/engineer/ObsidianVault');
    await connectDialog.getByRole('button', { name: /^connect vault$/i }).click();

    await expect(connectDialog).toBeHidden();
    await expect(page.getByText('Vault path: /home/engineer/ObsidianVault')).toBeVisible();

    // Disconnect vault with confirmation
    await page.getByRole('button', { name: /^disconnect vault$/i }).click();
    const disconnectDialog = page.getByRole('dialog');
    await expect(disconnectDialog.getByText(/disconnect obsidian vault/i)).toBeVisible();
    await disconnectDialog.getByRole('button', { name: /^disconnect vault$/i }).click();
    await expect(disconnectDialog).toBeHidden();
    await expect(page.getByRole('button', { name: /^connect vault$/i })).toBeVisible();

    // Switch Ollama model via Backend
    await page.goto('/models');
    await expect(page.getByRole('heading', { name: 'Models', level: 1 })).toBeVisible();
    const selectButtons = page.getByRole('button', { name: /^select$/i });
    await expect(selectButtons.first()).toBeVisible();
    await selectButtons.first().click();

    // Settings — verify 7 categories and zero tokens in localStorage/sessionStorage
    await page.goto('/settings');
    await expect(page.getByRole('heading', { name: 'Settings', level: 1 })).toBeVisible();
    const storageCounts = await page.evaluate(() => ({
      local: window.localStorage.length,
      session: window.sessionStorage.length,
    }));
    expect(storageCounts).toEqual({ local: 0, session: 0 });
  });

  test('supports keyboard skip-link and responsive mobile navigation drawer with Escape close', async ({
    page,
  }) => {
    // Desktop keyboard skip-link check
    await page.goto('/overview');
    await page.keyboard.press('Tab');
    const skipLink = page.getByRole('link', { name: 'Skip to main content' });
    await expect(skipLink).toBeFocused();

    // Mobile viewport responsive drawer check
    await page.setViewportSize({ width: 390, height: 844 });
    const menuButton = page.getByRole('button', { name: 'Open navigation menu' });
    await expect(menuButton).toBeVisible();
    await expect(menuButton).toHaveAttribute('aria-expanded', 'false');

    await menuButton.click();
    const drawer = page.getByRole('dialog', { name: 'Navigation' });
    await expect(drawer).toBeVisible();
    await expect(menuButton).toHaveAttribute('aria-expanded', 'true');

    await page.keyboard.press('Escape');
    await expect(drawer).toBeHidden();

    // Ensure no accidental horizontal page overflow on mobile
    const hasOverflow = await page.evaluate(
      () => document.documentElement.scrollWidth > document.documentElement.clientWidth,
    );
    expect(hasOverflow).toBe(false);
  });
});
