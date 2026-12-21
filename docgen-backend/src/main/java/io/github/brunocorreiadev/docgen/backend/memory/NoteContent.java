package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.UUID;

/**
 * What a note says: the part a user or an agent writes.
 *
 * @param category null only for a note found in the vault without DocGen's frontmatter
 * @param projectId the project the note is about; null for a global note
 * @param body Markdown, with {@code \n} line breaks
 */
public record NoteContent(MemoryCategory category, UUID projectId, String title, String body) {}
