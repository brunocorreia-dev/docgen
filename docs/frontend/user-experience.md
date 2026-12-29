# DocGen Web GUI — Daily Workspace & User Experience Guide

Stage 12 elevates the DocGen Web GUI into a cohesive daily engineering workspace while preserving strict local-first privacy and explicit human control.

## Themes, Language, and Visual Density

- **Themes (`Dark` / `Light` / `System`):** High-contrast WCAG-AA token palettes applied before first paint via `index.html` to eliminate theme flicker on reload.
- **Localization (`pt-BR` and `en-US`):** Complete typed bilingual dictionaries (`100%` key parity enforced by automated tests) with automatic browser language detection (`pt*` → `pt-BR`, otherwise `en-US`), instant topbar toggle (`PT` / `EN`), and `Intl`-based dates, numbers, and byte sizes. Official Backend enum states (`WAITING_APPROVAL`, `EXECUTING`, etc.) remain preserved on the wire and in `data-task-status` attributes while presenting natural Portuguese labels in `pt-BR`.
- **Visual Density & Collapsible Sidebar:** Switch between `Comfortable` and `Compact` density in Settings and toggle the desktop sidebar (`Ctrl+B` / `Cmd+B`).
- **Allowlisted Local Persistence:** Only visual preferences and opaque pinned/recent project IDs are saved under `docgen.ui.preferences.v1` — zero credentials, tokens, paths, diffs, prompts, logs, or note contents.

## Daily Productivity Workflows

- **Operational Dashboard (`/overview`):** Quick Actions bar, **Continue Working** cards (pending approvals and recent projects), honest SSE/Ollama degradation callouts, and explicit scope disclosure.
- **Human Approvals Center (`/approvals`):** Aggregates tasks in `WAITING_APPROVAL` and memory notes in `PROPOSED` using public endpoints. Strictly enforces individual review — no batch approvals or keyboard auto-approvals.
- **Dual-Mode Secure Diff Viewer:** Embedded in Pending Approvals and Operations History with **Unified** and **Side-by-Side** modes, real `@@` hunk line numbers, quick file navigation chips, and collapse/expand controls. Strictly escaped plain text per D-13.
- **Task Templates & Chronological Timeline:** Six editable prompt suggestions in **New Task** (never auto-submitted) plus a collapsible timeline of official Backend timestamps on **Task Detail**.
- **Execution Log Controls:** Persistent `Auto-scroll` and `Wrap lines` toggles, `Jump to latest`, and a stale-data warning whenever SSE disconnects.
- **Interactive Module Dependency Graph (`/architecture`):** Lightweight SVG directed graph built strictly from verified Backend edges, capped for large monorepos with keyboard module selection.
- **Command Palette (`Ctrl+K` / `Cmd+K`):** Keyboard-first search across routes, loaded projects, loaded tasks, and safe UI actions (never shell execution, approvals, or deletions).
- **Session Activity & Notifications:** In-memory, deduplicated SSE and pending-approval inbox cleared on session end, with an explicit reminder that local dismissal never resolves Backend decisions.
- **Environment Diagnostics Center (`/diagnostics`):** Live health verification with sanitized Markdown/JSON export redacting private paths and credential-like strings.
- **Offline Help Center (`/documentation`):** 14 built-in bilingual engineering guides rendered via `SafeMarkdown` with zero external requests.
