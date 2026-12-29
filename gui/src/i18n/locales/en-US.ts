export const enUS = {
  // Navigation & Groups
  'nav.group.Workspace': 'Workspace',
  'nav.group.Engineering': 'Engineering',
  'nav.group.Knowledge': 'Knowledge',
  'nav.group.System': 'System',
  'nav.overview': 'Overview',
  'nav.projects': 'Projects',
  'nav.tasks': 'Tasks',
  'nav.approvals': 'Approvals',
  'nav.executions': 'Executions',
  'nav.agents': 'Agents',
  'nav.reviews': 'Reviews',
  'nav.architecture': 'Architecture',
  'nav.documentation': 'Documentation',
  'nav.memory': 'Memory',
  'nav.models': 'Models',
  'nav.diagnostics': 'Diagnostics',
  'nav.settings': 'Settings',

  // Common actions & labels
  'common.refresh': 'Refresh',
  'common.retry': 'Retry',
  'common.reconnect': 'Reconnect',
  'common.cancel': 'Cancel',
  'common.confirm': 'Confirm',
  'common.save': 'Save Changes',
  'common.saving': 'Saving…',
  'common.close': 'Close',
  'common.search': 'Search',
  'common.clear': 'Clear',
  'common.reset': 'Reset',
  'common.copy': 'Copy',
  'common.copied': 'Copied',
  'common.loading': 'Loading…',
  'common.back': 'Back',
  'common.next': 'Next',
  'common.previous': 'Previous',
  'common.finish': 'Finish',
  'common.skip': 'Skip for now',
  'common.allProjects': 'All workspace projects',
  'common.scopeAll': 'scope: all projects',
  'common.projectPrefix': 'project: {name}',
  'common.available': 'Available',
  'common.degraded': 'Degraded',
  'common.unavailable': 'Unavailable',
  'common.unknown': 'Unknown',
  'common.notConfigured': 'Not configured',
  'common.checking': 'Checking',
  'common.expandDetails': 'Technical details',
  'common.hideDetails': 'Hide technical details',
  'common.errorCode': 'Code',
  'common.traceId': 'Trace ID',
  'common.timestamp': 'Time',
  'common.nextAction': 'Recommended action',
  'common.exportMarkdown': 'Export Markdown',
  'common.exportJson': 'Export JSON',
  'common.copySummary': 'Copy sanitized summary',
  'common.openGuide': 'Open guide',

  // Shell & Chrome
  'shell.brandSubtitle': 'local console',
  'shell.currentProject': 'Current Project',
  'shell.mainNav': 'Main navigation',
  'shell.openNav': 'Open navigation menu',
  'shell.closeNav': 'Close navigation menu',
  'shell.skipToMain': 'Skip to main content',
  'shell.cliFirstFooter': 'CLI-first · Local-only',
  'shell.collapseSidebar': 'Collapse sidebar',
  'shell.expandSidebar': 'Expand sidebar',
  'shell.commandPaletteTrigger': 'Search or jump…',
  'shell.commandPaletteAria': 'Open Command Palette (Ctrl+K)',
  'shell.notificationsAria': 'Open session notifications',
  'shell.diagnosticsAria': 'Open environment diagnostics',
  'shell.onboardingAria': 'Open first-run guide',
  'shell.themeAria': 'Switch theme ({current})',
  'shell.languageAria': 'Switch language ({current})',
  'shell.endSession': 'End session',
  'shell.endSessionTitle': 'End local GUI session?',
  'shell.endSessionDesc':
    'This clears your local session cookie (DELETE /api/v1/session). You will need to run `docgen ui` again to open a new authenticated session.',
  'shell.endSessionConfirm': 'End Session',
  'shell.sessionExchanging': 'Establishing local DocGen session…',
  'shell.sessionRejectedTitle': 'Launch Code Rejected or Expired',
  'shell.sessionRejectedDesc':
    'Could not establish a local DocGen session from the launch code.',
  'shell.sessionEndedTitle': 'Local Session Ended',
  'shell.sessionEndedDesc':
    'You ended this local GUI session. Run docgen ui in your terminal whenever you want to open a new session.',
  'shell.backendPrefix': 'Backend:',
  'shell.backendSessionClosed': 'session closed',
  'shell.backendUnavailable': 'unavailable',
  'shell.backendDemo': 'demo fixtures',
  'shell.backendChecking': 'checking',
  'shell.sseConnected': 'SSE: connected',
  'shell.sseConnecting': 'SSE: connecting',
  'shell.sseReconnecting': 'SSE: reconnecting (#{attempt})',
  'shell.sseDemoStatic': 'SSE: static demo',
  'shell.sseUnavailable': 'SSE: unavailable',
  'shell.sseDisconnected': 'SSE: disconnected',
  'shell.sseIdle': 'SSE: idle',
  'shell.offlineBanner':
    'Browser is offline. Local requests will resume once connectivity is restored.',
  'shell.demoBannerTitle': 'Demo Mode',
  'shell.demoBannerBody':
    'Showing development fixtures while docs/api/openapi.yaml endpoints are pending. Realtime agent activity is not simulated.',

  // Preferences
  'theme.label': 'Theme',
  'theme.dark': 'Dark',
  'theme.light': 'Light',
  'theme.system': 'System',
  'locale.label': 'Language',
  'locale.pt-BR': 'Português (BR)',
  'locale.en-US': 'English (US)',
  'density.label': 'Visual density',
  'density.comfortable': 'Comfortable',
  'density.compact': 'Compact',

  // Friendly labels for official Task lifecycle states (API values remain unchanged)
  'taskState.CREATED': 'Created',
  'taskState.ANALYZING': 'Analyzing',
  'taskState.PLANNING': 'Planning',
  'taskState.WAITING_APPROVAL': 'Waiting Approval',
  'taskState.APPROVED': 'Approved',
  'taskState.EXECUTING': 'Executing',
  'taskState.VALIDATING': 'Validating',
  'taskState.REVIEWING': 'Reviewing',
  'taskState.COMPLETED': 'Completed',
  'taskState.FAILED': 'Failed',
  'taskState.CANCELLED': 'Cancelled',

  // Friendly labels for Execution statuses
  'executionStatus.PENDING': 'Pending',
  'executionStatus.RUNNING': 'Running',
  'executionStatus.COMPLETED': 'Completed',
  'executionStatus.FAILED': 'Failed',
  'executionStatus.CANCELLED': 'Cancelled',

  // Error recovery states
  'errors.unableToLoad': 'Unable to load data',
  'errors.unexpected': 'An unexpected error occurred while contacting the backend.',
  'errors.sessionRequiredTitle': 'Local Session Required',
  'errors.sessionRequiredBody':
    'Your local DocGen session cookie is missing, expired, or was closed. Re-open this interface from the terminal to issue a fresh single-use launch code.',
  'errors.sessionCookieNote':
    'Launch codes are single-use and expire after 60 seconds. Sessions are authenticated exclusively through HttpOnly cookies without storing tokens in browser storage.',
  'errors.checkSession': 'Check Session',
  'errors.backendUnavailableTitle': 'Local DocGen Backend Unavailable',
  'errors.backendUnavailableBody':
    'The web interface could not connect to the local DocGen API server. Start the DocGen backend daemon locally and retry.',
  'errors.backendUnavailableNote':
    'This interface does not simulate backend state in live mode. You can continue operating DocGen directly from the CLI while the local API is offline.',
  'errors.permissionDeniedTitle': 'Operation Not Permitted',
  'errors.permissionDeniedBody':
    'The DocGen backend rejected this action according to local workspace security policies.',
  'errors.hint.APPROVAL_OUTDATED':
    'The plan or change set was updated since you opened it. Review the latest version before approving.',
  'errors.hint.INVALID_STATE':
    'This resource changed state outside this view (for example, via the CLI). Reload to inspect the current state.',
  'errors.hint.RESUME_CONFLICT':
    'Repository files changed after the interruption. Restore the modified files, replan, or cancel this task.',
  'errors.hint.TASK_ACTIVE':
    'This project still has an active task. Cancel or wait for active tasks to finish before removing the registration.',
  'errors.hint.MODEL_NOT_CHOSEN':
    'No default model is configured and no model was provided. Specify a local model name and retry creating the task.',
  'errors.hint.REPOSITORY_UNAVAILABLE':
    'The project repository directory is currently unreachable on disk. Verify the local path and retry.',
  'errors.hint.NOTE_EXISTS':
    'A note with the same category, project, and title already exists. Open the existing note to update it.',
  'errors.hint.NOTE_CONFLICT':
    'The note body changed outside this editor (for example, in Obsidian or the CLI). Reload the latest version before saving again.',
  'errors.hint.NOTE_READ_ONLY':
    'This note lives in an unmanaged Obsidian folder outside DocGen/. Edit it directly in Obsidian.',
  'errors.hint.VAULT_NOT_CONNECTED':
    'No Obsidian vault is currently connected. Connect a vault before syncing.',
  'errors.hint.VAULT_UNAVAILABLE':
    'The connected Obsidian vault cannot be accessed right now. Search continues using the last scan until the vault returns.',
  'errors.hint.DEPENDENCY_UNAVAILABLE':
    'A local dependency (engine or Ollama) is currently unavailable. Check Diagnostics or Models.',
  'errors.hint.RATE_LIMITED':
    'Too many requests sent to the local server. Wait briefly before retrying.',
  'errors.hint.WRITE_NOT_ALLOWED':
    'Repository write permissions are disabled for this project by default. Enable writes explicitly only when ready to apply approved changes.',

  // Onboarding wizard (Pacote 04)
  'onboarding.title': 'Welcome to DocGen',
  'onboarding.subtitle': 'Guided first-run setup for your local engineering workspace',
  'onboarding.stepCounter': 'Step {current} of {total}',
  'onboarding.step1.title': 'Welcome',
  'onboarding.step1.heading': 'Local-first software engineering with explicit human control',
  'onboarding.step1.body':
    'DocGen runs locally on your machine to inspect repositories, map architecture, search code, persist engineering memory, and coordinate AI-assisted plans and supervised edits.',
  'onboarding.step1.localPoint':
    'Local processing: Java Backend owns authoritative state, H2 memory, and File Guardian redaction.',
  'onboarding.step1.approvalPoint':
    'Human approvals: every plan, file change, deletion, command, or correction requires your explicit decision.',
  'onboarding.step1.noAiPoint':
    'Works without AI: project registration, file inspection, deterministic architecture maps, code snippet search, and H2/Obsidian memory work even if Ollama is offline.',
  'onboarding.step2.title': 'Environment Check',
  'onboarding.step2.heading': 'Live status from local DocGen endpoints',
  'onboarding.step2.desc':
    'Reading GET /api/v1/system/status and GET /api/v1/system/version without inventing hardware or model capabilities.',
  'onboarding.step2.backend': 'Local Backend API',
  'onboarding.step2.database': 'Operational Database (H2)',
  'onboarding.step2.engine': 'Python Engine / AI Runtime',
  'onboarding.step2.provider': 'Local AI Provider',
  'onboarding.step2.memory': 'Persistent Memory',
  'onboarding.step2.version': 'Product & Contract Version',
  'onboarding.step3.title': 'First Project',
  'onboarding.step3.heading': 'Register or select your first local repository',
  'onboarding.step3.desc':
    'Browsers cannot browse arbitrary host directories natively. Paste the absolute local repository path below — repository writes remain disabled by default until you explicitly allow them.',
  'onboarding.step3.existingTitle': 'Registered projects detected ({count})',
  'onboarding.step3.selectExisting': 'Use as active project',
  'onboarding.step3.registerAnother': 'Register a local repository',
  'onboarding.step3.pathExamples':
    'Path examples — Windows: C:\\Users\\bruno\\projects\\my-repo · Linux: /home/bruno/projects/my-repo · macOS: /Users/bruno/projects/my-repo',
  'onboarding.step4.title': 'Explore Project',
  'onboarding.step4.heading': 'What you can do right away',
  'onboarding.step4.desc':
    'Use these entry points to inspect your repository safely in read-only mode before running any AI task.',
  'onboarding.step4.inspect': 'File Inspection (File Guardian)',
  'onboarding.step4.inspectDesc': 'See exactly which files are included, excluded, or redacted.',
  'onboarding.step4.architecture': 'Deterministic Architecture Map',
  'onboarding.step4.architectureDesc': 'Explore modules, dependencies, languages, and entry points.',
  'onboarding.step4.snippets': 'BM25 Code Search',
  'onboarding.step4.snippetsDesc': 'Search indexed code snippets safely without direct browser filesystem access.',
  'onboarding.step4.memory': 'Persistent Memory (H2 + optional Obsidian)',
  'onboarding.step4.memoryDesc': 'Record architectural decisions and project notes locally.',
  'onboarding.step5.title': 'Local AI (Ollama)',
  'onboarding.step5.heading': 'AI runtime status and non-AI fallback',
  'onboarding.step5.desc':
    'DocGen never connects directly from the browser to Ollama. The Java Backend and Python Engine mediate all inference locally.',
  'onboarding.step5.available':
    'AI provider is reported as available by the Backend. You can create tasks, request plans, and run AI architectural analyses.',
  'onboarding.step5.unavailable':
    'AI provider is currently unavailable or not configured. Start Ollama locally (for example `ollama serve`) and ensure a model is pulled, then click Re-check. You can continue using all non-AI features right now.',
  'onboarding.step5.needsAiList':
    'Requires local model: Task planning, supervised code edits, AI architectural analysis, and Reviewer findings.',
  'onboarding.step5.noAiList':
    'Available without model: Projects, File Guardian inspection, deterministic architecture & dependencies, code search, H2 memory, Obsidian sync, and diagnostics.',
  'onboarding.step6.title': 'Ready',
  'onboarding.step6.heading': 'Your workspace is ready',
  'onboarding.step6.desc':
    'You can reopen this first-run guide anytime from Settings, Documentation, or the Command Palette (Ctrl+K).',
  'onboarding.step6.openDashboard': 'Go to Overview',
  'onboarding.step6.openDocs': 'Open Help & Guides',
  'onboarding.step6.openDiagnostics': 'Open Diagnostics',
  'onboarding.bannerTitle': 'First time using DocGen?',
  'onboarding.bannerDesc':
    'No projects are registered yet. Launch the guided setup to verify your environment and link your first local repository safely.',
  'onboarding.bannerAction': 'Start First-Run Guide',

  // Diagnostics Center (Pacote 06)
  'diagnostics.title': 'Environment Diagnostics',
  'diagnostics.subtitle':
    'Real-time verification of local DocGen components using public OpenAPI 0.7.0-draft endpoints.',
  'diagnostics.recheck': 'Check Again',
  'diagnostics.privacyNotice':
    'Sanitized local report only: exports exclude tokens, cookies, credentials, full private filesystem paths, source code, prompts, diffs, logs, and memory contents. Nothing is sent externally.',
  'diagnostics.componentsTitle': 'Monitored Components',
  'diagnostics.componentsSubtitle': 'Missing fields are reported as Unknown — never assumed healthy',
  'diagnostics.recoveryTitle': 'Detected Issues & Recovery Guidance',
  'diagnostics.allHealthy': 'All reported components are healthy in the current check.',
  'diagnostics.reportTitle': 'Sanitized Diagnostic Report',
  'diagnostics.reportSubtitle': 'Explicit user-triggered export (local download or clipboard)',
  'diagnostics.contractNote':
    'Dedicated CLI doctor endpoints are not assumed until published in docs/api/openapi.yaml; this view relies strictly on GET /api/v1/system/status, GET /api/v1/system/version, GET /api/v1/memory, and browser SSE state.',

  // Approvals Center (Pacote 09)
  'approvals.title': 'Human Approvals Center',
  'approvals.subtitle':
    'Centralized queue of decisions requiring your explicit review across tasks and memory proposals.',
  'approvals.guarantee':
    'Every approval is individual and explicit. Batch approval, silent approval, and keyboard-shortcut auto-approval are disabled by design.',
  'approvals.scopeNotice':
    'Derived from public GET /api/v1/tasks (status=WAITING_APPROVAL) and GET /api/v1/memory/notes (state=PROPOSED). Counts reflect loaded items within API page limits.',
  'approvals.tasksTab': 'Task Decisions',
  'approvals.memoryTab': 'Memory Proposals',
  'approvals.emptyTasks': 'No tasks are currently waiting for your approval.',
  'approvals.emptyMemory': 'No agent memory proposals are pending review.',
  'approvals.reviewAndDecide': 'Review & Decide',
  'approvals.openMemoryProposal': 'Inspect Proposal in Memory',

  // Diff Viewer (Pacote 10)
  'diff.unified': 'Unified',
  'diff.sideBySide': 'Side-by-side',
  'diff.expandAll': 'Expand all',
  'diff.collapseAll': 'Collapse all',
  'diff.collapse': 'Collapse',
  'diff.expand': 'Expand',
  'diff.oldLine': 'Old',
  'diff.newLine': 'New',
  'diff.truncatedNotice': 'Diff output may be truncated by backend limits — inspect carefully.',
  'diff.emptyFile':
    'No textual diff lines returned for this empty file (0 lines added, 0 lines removed).',
  'diff.untrustedNotice':
    'Rendered strictly as untrusted plain text (D-13) — never stored in browser storage or logs.',
  'diff.jumpToFile': 'Files in this change set',
  'diff.linesCount': '{count} line(s)',

  // Command Palette (Pacote 18)
  'palette.placeholder': 'Type a page, project, task, or action…',
  'palette.ariaLabel': 'Command Palette',
  'palette.empty': 'No matching commands, pages, projects, or tasks.',
  'palette.group.navigation': 'Navigation',
  'palette.group.projects': 'Projects',
  'palette.group.tasks': 'Tasks',
  'palette.group.actions': 'Workspace Actions',
  'palette.action.toggleTheme': 'Cycle theme (Dark / Light / System)',
  'palette.action.toggleLocale': 'Switch language (Português / English)',
  'palette.action.newProject': 'Register new local project',
  'palette.action.newTask': 'Create new engineering task',
  'palette.action.openOnboarding': 'Open First-Run Guide',
  'palette.action.openDiagnostics': 'Open Environment Diagnostics',
  'palette.action.openApprovals': 'Open Human Approvals Center',
  'palette.action.openHelp': 'Open Documentation & Help Center',
  'palette.footerHint': '↑↓ Navigate · Enter Open · Esc Close · Safety: approvals & deletions require explicit confirmation',

  // Notifications Center (Pacote 19)
  'notifications.title': 'Session Activity & Notifications',
  'notifications.sessionOnlyNote':
    'Local to this browser session only. Marking items read or clearing them never resolves backend tasks or approvals.',
  'notifications.markAllRead': 'Mark all read',
  'notifications.clearAll': 'Clear session list',
  'notifications.empty': 'No session notifications yet. Live SSE events and pending approvals will appear here.',
  'notifications.openItem': 'Open',

  // Overview / Dashboard (Pacote 05)
  'overview.title': 'Overview',
  'overview.quickActions': 'Quick Actions',
  'overview.continueWorking': 'Continue Working',
  'overview.scopePageNote': 'Counts reflect items returned in the current workspace overview snapshot.',
  'overview.addProject': 'Register Project',
  'overview.newTask': 'New Task',
  'overview.viewApprovals': 'Review Approvals',
  'overview.exploreArch': 'Explore Architecture',
  'overview.searchCode': 'Search Code',
  'overview.openMemory': 'Open Memory',
  'overview.runDiagnostics': 'Run Diagnostics',

  // Projects (Pacote 07)
  'projects.sortLabel': 'Sort by',
  'projects.sortName': 'Name (A–Z)',
  'projects.sortUpdated': 'Recently updated',
  'projects.sortStatus': 'Availability',
  'projects.viewTable': 'List',
  'projects.viewCards': 'Cards',
  'projects.pinned': 'Pinned',
  'projects.pin': 'Pin project',
  'projects.unpin': 'Unpin project',
  'projects.filterAll': 'All statuses',
  'projects.filterAvailable': 'Available only',
  'projects.filterIssues': 'Unavailable / Issues',

  // Tasks (Pacote 08)
  'tasks.quickTemplates': 'Editable prompt suggestions (never auto-submitted)',
  'tasks.timelineTitle': 'Chronological Timeline',
  'tasks.timelineSubtitle': 'Official recorded timestamps and sequences only',
  'tasks.filterNeedsApproval': 'Needs approval',
  'tasks.filterFailed': 'Failed / Interrupted',

  // Executions (Pacote 11)
  'executions.autoScroll': 'Auto-scroll',
  'executions.lineWrap': 'Wrap lines',
  'executions.jumpToBottom': 'Jump to latest',
  'executions.staleWarning':
    'Live SSE updates are currently interrupted. Displayed execution state or logs may be stale until reconnected or refreshed.',

  // Agents (Pacote 12)
  'agents.deterministicBadge': 'Deterministic (Java)',
  'agents.inferenceBadge': 'LLM Inference',
  'agents.approvalBadge': 'Human Approval Gate',
  'agents.lifecycleTitle': 'DocGen Supervised Engineering Flow (Explanatory)',
  'agents.lifecycleSubtitle':
    'Reference lifecycle overview — not a live trace of a specific task.',

  // Architecture (Pacote 14)
  'architecture.deterministicBadge': 'Deterministic Map (File Guardian)',
  'architecture.aiBadge': 'AI Architectural Analysis',
  'architecture.graphTitle': 'Interactive Module Dependency Graph',
  'architecture.graphSubtitle': 'Derived strictly from verified Backend component edges',
  'architecture.graphReset': 'Show all edges',

  // Documentation & Help (Pacote 16)
  'docs.tabHelp': 'DocGen Help & Guides',
  'docs.tabProject': 'Project Documentation',
  'docs.futureNoticeTitle': 'Project documentation endpoint awaiting Backend phase B8',
  'docs.futureNoticeBody':
    'The connected OpenAPI 0.7.0-draft server does not expose GET /api/v1/documents yet. Use the built-in DocGen Help & Guides tab right away, or inspect repository files via Architecture and Code Search.',

  // Models & Settings (Pacote 17)
  'models.b8NoticeTitle': 'Detailed model management awaits Backend phase B8.3',
  'models.b8NoticeBody':
    'The connected OpenAPI 0.7.0-draft server reports runtime provider health via GET /api/v1/system/status, while GET /api/v1/models/providers ships in B8.3. Below is the live provider summary reported by the Backend without accessing Ollama directly.',
  'settings.localSectionTitle': 'Local Interface Preferences',
  'settings.localSectionSubtitle':
    'Stored locally in this browser (visual settings only — zero secrets, paths, or backend config).',
  'settings.backendSectionTitle': 'Backend Product Settings',
  'settings.backendSectionSubtitle':
    'Authoritative DocGen configuration managed by the Java Backend (B8.3).',
  'settings.backendPendingTitle': 'Backend settings endpoint awaiting phase B8.3',
  'settings.backendPendingBody':
    'GET /api/v1/settings is not published in OpenAPI 0.7.0-draft yet. Local interface preferences above take effect immediately; backend product settings (default model, engine timeouts, data directory, authorized commands) remain managed via CLI.',
  'settings.resetLocal': 'Reset Local Preferences',
  'settings.resetLocalDone': 'Local interface preferences restored to defaults.',
  'settings.reopenOnboarding': 'Reopen First-Run Guide',
  'settings.logAutoScroll': 'Auto-scroll execution logs',
  'settings.logLineWrap': 'Wrap long log lines',
  'settings.sidebarCollapsed': 'Start with compact sidebar on desktop',
} as const;

export type TranslationKey = keyof typeof enUS;
