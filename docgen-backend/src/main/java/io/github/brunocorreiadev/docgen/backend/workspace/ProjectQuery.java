package io.github.brunocorreiadev.docgen.backend.workspace;

import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException.Reason;

/**
 * Which projects to list, in which order, and from where (the query parameters of {@code GET
 * /projects}).
 *
 * @param sort the value projects are ordered by; the id breaks ties
 * @param descending reverse order; the contract's default is ascending
 * @param nameContains only projects whose name contains this text, ignoring case; null for all
 * @param limit page size, from 1 to {@value #MAX_LIMIT}
 * @param cursor {@code nextCursor} of the previous page, or null for the first page
 */
public record ProjectQuery(
    Sort sort, boolean descending, String nameContains, int limit, String cursor) {

  public static final int DEFAULT_LIMIT = 25;
  public static final int MAX_LIMIT = 100;

  /** Same bound as the contract's {@code q} parameter (and as a project name). */
  public static final int MAX_FILTER_LENGTH = ProjectService.MAX_NAME_LENGTH;

  public enum Sort {
    /** Name ignoring case, then the exact name, so {@code app} and {@code App} keep one order. */
    NAME,
    CREATED_AT,
    UPDATED_AT
  }

  public ProjectQuery {
    sort = sort == null ? Sort.NAME : sort;
    nameContains = nameContains == null || nameContains.isEmpty() ? null : nameContains;
    if (nameContains != null && nameContains.length() > MAX_FILTER_LENGTH) {
      throw new WorkspaceException(
          Reason.INVALID_QUERY, "the name filter is longer than " + MAX_FILTER_LENGTH);
    }
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new WorkspaceException(
          Reason.INVALID_QUERY, "limit must be between 1 and " + MAX_LIMIT);
    }
  }

  /** Every project by name, first page of the default size. */
  public static ProjectQuery firstPage() {
    return new ProjectQuery(Sort.NAME, false, null, DEFAULT_LIMIT, null);
  }

  public ProjectQuery withOrder(Sort by, boolean reversed) {
    return new ProjectQuery(by, reversed, nameContains, limit, cursor);
  }

  public ProjectQuery withNameContaining(String text) {
    return new ProjectQuery(sort, descending, text, limit, cursor);
  }

  public ProjectQuery withLimit(int size) {
    return new ProjectQuery(sort, descending, nameContains, size, cursor);
  }

  public ProjectQuery after(String nextCursor) {
    return new ProjectQuery(sort, descending, nameContains, limit, nextCursor);
  }
}
