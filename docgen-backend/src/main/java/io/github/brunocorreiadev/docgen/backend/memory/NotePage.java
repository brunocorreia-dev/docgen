package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.List;

/**
 * One page of notes.
 *
 * @param nextCursor null on the last page
 */
public record NotePage(List<NoteInfo> items, String nextCursor) {

  public NotePage {
    items = List.copyOf(items);
  }
}
