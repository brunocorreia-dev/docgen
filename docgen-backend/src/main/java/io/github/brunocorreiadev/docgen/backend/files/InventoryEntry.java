package io.github.brunocorreiadev.docgen.backend.files;

/**
 * A regular file the guardian allows to be read.
 *
 * @param path relative to the project root, with {@code /} as separator
 * @param size bytes on disk when the inventory was taken
 * @param modifiedNanos last modification on disk, in nanoseconds since the epoch; with the size, it
 *     tells whether a file read before has changed (D-46)
 */
public record InventoryEntry(String path, long size, long modifiedNanos) {}
