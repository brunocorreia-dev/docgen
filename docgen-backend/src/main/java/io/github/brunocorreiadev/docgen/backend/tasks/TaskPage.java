package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.List;

/**
 * One page of tasks (the contract's {@code TaskPage}).
 *
 * @param nextCursor opaque cursor of the next page; null on the last page
 */
public record TaskPage(List<TaskInfo> items, String nextCursor) {

  public TaskPage {
    items = List.copyOf(items);
  }
}
