import { spawn } from 'node:child_process';
import { createRequire } from 'node:module';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const GUI_ROOT = resolve(dirname(fileURLToPath(import.meta.url)), '..');

/**
 * Resolves the local Vite CLI entry point and builds cross-platform spawn options
 * so `npm run dev:demo` works identically on Linux, macOS, and Windows (cmd/PowerShell)
 * without POSIX inline environment syntax or extra dependencies.
 */
export function buildDevDemoLaunchSpec(
  extraArgs = [],
  baseEnv = process.env,
  execPath = process.execPath,
) {
  const require = createRequire(import.meta.url);
  const vitePkgPath = require.resolve('vite/package.json', { paths: [GUI_ROOT] });
  const viteBinPath = resolve(dirname(vitePkgPath), 'bin', 'vite.js');

  return {
    command: execPath,
    args: [viteBinPath, ...extraArgs],
    cwd: GUI_ROOT,
    env: {
      ...baseEnv,
      VITE_DOCGEN_DATA_MODE: 'demo',
    },
  };
}

const invokedAsCli =
  process.argv[1] && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url));

if (invokedAsCli) {
  const spec = buildDevDemoLaunchSpec(process.argv.slice(2));
  const child = spawn(spec.command, spec.args, {
    cwd: spec.cwd,
    env: spec.env,
    stdio: 'inherit',
  });

  child.on('exit', (code, signal) => {
    if (signal) {
      process.kill(process.pid, signal);
      return;
    }
    process.exit(code ?? 0);
  });
}
