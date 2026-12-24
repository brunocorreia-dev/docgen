package io.github.brunocorreiadev.docgen.backend.files;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * What the allowed files of a repository held at one moment. Two snapshots with the same {@link
 * #sha256()} are of the same paths with the same content, whenever and however it was written: this
 * is how a result about the files is told from one about another version of them (D-49).
 *
 * <p>It covers what the inventory lists. An ignored or sensitive file is not in it, so a change to
 * one goes unnoticed here.
 */
public final class ContentSnapshot {

  private final Map<String, String> marks;
  private final String sha256;

  /**
   * @param marks what identifies the content of each file, by its path
   */
  ContentSnapshot(Map<String, String> marks) {
    this.marks = new TreeMap<>(marks);
    StringBuilder lines = new StringBuilder();
    // NUL cannot be part of a path, so two different lists never give the same text.
    this.marks.forEach((path, mark) -> lines.append(path).append('\0').append(mark).append('\n'));
    this.sha256 = AuthorizedWriter.sha256(lines.toString().getBytes(StandardCharsets.UTF_8));
  }

  public String sha256() {
    return sha256;
  }

  /** The paths added, removed or changed between the two, sorted. */
  public List<String> changedSince(ContentSnapshot earlier) {
    TreeSet<String> paths = new TreeSet<>(marks.keySet());
    paths.addAll(earlier.marks.keySet());
    paths.removeIf(path -> Objects.equals(marks.get(path), earlier.marks.get(path)));
    return List.copyOf(paths);
  }
}
