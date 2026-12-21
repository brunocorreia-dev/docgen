package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Which tasks to list, in which order, and from where (the query parameters of {@code GET /tasks}).
 *
 * @param projectId only the tasks of this project; null for every project
 * @param states only tasks in one of these states; empty for every state
 * @param idPrefix only tasks whose id starts with this text (case-insensitive; hex digits and
 *     dashes only, so it never carries a LIKE wildcard into the query); null for every id
 * @param sort the instant tasks are ordered by; the id breaks ties
 * @param descending newest first (the contract's default) or oldest first
 * @param limit page size, from 1 to {@value #MAX_LIMIT}
 * @param cursor {@code nextCursor} of the previous page, or null for the first page
 */
public record TaskQuery(
    UUID projectId,
    Set<TaskState> states,
    String idPrefix,
    Sort sort,
    boolean descending,
    int limit,
    String cursor) {

  public static final int DEFAULT_LIMIT = 25;
  public static final int MAX_LIMIT = 100;

  /** A task id is a canonical UUID: 36 characters. */
  public static final int MAX_ID_PREFIX_LENGTH = 36;

  private static final Pattern ID_PREFIX =
      Pattern.compile("[0-9a-f-]{1," + MAX_ID_PREFIX_LENGTH + "}");

  public enum Sort {
    CREATED_AT,
    UPDATED_AT
  }

  public TaskQuery {
    states = states == null || states.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(states));
    if (idPrefix != null) {
      idPrefix = idPrefix.strip().toLowerCase(Locale.ROOT);
      if (!ID_PREFIX.matcher(idPrefix).matches()) {
        throw new TaskException(
            TaskException.Reason.INVALID_INPUT,
            "idPrefix must be 1 to " + MAX_ID_PREFIX_LENGTH + " hex digits or dashes");
      }
    }
    sort = sort == null ? Sort.CREATED_AT : sort;
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new TaskException(
          TaskException.Reason.INVALID_INPUT, "limit must be between 1 and " + MAX_LIMIT);
    }
  }

  /** Every task, newest first, first page of the default size. */
  public static TaskQuery firstPage() {
    return new TaskQuery(null, Set.of(), null, Sort.CREATED_AT, true, DEFAULT_LIMIT, null);
  }

  public TaskQuery withProject(UUID project) {
    return new TaskQuery(project, states, idPrefix, sort, descending, limit, cursor);
  }

  public TaskQuery withStates(Set<TaskState> only) {
    return new TaskQuery(projectId, only, idPrefix, sort, descending, limit, cursor);
  }

  public TaskQuery withIdPrefix(String prefix) {
    return new TaskQuery(projectId, states, prefix, sort, descending, limit, cursor);
  }

  public TaskQuery withOrder(Sort by, boolean newestFirst) {
    return new TaskQuery(projectId, states, idPrefix, by, newestFirst, limit, cursor);
  }

  public TaskQuery withLimit(int size) {
    return new TaskQuery(projectId, states, idPrefix, sort, descending, size, cursor);
  }

  public TaskQuery after(String nextCursor) {
    return new TaskQuery(projectId, states, idPrefix, sort, descending, limit, nextCursor);
  }
}
