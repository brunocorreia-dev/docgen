import { describe, expect, it } from 'vitest';
import type { ExecutionLogEntry } from '@/types/domain';
import { getMaxLogSequence, mergePersistedExecutionLogs } from './executionLogModel';

function makeLine(sequence: number, message: string, level: ExecutionLogEntry['level'] = 'INFO'): ExecutionLogEntry {
  return {
    id: `seq-${sequence}`,
    sequence,
    timestamp: '2026-12-24T12:00:00Z',
    level,
    source: 'Execution',
    message,
  };
}

describe('executionLogModel (P2-02 authoritative sequence reconciliation)', () => {
  it('deduplicates identical sequence numbers and normalizes id to seq-{sequence}', () => {
    const initial = [makeLine(1, 'starting')];
    const incoming = [
      { ...makeLine(1, 'starting'), id: 'alt-1' },
      makeLine(2, 'running step 1'),
    ];

    const merged = mergePersistedExecutionLogs(initial, incoming);
    expect(merged).toHaveLength(2);
    expect(merged.map((l) => [l.id, l.sequence, l.message])).toEqual([
      ['seq-1', 1, 'starting'],
      ['seq-2', 2, 'running step 1'],
    ]);
  });

  it('preserves legitimate repeated messages with identical text, level, and timestamp when sequences differ', () => {
    const line1 = makeLine(1, 'Retrying check...', 'WARN');
    const line2 = makeLine(2, 'Retrying check...', 'WARN');
    const line3 = makeLine(3, 'Retrying check...', 'WARN');

    const merged = mergePersistedExecutionLogs([line1], [line2, line3]);
    expect(merged).toHaveLength(3);
    expect(merged.map((l) => l.sequence)).toEqual([1, 2, 3]);
    expect(merged.map((l) => l.message)).toEqual([
      'Retrying check...',
      'Retrying check...',
      'Retrying check...',
    ]);
  });

  it('sorts out-of-order incoming pages strictly by ascending sequence', () => {
    const page2 = [makeLine(5, 'step 5'), makeLine(4, 'step 4')];
    const page1 = [makeLine(2, 'step 2'), makeLine(1, 'step 1'), makeLine(3, 'step 3')];

    const merged = mergePersistedExecutionLogs(page2, page1);
    expect(merged.map((l) => l.sequence)).toEqual([1, 2, 3, 4, 5]);
    expect(getMaxLogSequence(merged)).toBe(5);
  });
});
