package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectPage;
import java.util.List;

/**
 * The {@code ProjectPage} schema. The API pages with an opaque cursor; the CLI prints every project
 * at once, so its {@code nextCursor} is always null and only keeps the shape of an API page.
 */
public record ProjectPageView(List<ProjectView> items, String nextCursor) {

  public static ProjectPageView of(ProjectPage page) {
    return new ProjectPageView(
        page.items().stream().map(ProjectView::of).toList(), page.nextCursor());
  }

  public static ProjectPageView of(List<ProjectInfo> projects) {
    return new ProjectPageView(projects.stream().map(ProjectView::of).toList(), null);
  }
}
