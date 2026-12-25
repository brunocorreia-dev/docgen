import type { ExecutionLogEntry } from '@/types/domain';

/**
 * Pure reconciliation helpers for execution log lines (P2-02).
 *
 * Authoritative identity inside an execution is the persisted `sequence` integer returned by
 * `GET /api/v1/executions/{executionId}/log`. SSE `execution.log` frames omit `sequence` and carry
 * an event-stream `event.id`, so SSE is used strictly as a coalesced trigger to pull authoritative
 * persisted lines via REST.
 *
 * Invariants:
 * - Persisted entries are deduplicated strictly by `sequence` and ordered ascending by `sequence`.
 * - Legitimate repeated messages with distinct `sequence` numbers are ALWAYS preserved.
 * - Message text, level, and timestamp are NEVER used as deduplication keys.
 */
export function mergePersistedExecutionLogs(
  existing: readonly ExecutionLogEntry[],
  incoming: readonly ExecutionLogEntry[],
): ExecutionLogEntry[] {
  const bySequence = new Map<number, ExecutionLogEntry>();
  const unsequencedById = new Map<string, ExecutionLogEntry>();

  const ingest = (list: readonly ExecutionLogEntry[]) => {
    for (const entry of list) {
      if (typeof entry.sequence === 'number' && Number.isInteger(entry.sequence) && entry.sequence >= 1) {
        bySequence.set(entry.sequence, {
          ...entry,
          id: `seq-${entry.sequence}`,
        });
      } else if (!unsequencedById.has(entry.id)) {
        unsequencedById.set(entry.id, entry);
      }
    }
  };

  ingest(existing);
  ingest(incoming);

  const sequenced = Array.from(bySequence.values()).sort(
    (a, b) => (a.sequence ?? 0) - (b.sequence ?? 0),
  );

  // If authoritative sequenced lines exist, do not mix synthetic/unsequenced entries ahead of them
  // unless they are static demo entries without any sequence numbers at all.
  if (sequenced.length > 0 && unsequencedById.size === 0) {
    return sequenced;
  }
  return [...unsequencedById.values(), ...sequenced];
}

export function getMaxLogSequence(entries: readonly ExecutionLogEntry[]): number {
  let maxSeq = 0;
  for (const entry of entries) {
    if (typeof entry.sequence === 'number' && entry.sequence > maxSeq) {
      maxSeq = entry.sequence;
    }
  }
  return maxSeq;
}
