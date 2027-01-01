package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.ProjectView;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.TypedPath;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds the project a command refers to, the way people refer to it at a terminal.
 *
 * <p>In order: no reference means the project that contains the working directory (like git finds
 * its repository); then a full id; then a directory inside a project; then the start of an id, at
 * least {@value #MIN_PREFIX} characters, as {@code docgen project list} shows them; then an exact
 * name. A reference that fits several projects is an error rather than a guess, because the next
 * command may change that project.
 *
 * <p>It works on the list of projects the gateway returns, so it resolves the same way whether the
 * Core runs in this process or in a server. Paths are compared on this machine: the server is local
 * too (ADR 0013), so a repository path means the same directory to both.
 */
final class ProjectResolver {

  static final int MIN_PREFIX = 4;

  private static final Pattern ID_PREFIX = Pattern.compile("[0-9a-fA-F-]{" + MIN_PREFIX + ",36}");

  private final Gateway gateway;
  private final Path workingDirectory;
  private List<ProjectView> all;

  ProjectResolver(Gateway gateway, Path workingDirectory) {
    this.gateway = gateway;
    this.workingDirectory = workingDirectory;
  }

  /**
   * @param reference what the user typed, or null for the project of the working directory
   * @throws CliException NOT_FOUND when nothing matches, VALIDATION_FAILED when several do
   */
  ProjectView resolve(String reference) {
    if (reference == null) {
      return containing(workingDirectory)
          .orElseThrow(() ->
              CliException.notFound(
                  "The current directory is not inside a registered project: " + workingDirectory,
                  "Register it with 'docgen project add .', or name a project (see 'docgen project"
                      + " list')."));
    }
    String text = reference.strip();
    if (text.isEmpty()) {
      throw CliException.usage("The project reference is empty.", "Give a project id or name.");
    }
    Optional<UUID> id = uuid(text);
    if (id.isPresent()) {
      // An unknown id is NOT_FOUND from either side of the gateway, which becomes exit code 3.
      return gateway.project(id.get());
    }
    Optional<ProjectView> byPath = directory(text).flatMap(this::containing);
    if (byPath.isPresent()) {
      return byPath.get();
    }
    if (ID_PREFIX.matcher(text).matches()) {
      String prefix = text.toLowerCase(Locale.ROOT);
      List<ProjectView> matches = all().stream().filter(p -> p.id().startsWith(prefix)).toList();
      if (!matches.isEmpty()) {
        return single(text, matches);
      }
    }
    List<ProjectView> byName = all().stream().filter(p -> p.name().equals(text)).toList();
    if (!byName.isEmpty()) {
      return single(text, byName);
    }
    throw CliException.notFound(
        "No project matches '" + text + "'.",
        TypedPath.hint(text).orElse("See the registered projects with 'docgen project list'."));
  }

  /**
   * The project whose repository contains the path. With nested repositories the innermost one
   * wins, as git does with nested working trees.
   */
  Optional<ProjectView> containing(Path path) {
    Path real = realPath(path);
    return all().stream()
        .filter(p -> real.startsWith(Path.of(p.repositoryPath())))
        .max(Comparator.comparingInt(p -> Path.of(p.repositoryPath()).getNameCount()));
  }

  /** The projects, fetched once: a reference may be tried as a path, an id and a name in turn. */
  private List<ProjectView> all() {
    if (all == null) {
      all = gateway.projects();
    }
    return all;
  }

  private Optional<Path> directory(String text) {
    try {
      Path path = workingDirectory.resolve(text).normalize();
      return Files.isDirectory(path) ? Optional.of(path) : Optional.empty();
    } catch (InvalidPathException notAPath) {
      return Optional.empty();
    }
  }

  /**
   * Repository paths are stored as real paths (symbolic links resolved) when a project is created,
   * so the path is compared in the same form.
   */
  private static Path realPath(Path path) {
    try {
      return path.toRealPath();
    } catch (IOException e) {
      return path.toAbsolutePath().normalize();
    }
  }

  private static ProjectView single(String reference, List<ProjectView> matches) {
    if (matches.size() == 1) {
      return matches.getFirst();
    }
    String candidates =
        matches.stream().map(p -> p.name() + " (" + p.id() + ")").collect(Collectors.joining(", "));
    throw CliException.usage(
        "'" + reference + "' matches " + matches.size() + " projects: " + candidates + ".",
        "Use the full id of the project.");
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
