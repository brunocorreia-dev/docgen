# DocGen Frontend — B9 Release & Packaging Integration Manifest

This document specifies the exact contract between the DocGen Web GUI (`gui/`) and the Backend/Packaging pipeline (Phase B9) so the compiled frontend bundle can be served safely and deterministically by the Java Spring Boot local server (`docgen serve` / `docgen ui`).

## 1. Supported Build Environment

| Requirement | Supported Versions | Verification |
| --- | --- | --- |
| Node.js | `>= 22.0.0` (verified in CI on Node 22 LTS and Node 24) | `.github/workflows/frontend.yml` |
| Package Manager | `npm` with locked `gui/package-lock.json` | `npm ci` |
| Operating Systems | Linux, Windows, macOS | Cross-platform CI matrix |
| External Runtime Dependencies | None at runtime (fully local static assets) | Zero CDN/font/image fetches |

## 2. Reproducible Build & Audit Commands

Run from `gui/`:

```bash
npm ci
npm run lint
npm run typecheck
npm test
npm run build
npm run verify:bundle
npm run audit:deps
```

`npm run build` produces the audited static bundle in `gui/dist/` with:
- `PROD = true` enforced strictly at build time (zero demo fallback, zero dev proxy code, zero `serverDiscovery.ts`).
- `npm run verify:bundle` validates structural module provenance (Rollup graph) + textual inspection of every file in `gui/dist/` (confirming zero demo fixtures, zero source maps, zero embedded secrets or `Authorization` headers, zero private host paths).

## 3. Output Artifact Structure (`gui/dist/`)

```text
gui/dist/
├── index.html          # SPA entry point with zero-flash pre-paint theme/density inline script
└── assets/
    ├── index-<hash>.js             # Main shell & Overview chunk
    ├── index-<hash>.css            # Compiled Tailwind + Dark/Light token sheet
    ├── vendor-react-<hash>.js      # React 19 + Router
    ├── vendor-query-<hash>.js      # TanStack Query
    ├── vendor-validation-<hash>.js # Zod 4 (single deduped installation)
    └── <FeaturePage>-<hash>.js     # Lazy-loaded secondary feature chunks
```

## 4. HTTP Serving & Routing Requirements for Spring Boot (B9)

1. **Loopback-only binding:** Serve exclusively on `127.0.0.1` (never `0.0.0.0` by default).
2. **SPA Fallback Routing:**
   - All `/api/**` routes MUST resolve to REST/SSE controllers (never rewrite `/api/**` to `index.html`).
   - Static asset paths under `/assets/**` MUST return exact files or `404` when missing (never rewrite missing `.js`/`.css` to `index.html`).
   - All browser navigation routes (`/`, `/overview`, `/projects`, `/projects/:id`, `/tasks`, `/tasks/:id`, `/tasks/:taskId/reviews/:number`, `/approvals`, `/executions`, `/executions/:id`, `/agents`, `/reviews`, `/architecture`, `/documentation`, `/documentation/:id`, `/memory`, `/models`, `/diagnostics`, `/settings`) MUST serve `index.html` with `200 OK`.
3. **Cache-Control Policy:**
   - `index.html`: `Cache-Control: no-store` (or `no-cache, must-revalidate`) so upgrades always load the latest hashed asset manifest.
   - `/assets/*`: `Cache-Control: public, max-age=31536000, immutable` (content-hashed filenames).
4. **Same-Origin Session & SSE Rules:**
   - `docgen ui` launches `http://127.0.0.1:<port>/#code=<single-use-code>`.
   - The GUI immediately extracts `#code=...`, clears `window.location.hash` via `history.replaceState`, and posts `POST /api/v1/session` with `credentials: 'include'`.
   - The backend sets an `HttpOnly`, `SameSite=Strict` (or `Lax`) cookie (`docgen_session`) on loopback.
   - All REST calls and `EventSource('/api/v1/events')` rely solely on that cookie; the GUI NEVER requests, reads, or stores the CLI bearer token (`runtime/server.json`).
   - Logout calls `DELETE /api/v1/session`, closes SSE, clears TanStack Query cache, clears session notifications, and displays the local session-ended recovery screen.
5. **Content Security Policy & D-13:**
   - `index.html` includes a small deterministic pre-paint inline `<script>` to read `docgen.ui.preferences.v1` and apply `data-theme` / `data-density` before first paint (avoiding Dark/Light flash). If B9 enforces a strict script-src CSP without `'unsafe-inline'`, compute and allow the SHA-256 hash of that inline script block or inject a per-request nonce.
   - All Markdown, diffs, logs, and AI summaries are rendered strictly as escaped plain text / `SafeMarkdown` (zero `dangerouslySetInnerHTML`, zero remote image loads).

## 5. Backend Contract Compatibility

- **Active Contract:** OpenAPI `0.7.0-draft` (backward-compatible with `0.6.0-draft`).
- **Graceful Phase B8 / B8.3 Handling:** On `0.7.0-draft` servers where `/api/v1/documents`, `/api/v1/models/providers`, or `/api/v1/settings` return `404 NOT_FOUND`, the GUI automatically surfaces:
  - Offline 14-guide **DocGen Help & Guides** on `/documentation`,
  - Live `/api/v1/system/status` provider status summary on `/models`,
  - Fully functional **Local Interface Preferences** on `/settings` alongside a clear B8.3 pending disclosure.
