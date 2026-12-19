package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskService;
import io.github.brunocorreiadev.docgen.cli.CliException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds the task a command refers to: a full id, or its start as {@code docgen task list} shows it
 * (at least {@value #MIN_PREFIX} characters).
 *
 * <p>Unlike projects, tasks have no name and no directory, so there is no default and nothing else
 * to match. A start that fits several tasks is refused rather than guessed: the next command may
 * approve or cancel that task.
 */
final class TaskResolver {

  static final int MIN_PREFIX = 4;

  private static final Pattern ID_PREFIX = Pattern.compile("[0-9a-fA-F-]{" + MIN_PREFIX + ",36}");

  /** Enough to name the candidates when a short id is ambiguous. */
  private static final int MAX_CANDIDATES = 5;

  private final TaskService tasks;

  TaskResolver(TaskService tasks) {
    this.tasks = tasks;
  }

  /**
   * @throws CliException NOT_FOUND when no task matches, VALIDATION_FAILED for text that is not an
   *     id or for a start that matches several tasks
   */
  TaskInfo resolve(String reference) {
    String text = reference == null ? "" : reference.strip();
    Optional<UUID> id = uuid(text);
    if (id.isPresent()) {
      // TaskService reports an unknown id as TASK_NOT_FOUND, which becomes exit code 3.
      return tasks.get(id.get());
    }
    if (!ID_PREFIX.matcher(text).matches()) {
      throw CliException.usage(
          "Not a task id: '" + text + "'.",
          "Use the id, or its first " + MIN_PREFIX + "+ characters, from 'docgen task list'.");
    }
    List<TaskInfo> matches = tasks.findByIdPrefix(text, MAX_CANDIDATES);
    if (matches.isEmpty()) {
      throw CliException.notFound(
          "No task id starts with '" + text + "'.", "See the tasks with 'docgen task list'.");
    }
    if (matches.size() > 1) {
      String candidates =
          matches.stream().map(t -> t.id().toString()).collect(Collectors.joining(", "));
      throw CliException.usage(
          "'" + text + "' is the start of several task ids: " + candidates + ".",
          "Type more of the id.");
    }
    return matches.getFirst();
  }

  private static Optional<UUID> uuid(String text) {
    if (text.length() != 36) {
      return Optional.empty();
    }
    try {
      return Optional.of(UUID.fromString(text));
    } catch (IllegalArgumentException notAnId) {
      return Optional.empty();
    }
  }
}
