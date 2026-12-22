package io.github.brunocorreiadev.docgen.backend.knowledge;

/**
 * The estimate of how much of a model's context a text takes. The same as the engine's ({@code
 * docgen_ai/pipelines/context.py}): characters divided by four, rounded up, because neither side
 * has the model's own tokenizer.
 */
public final class Tokens {

  private static final int CHARS_PER_TOKEN = 4;

  /** What the lines around a file or a part of it take in a prompt. */
  private static final int BOUNDARY = 12;

  private Tokens() {}

  public static int of(String text) {
    return (text.length() + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN;
  }

  /** A piece of a file with its path, as the engine writes it in a prompt. */
  static int ofPiece(String path, String text) {
    return of(text) + of(path) + BOUNDARY;
  }
}
