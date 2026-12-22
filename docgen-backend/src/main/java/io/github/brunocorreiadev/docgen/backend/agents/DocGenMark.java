package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.regex.Pattern;

/** The mark of what DocGen itself says, which a model must not be able to write (T-50). */
final class DocGenMark {

  private static final Pattern MARK = Pattern.compile("[\\[]docgen[\\]]", Pattern.CASE_INSENSITIVE);

  private DocGenMark() {}

  /** {@code text} from a model, with the mark changed wherever it was written. */
  static String unforged(String text) {
    return MARK.matcher(text).replaceAll("(DocGen)");
  }
}
