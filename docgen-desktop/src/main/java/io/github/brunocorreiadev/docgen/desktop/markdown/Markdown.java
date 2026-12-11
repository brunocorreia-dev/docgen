package io.github.brunocorreiadev.docgen.desktop.markdown;

import java.util.List;

/**
 * A Markdown document as plain data (D-13). Only what DocGen shows is kept: there is no HTML, no
 * image and no clickable link, so rendering it can never load a remote resource or run a script. An
 * image becomes {@link Inline.ImagePlaceholder}; raw HTML stays as text.
 */
public final class Markdown {

  private Markdown() {}

  /** A block of the document. */
  public sealed interface Block {}

  public record Heading(int level, List<Inline> content) implements Block {}

  public record Paragraph(List<Inline> content) implements Block {}

  /** Fenced or indented code, shown as is. */
  public record CodeBlock(String info, String text) implements Block {}

  public record ListBlock(boolean ordered, int start, List<List<Inline>> items) implements Block {}

  public record Quote(List<Block> content) implements Block {}

  public record Rule() implements Block {}

  /** A pipe table; cells are inline text. */
  public record Table(List<List<Inline>> header, List<List<List<Inline>>> rows) implements Block {}

  /** A run of text inside a block. */
  public sealed interface Inline {}

  public record Text(String text, boolean strong, boolean emphasis) implements Inline {}

  public record Code(String text) implements Inline {}

  /** A link, shown as its text with the address beside it; never opened by DocGen. */
  public record Link(String text, String destination) implements Inline {}

  /** An image, never loaded: only its description and address are shown. */
  public record ImagePlaceholder(String description, String destination) implements Inline {}

  public record LineBreak() implements Inline {}
}
