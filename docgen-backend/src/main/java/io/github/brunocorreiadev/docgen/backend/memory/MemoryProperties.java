package io.github.brunocorreiadev.docgen.backend.memory;

import java.time.Duration;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Memory settings ({@code docgen.memory.*}).
 *
 * @param automaticCategories categories an agent or the task flow may write without the user's
 *     approval (D-45). By default only {@code SESSION}: a session report records what happened, it
 *     does not teach the agents anything new.
 * @param maxFileBytes largest Markdown file read from the vault; a larger one is skipped and
 *     counted
 * @param maxFiles most files read in one scan, so that a vault pointed at a huge folder cannot
 *     exhaust memory or time
 * @param syncAfter how old the last scan of the vault may be before a search, a list or the status
 *     scans it again; edits made in Obsidian show up within this time without an explicit sync
 */
@ConfigurationProperties("docgen.memory")
public record MemoryProperties(
    @DefaultValue("SESSION") Set<MemoryCategory> automaticCategories,
    @DefaultValue("524288") int maxFileBytes,
    @DefaultValue("20000") int maxFiles,
    @DefaultValue("10s") Duration syncAfter) {

  public MemoryProperties {
    automaticCategories =
        automaticCategories.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(automaticCategories));
    if (maxFileBytes < 1024 || maxFileBytes > 16 * 1024 * 1024) {
      throw new IllegalArgumentException("docgen.memory.max-file-bytes must be 1 KiB to 16 MiB");
    }
    if (maxFiles < 1 || maxFiles > 1_000_000) {
      throw new IllegalArgumentException("docgen.memory.max-files must be 1 to 1000000");
    }
    if (syncAfter.isNegative()) {
      throw new IllegalArgumentException("docgen.memory.sync-after must not be negative");
    }
  }
}
