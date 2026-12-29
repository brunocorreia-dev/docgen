# DocGen Web GUI — Known Limitations & Scope Boundaries

This document records honest technical limitations and backend phase dependencies as of Stage 12 (OpenAPI `0.7.0-draft`).

## 1. Backend Phase B8 / B8.3 Pending Endpoints

On current `0.7.0-draft` servers, the following endpoints are not yet published and return `404 NOT_FOUND`:
- `GET /api/v1/documents` and `GET /api/v1/documents/{docId}` (Project Documentation — planned for B8).
  - *Current GUI behavior:* Automatically opens the 14 built-in offline **DocGen Help & Guides** tab and displays a calm B8-pending notice on the Project Documentation tab.
- `GET /api/v1/models/providers` and `PATCH /api/v1/models/selection` (Detailed Model Management — planned for B8.3).
  - *Current GUI behavior:* Falls back to live provider health from `GET /api/v1/system/status` without fabricating model lists or connecting directly to Ollama.
- `GET /api/v1/settings` and `PATCH /api/v1/settings` (Backend Product Settings — planned for B8.3).
  - *Current GUI behavior:* Keeps all **Local Interface Preferences** (theme, language, density, sidebar, log toggles, onboarding, reset) fully functional while presenting a clear B8.3 pending disclosure for backend product settings.
- Dedicated CLI doctor diagnostic endpoint (not yet in OpenAPI).
  - *Current GUI behavior:* `/diagnostics` inspects strictly public `GET /api/v1/system/status`, `GET /api/v1/system/version`, `GET /api/v1/memory`, and SSE state; unreported components are explicitly shown as **Unknown**.

## 2. Browser Security & Platform Boundaries

- **No Native Host Directory Picker:** Standard browser sandboxes cannot read arbitrary absolute filesystem paths; users paste absolute repository paths during project registration (with Windows/Linux/macOS examples provided) and the Java Backend performs canonical validation.
- **No Direct Ollama or CLI Token Access:** The Web GUI never communicates directly with Ollama (`localhost:11434`) and never reads or requests the CLI bearer token (`runtime/server.json`). Policy edits requiring CLI privileges remain CLI-only.
- **Bounded Workspace Counts:** Overview snapshots and the Human Approvals Center display counts over loaded API pages rather than global unpaginated database aggregates; UI copy discloses this scope explicitly.

## 3. Validation Boundaries

- Automated CI (`.github/workflows/frontend.yml`) validates unit, component, OpenAPI contract, Zod 4 migration, bundle isolation, and Playwright E2E tests against deterministic mocks and the audited production bundle without requiring Ollama or real LLM inference.
- End-to-end validation with real local LLM models (Ollama) depends on the user's local machine runtime and is outside CI scope.
