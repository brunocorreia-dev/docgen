# DocGen Web GUI — First-Run Experience Guide

This guide describes the onboarding journey introduced in Stage 12 for local daily use.

## Launching DocGen Locally

1. Start DocGen and open the authenticated browser console:
   ```bash
   docgen ui
   ```
2. The CLI opens `http://127.0.0.1:<port>/#code=<launchCode>`. The GUI exchanges the single-use code (valid 60s) for an `HttpOnly` cookie and immediately removes the code from the URL fragment.

## Guided 6-Step First-Run Wizard

When no projects are registered yet (and the backend is reachable), the Overview displays a non-blocking **First time using DocGen?** banner to launch the guided setup. The wizard never auto-opens when the backend is offline or unauthenticated, and can always be reopened from:
- The topbar sparkle icon (`Open first-run guide`),
- **Settings → Reopen First-Run Guide**,
- **Documentation → Reopen First-Run Guide**,
- **Command Palette (`Ctrl+K` / `Cmd+K`) → Open First-Run Guide**.

### Steps

1. **Welcome:** Explains local-first execution, explicit human approval gates, and features available without AI.
2. **Environment Check:** Queries `GET /api/v1/system/status`, `GET /api/v1/system/version`, and `GET /api/v1/memory`. Unreported components are labeled **Unknown** (never assumed healthy).
3. **First Project:** Lets you select an already registered repository or open **Register Local Project** with cross-platform absolute path examples (`C:\Users\...`, `/home/...`, `/Users/...`). Repository write permissions remain disabled by default.
4. **Explore Project:** Direct read-only shortcuts to File Guardian inspection, deterministic Architecture map, BM25 code snippet search, and Persistent Memory.
5. **Local AI (Ollama):** Shows real backend-reported provider availability without connecting from the browser to Ollama. Clearly explains how to start Ollama (`ollama serve`) while allowing full continuation without AI.
6. **Ready:** Marks onboarding complete in `docgen.ui.preferences.v1` and provides quick links to Overview, Help & Guides, and Diagnostics.
