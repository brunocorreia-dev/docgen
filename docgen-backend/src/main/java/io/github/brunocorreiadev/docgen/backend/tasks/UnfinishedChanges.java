package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.Map;
import java.util.UUID;

/**
 * What an approved change set was writing when DocGen stopped.
 *
 * <p>A resume refuses to go on when a file is not as the last checkpoint left it (D-42). A file
 * DocGen itself was writing at that moment is no conflict, and only the package that writes knows
 * it. That package depends on this one, so it implements this port.
 */
public interface UnfinishedChanges {

  /**
   * Path → SHA-256 the file has if it had already been written, null if it had been deleted. Empty
   * when nothing was being written.
   */
  Map<String, String> of(UUID taskId);
}
