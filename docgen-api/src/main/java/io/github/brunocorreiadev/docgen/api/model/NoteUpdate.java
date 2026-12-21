package io.github.brunocorreiadev.docgen.api.model;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The {@code NoteUpdate} schema: the fields to change and the version they were written against.
 *
 * <p>{@code baseHash} is the {@code contentHash} of the note as the client read it. If the note
 * changed since (in DocGen or in Obsidian), the Core refuses with {@code NOTE_CONFLICT} instead of
 * overwriting what the client did not see. A field set to {@code null} counts as absent.
 */
public record NoteUpdate(
    @Size(min = 1, max = 200) String title,
    @Size(min = 1, max = 100_000) String body,
    @NotNull @Pattern(regexp = "[0-9a-f]{64}", message = "must be 64 lowercase hex digits")
        String baseHash) {

  public boolean isEmpty() {
    return title == null && body == null;
  }

  public io.github.brunocorreiadev.docgen.backend.memory.NoteUpdate change() {
    return new io.github.brunocorreiadev.docgen.backend.memory.NoteUpdate(title, body, baseHash);
  }
}
