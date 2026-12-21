package io.github.brunocorreiadev.docgen.backend.memory;

import java.time.Instant;

/**
 * What a scan of the vault found.
 *
 * @param files Markdown files seen in {@code DocGen/} and the included folders
 * @param added notes new to the catalog
 * @param updated notes whose content or place changed
 * @param removed notes whose file is gone
 * @param skipped files not read: too large, not UTF-8, unreadable
 * @param truncated whether the scan stopped at {@code docgen.memory.max-files}
 */
public record SyncReport(
    int files,
    int added,
    int updated,
    int removed,
    int skipped,
    boolean truncated,
    Instant syncedAt) {}
