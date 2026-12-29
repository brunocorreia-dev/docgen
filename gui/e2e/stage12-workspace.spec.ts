import { expect, test } from '@playwright/test';

const LIVE_ORIGIN = 'http://127.0.0.1:4175';

test.describe('Stage 12 — Daily Workspace, i18n, Theme, Onboarding, Command Palette & Visual Resilience (E01–E30)', () => {
  test('E01–E04: switches Dark/Light theme and pt-BR/en-US locale with reload persistence and strict allowlisted storage', async ({
    page,
  }) => {
    await page.goto('/overview');
    await expect(page.getByRole('heading', { name: 'Overview', level: 1 })).toBeVisible();

    // Switch language to pt-BR via topbar toggle
    await page.getByRole('button', { name: /Switch language/i }).click();
    await expect(page.locator('html')).toHaveAttribute('lang', 'pt-BR');
    await expect(page.getByRole('heading', { name: 'Visão Geral', level: 1 })).toBeVisible();

    // Switch theme to Light via Settings Local Interface Preferences
    await page.goto('/settings');
    await page.getByRole('button', { name: 'Claro', exact: true }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light');

    // Reload and verify theme & locale persisted with zero flash
    await page.reload();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light');
    await expect(page.locator('html')).toHaveAttribute('lang', 'pt-BR');

    // Verify localStorage contains ONLY the allowlisted visual preference key (zero secrets/paths)
    const storageAudit = await page.evaluate(() => {
      const keys = Object.keys(window.localStorage);
      const raw = window.localStorage.getItem('docgen.ui.preferences.v1') ?? '';
      return { keys, raw, sessionCount: window.sessionStorage.length };
    });
    expect(storageAudit.keys).toEqual(['docgen.ui.preferences.v1']);
    expect(storageAudit.sessionCount).toBe(0);
    expect(storageAudit.raw).not.toMatch(/token|cookie|password|Bearer|\/home\/|C:\\/i);

    // Reset local preferences cleanly (restores default en-US locale & clears localStorage)
    await page.getByRole('button', { name: /Restaurar Preferências Locais/i }).click();
    await expect(page.locator('html')).toHaveAttribute('lang', 'en-US');
    await expect(page.getByText(/Local interface preferences restored to defaults/i)).toBeVisible();
    const afterResetKeys = await page.evaluate(() => Object.keys(window.localStorage));
    expect(afterResetKeys).toEqual([]);
  });

  test('E05–E08: completes 6-step First-Run Onboarding Wizard and navigates via Command Palette (Ctrl+K)', async ({
    page,
  }) => {
    await page.goto('/overview');

    // Open First-Run Guide from topbar
    await page.getByRole('button', { name: /Open first-run guide/i }).click();
    const wizard = page.getByRole('dialog');
    await expect(wizard.getByText('Welcome to DocGen')).toBeVisible();
    await expect(wizard.getByText('Step 1 of 6')).toBeVisible();

    for (let step = 2; step <= 6; step += 1) {
      await wizard.getByRole('button', { name: /^Next$/i }).click();
      await expect(wizard.getByText(`Step ${step} of 6`)).toBeVisible();
    }
    await wizard.getByRole('button', { name: /^Finish$/i }).click();
    await expect(wizard).toBeHidden();

    // Open Command Palette via Ctrl+K and navigate to Diagnostics
    await page.keyboard.press('Control+k');
    const palette = page.getByRole('dialog', { name: 'Command Palette' });
    await expect(palette).toBeVisible();
    const combobox = palette.getByRole('combobox');
    await combobox.fill('Diagnostics');
    await page.keyboard.press('Enter');
    await expect(page).toHaveURL(/\/diagnostics$/);
    await expect(page.getByRole('heading', { name: 'Environment Diagnostics', level: 1 })).toBeVisible();
  });

  test('E09–E16: covers Approvals Center, Diagnostics, Architecture Graph, Task Templates/Timeline, Executions logs, and Help Center', async ({
    page,
  }) => {
    // Approvals Center — individual decisions only, zero batch approval
    await page.goto('/approvals');
    await expect(page.getByRole('heading', { name: 'Human Approvals Center', level: 1 })).toBeVisible();
    await expect(page.getByRole('button', { name: /approve all/i })).toHaveCount(0);
    await expect(page.getByRole('link', { name: /Review & Decide/i }).first()).toBeVisible();

    // Tasks — prompt suggestions fill textarea without auto-submitting
    await page.goto('/tasks');
    await page.getByRole('button', { name: /New Task/i }).click();
    const createDialog = page.getByRole('dialog');
    await createDialog.getByRole('button', { name: 'Add unit tests' }).click();
    await expect(createDialog.locator('#create-task-request')).toHaveValue(/unit tests/i);
    await createDialog.getByRole('button', { name: /^Cancel$/i }).click();

    // Task Detail — collapsible chronological timeline
    await page.goto('/tasks/TSK-042');
    const timelineBtn = page.getByRole('button', { name: /Show timeline/i });
    await expect(timelineBtn).toBeVisible();
    await timelineBtn.click();
    await expect(page.getByText('Task created', { exact: true })).toBeVisible();

    // Execution Detail — Auto-scroll and Wrap lines toggles
    await page.goto('/executions/EXE-109');
    await expect(page.getByRole('button', { name: /Auto-scroll/i })).toBeVisible();
    await page.getByRole('button', { name: /Wrap lines/i }).click();

    // Architecture — interactive SVG dependency graph
    await page.goto('/architecture');
    await expect(page.getByRole('img', { name: /Interactive Module Dependency Graph/i })).toBeVisible();

    // Diagnostics — sanitized preview & export controls
    await page.goto('/diagnostics');
    await expect(page.getByRole('button', { name: /Export Markdown/i })).toBeVisible();
    await expect(page.getByRole('button', { name: /Export JSON/i })).toBeVisible();

    // Documentation — switch to offline 14-guide Help Center with zero external requests
    const externalUrls: string[] = [];
    page.on('request', (req) => {
      const url = req.url();
      if (!url.startsWith('http://127.0.0.1:') && !url.startsWith('data:')) {
        externalUrls.push(url);
      }
    });
    await page.goto('/documentation');
    await page.getByRole('tab', { name: /DocGen Help & Guides/i }).click();
    await expect(page.getByRole('heading', { name: 'Getting Started with DocGen', level: 2 })).toBeVisible();
    expect(externalUrls).toEqual([]);
  });

  test('E17–E22: strict audited production bundle handles OpenAPI 0.7.0-draft B8.3 404s, offline Ollama, and zero demo fallback', async ({
    page,
  }) => {
    const projectId = 'p-stage12-live-01';

    await page.route('**/api/v1/system/status', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          overall: 'DEGRADED',
          components: [
            { name: 'database', state: 'UP', detail: 'H2 operational ready' },
            { name: 'modelProvider', state: 'DOWN', detail: 'Ollama offline at /home/bruno/ollama' },
            { name: 'memory', state: 'DISABLED', detail: 'H2 only' },
          ],
          projects: 0,
          activeTasks: 0,
          checkedAt: '2026-12-29T12:00:00Z',
        }),
      });
    });

    await page.route('**/api/v1/system/version', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          application: '0.1.0-SNAPSHOT',
          apiContract: '0.7.0-draft',
          engineContract: '1',
        }),
      });
    });

    await page.route('**/api/v1/projects*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ items: [], nextCursor: null }),
      });
    });

    await page.route('**/api/v1/tasks*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({ items: [], nextCursor: null }),
      });
    });

    await page.route('**/api/v1/agents*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify([]),
      });
    });

    await page.route('**/api/v1/memory*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'application/json',
        body: JSON.stringify({
          vault: null,
          notes: { active: 0, proposed: 0, internal: 0, vault: 0, folders: 0 },
        }),
      });
    });

    // B8 / B8.3 endpoints return 404 on 0.7.0-draft live servers
    for (const pattern of ['**/api/v1/documents*', '**/api/v1/models/providers*', '**/api/v1/settings*']) {
      await page.route(pattern, async (route) => {
        await route.fulfill({
          status: 404,
          contentType: 'application/problem+json',
          body: JSON.stringify({
            type: 'about:blank',
            title: 'Not Found',
            status: 404,
            code: 'NOT_FOUND',
            detail: 'Planned for phase B8.3',
          }),
        });
      });
    }

    await page.route('**/api/v1/events*', async (route) => {
      await route.fulfill({
        status: 200,
        contentType: 'text/event-stream',
        body: 'event: ping\ndata: {}\n\n',
      });
    });

    // Overview shows first-run onboarding prompt (0 projects) and offline Ollama alert, zero Demo Mode banner
    await page.goto(`${LIVE_ORIGIN}/overview`);
    await expect(page.getByRole('status', { name: 'Demonstration mode active' })).toHaveCount(0);
    await expect(page.getByText(/First time using DocGen/i)).toBeVisible();
    await expect(page.getByText(/AI Provider \(ollama\): UNAVAILABLE/i)).toBeVisible();

    // Diagnostics redacts /home/bruno/ollama and reports engine as Unknown (never assumed healthy)
    await page.goto(`${LIVE_ORIGIN}/diagnostics`);
    await expect(page.getByText('0.7.0-draft')).toBeVisible();
    await expect(page.locator('main')).not.toContainText('/home/bruno');
    await expect(page.locator('[data-diagnostic-component="engine"]')).toHaveAttribute(
      'data-diagnostic-status',
      'UNKNOWN',
    );

    // Documentation opens offline Help Center automatically on 404
    await page.goto(`${LIVE_ORIGIN}/documentation`);
    await expect(page.getByText(/Project documentation endpoint awaiting Backend phase B8/i)).toBeVisible();
    await expect(page.getByRole('heading', { name: 'Getting Started with DocGen', level: 2 })).toBeVisible();

    // Models shows honest /system/status fallback instead of red error wall
    await page.goto(`${LIVE_ORIGIN}/models`);
    await expect(page.getByText(/Detailed model management awaits Backend phase B8\.3/i)).toBeVisible();
    await expect(page.getByText('UNAVAILABLE')).toBeVisible();

    // Settings keeps Local Interface Preferences fully working when backend settings return 404
    await page.goto(`${LIVE_ORIGIN}/settings`);
    await expect(page.getByText(/Backend settings endpoint awaiting phase B8\.3/i)).toBeVisible();
    await page.getByRole('button', { name: 'Light', exact: true }).click();
    await expect(page.locator('html')).toHaveAttribute('data-theme', 'light');
    expect(projectId).toBeTruthy();
  });

  test('E23–E30: enforces zero horizontal overflow across 360px mobile, 768px tablet, and 1440px desktop viewports', async ({
    page,
  }) => {
    const viewports = [
      { width: 360, height: 800 },
      { width: 768, height: 1024 },
      { width: 1440, height: 900 },
    ];
    const routes = ['/overview', '/projects', '/approvals', '/diagnostics', '/settings', '/documentation'];

    for (const viewport of viewports) {
      await page.setViewportSize(viewport);
      for (const route of routes) {
        await page.goto(route);
        await expect(page.locator('main')).toBeVisible();
        const overflow = await page.evaluate(
          () => document.documentElement.scrollWidth > document.documentElement.clientWidth,
        );
        expect(overflow, `Unexpected horizontal overflow on ${route} at ${viewport.width}x${viewport.height}`).toBe(false);
      }
    }
  });
});
