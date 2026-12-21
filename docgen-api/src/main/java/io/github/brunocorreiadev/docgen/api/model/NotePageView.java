package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.memory.NotePage;
import java.util.List;

/** The {@code NotePage} schema: notes by last change, newest first, with an opaque cursor. */
public record NotePageView(List<NoteView> items, String nextCursor) {

  public static NotePageView of(NotePage page) {
    return new NotePageView(page.items().stream().map(NoteView::of).toList(), page.nextCursor());
  }
}
