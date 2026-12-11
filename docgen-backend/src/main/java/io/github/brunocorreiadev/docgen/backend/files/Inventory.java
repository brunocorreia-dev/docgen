package io.github.brunocorreiadev.docgen.backend.files;

import java.util.List;

/**
 * What the guardian found in a repository, sorted by path.
 *
 * @param files regular files that may be read
 * @param excluded paths left out, with the reason
 * @param truncated whether a limit stopped the walk before the end
 */
public record Inventory(
    List<InventoryEntry> files, List<ExcludedEntry> excluded, boolean truncated) {

  public Inventory {
    files = List.copyOf(files);
    excluded = List.copyOf(excluded);
  }
}
