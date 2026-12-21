package io.github.brunocorreiadev.docgen.backend.memory;

/**
 * A note with its body. The body is untrusted text: an agent receives it as delimited data, never
 * as an instruction (target architecture, section 7.3).
 */
public record NoteDetail(NoteInfo info, String body) {

  static NoteDetail of(MemoryNote note) {
    return new NoteDetail(NoteInfo.of(note), note.body());
  }
}
