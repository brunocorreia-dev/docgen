package io.github.brunocorreiadev.docgen.backend.memory;

/**
 * A change to a note's title or body, made against the version the caller read (D-45, 5).
 *
 * <p>{@code baseHash} is the note's {@link NoteInfo#contentHash()} as the caller saw it. If the
 * note changed since then, in DocGen or in Obsidian, the change is refused with {@code
 * NOTE_CONFLICT} instead of silently replacing text the caller never read.
 *
 * @param title the new title, or null to keep it
 * @param body the new body, or null to keep it
 * @param baseHash the content hash of the version the change was made against
 */
public record NoteUpdate(String title, String body, String baseHash) {}
