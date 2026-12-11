package io.github.brunocorreiadev.docgen.backend.files;

/**
 * A regular file the guardian allows to be read.
 *
 * @param path relative to the project root, with {@code /} as separator
 * @param size bytes on disk when the inventory was taken
 */
public record InventoryEntry(String path, long size) {}
