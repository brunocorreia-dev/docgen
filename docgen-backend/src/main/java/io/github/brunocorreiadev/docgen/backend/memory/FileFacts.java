package io.github.brunocorreiadev.docgen.backend.memory;

import java.time.Instant;

/**
 * A file as it was when DocGen last read or wrote it: enough to notice a later change without
 * reading the file again.
 *
 * @param sha256 hash of the whole file, frontmatter included
 */
record FileFacts(String sha256, long size, Instant modified) {}
