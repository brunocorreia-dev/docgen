// @vitest-environment node
import { mkdtempSync, rmSync, symlinkSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import {
  readServerDiscovery,
  resolveDefaultDataDir,
  resolveDiscoveryFilePath,
} from './serverDiscovery';

const VALID_TOKEN = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef0123456789_-';

describe('serverDiscovery (provisional Vite dev proxy auth — frontend-integration.md §2.1)', () => {
  const tempDirs: string[] = [];

  function makeTempDir(): string {
    const dir = mkdtempSync(join(tmpdir(), 'docgen-discovery-test-'));
    tempDirs.push(dir);
    return dir;
  }

  afterEach(() => {
    for (const dir of tempDirs.splice(0)) {
      rmSync(dir, { recursive: true, force: true });
    }
  });

  it('resolves cross-platform default data directories and DOCGEN_DATA_DIR override', () => {
    expect(resolveDefaultDataDir({}, 'linux', '/home/ana')).toBe('/home/ana/.local/share/docgen');
    expect(resolveDefaultDataDir({ XDG_DATA_HOME: '/data/xdg' }, 'linux', '/home/ana')).toBe(
      '/data/xdg/docgen',
    );
    expect(resolveDefaultDataDir({}, 'darwin', '/Users/ana')).toBe(
      '/Users/ana/Library/Application Support/DocGen',
    );
    expect(resolveDefaultDataDir({ LOCALAPPDATA: 'C:\\Users\\ana\\AppData\\Local' }, 'win32', 'C:\\Users\\ana')).toBe(
      'C:\\Users\\ana\\AppData\\Local\\DocGen',
    );
    expect(resolveDiscoveryFilePath({ DOCGEN_DATA_DIR: '/tmp/custom-docgen' }, 'linux')).toBe(
      '/tmp/custom-docgen/runtime/server.json',
    );
    expect(resolveDiscoveryFilePath({ DOCGEN_DATA_DIR: 'C:\\Temp\\docgen' }, 'win32')).toBe(
      'C:\\Temp\\docgen\\runtime\\server.json',
    );
  });

  it('reads a valid runtime/server.json written by docgen serve', () => {
    const dir = makeTempDir();
    const file = join(dir, 'server.json');
    writeFileSync(
      file,
      JSON.stringify({
        format: 1,
        pid: 4242,
        host: '127.0.0.1',
        port: 7311,
        token: VALID_TOKEN,
        version: '0.2.0',
        contract: '0.2.0-draft',
        startedAt: '2026-12-21T04:00:00Z',
      }),
    );

    expect(readServerDiscovery(file)).toEqual({
      host: '127.0.0.1',
      port: 7311,
      baseUrl: 'http://127.0.0.1:7311',
      origin: 'http://127.0.0.1:7311',
      token: VALID_TOKEN,
      contract: '0.2.0-draft',
    });
  });

  it('rejects symlinks, oversized files, non-loopback hosts, and malformed tokens', () => {
    const dir = makeTempDir();
    const realFile = join(dir, 'real.json');
    writeFileSync(
      realFile,
      JSON.stringify({ format: 1, pid: 1, host: '127.0.0.1', port: 7311, token: VALID_TOKEN }),
    );
    const linkFile = join(dir, 'link.json');
    let symlinkCreated = false;
    try {
      symlinkSync(realFile, linkFile);
      symlinkCreated = true;
    } catch (error) {
      const code = (error as NodeJS.ErrnoException).code;
      if (process.platform !== 'win32' || code !== 'EPERM') {
        throw error;
      }
    }
    if (symlinkCreated) {
      expect(readServerDiscovery(linkFile)).toBeNull();
    }

    const nonLoopback = join(dir, 'remote.json');
    writeFileSync(
      nonLoopback,
      JSON.stringify({ format: 1, pid: 1, host: '192.168.1.50', port: 7311, token: VALID_TOKEN }),
    );
    expect(readServerDiscovery(nonLoopback)).toBeNull();

    const headerInjectionToken = join(dir, 'bad-token.json');
    writeFileSync(
      headerInjectionToken,
      JSON.stringify({
        format: 1,
        pid: 1,
        host: '127.0.0.1',
        port: 7311,
        token: `${VALID_TOKEN}\r\nX-Injected: evil`,
      }),
    );
    expect(readServerDiscovery(headerInjectionToken)).toBeNull();

    const oversized = join(dir, 'huge.json');
    writeFileSync(oversized, ' '.repeat(5000));
    expect(readServerDiscovery(oversized)).toBeNull();
  });
});
