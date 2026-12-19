/**
 * Local GUI session launch-code helpers implementing docs/api/frontend-integration.md §1:
 * 1. `docgen ui` opens `http://127.0.0.1:<port>/#code=<one-time-code>`.
 * 2. The GUI extracts the code from `location.hash`, strips it immediately via
 *    `history.replaceState` so it never stays in browser history or address bar,
 *    and exchanges it via `POST /api/v1/session` for an `HttpOnly; SameSite=Strict` cookie.
 * 3. No session token is ever read from or written to `localStorage`, `sessionStorage`, or globals.
 */

export function extractLaunchCodeFromHash(hash: string): string | null {
  const cleaned = hash.startsWith('#') ? hash.slice(1) : hash;
  if (!cleaned) return null;

  const params = new URLSearchParams(cleaned);
  const code = params.get('code')?.trim() ?? '';
  return code.length > 0 ? code : null;
}

export function stripLaunchCodeFromLocation(win: Window | undefined = typeof window !== 'undefined' ? window : undefined): void {
  if (!win || !win.location || !win.history) return;
  const rawHash = win.location.hash;
  if (!rawHash) return;

  const cleaned = rawHash.startsWith('#') ? rawHash.slice(1) : rawHash;
  const params = new URLSearchParams(cleaned);
  if (!params.has('code')) return;

  params.delete('code');
  const remainingHash = params.toString();
  const nextUrl = `${win.location.pathname}${win.location.search}${remainingHash ? `#${remainingHash}` : ''}`;
  win.history.replaceState(null, '', nextUrl);
}
