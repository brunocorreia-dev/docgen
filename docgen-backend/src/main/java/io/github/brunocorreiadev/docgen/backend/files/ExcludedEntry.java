package io.github.brunocorreiadev.docgen.backend.files;

/**
 * A path the guardian left out, with the reason. Directories end with {@code /}; their contents are
 * not listed one by one.
 */
public record ExcludedEntry(String path, ExclusionReason reason) {}
