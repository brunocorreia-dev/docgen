package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskPage;
import java.util.List;

/**
 * The {@code TaskPage} schema. Unlike projects, tasks come one page at a time, so {@code
 * nextCursor} is the same opaque cursor the API returns and {@code docgen task list --cursor}
 * accepts.
 */
public record TaskPageView(List<TaskView> items, String nextCursor) {

  public static TaskPageView of(TaskPage page) {
    return new TaskPageView(page.items().stream().map(TaskView::of).toList(), page.nextCursor());
  }
}
