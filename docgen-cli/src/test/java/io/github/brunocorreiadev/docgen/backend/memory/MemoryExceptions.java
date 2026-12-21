package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.List;
import java.util.UUID;

/**
 * Test access to the package-private constructors: only the memory package throws MemoryException,
 * and the CLI tests need each reason without a database or a vault.
 */
public final class MemoryExceptions {

  private MemoryExceptions() {}

  public static MemoryException of(MemoryException.Reason reason, String detail) {
    return new MemoryException(reason, detail);
  }

  public static MemoryException exists(UUID existing) {
    return new MemoryException(MemoryException.Reason.NOTE_EXISTS, "exists", List.of(existing));
  }
}
