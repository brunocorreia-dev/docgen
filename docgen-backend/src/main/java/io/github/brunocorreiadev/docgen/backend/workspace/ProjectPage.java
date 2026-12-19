package io.github.brunocorreiadev.docgen.backend.workspace;

import java.util.List;

/**
 * One page of projects (the contract's {@code ProjectPage}).
 *
 * @param nextCursor opaque cursor of the next page; null on the last page
 */
public record ProjectPage(List<ProjectInfo> items, String nextCursor) {

  public ProjectPage {
    items = List.copyOf(items);
  }
}
