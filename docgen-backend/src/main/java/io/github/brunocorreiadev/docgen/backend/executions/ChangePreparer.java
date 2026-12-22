package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter.ExistingFile;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.NotableFiles;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Checks what the Executor proposes against the repository, before the user sees it (D-48).
 *
 * <p>Nothing is written here. The result holds the whole text of each file before and after, so the
 * diff shown, the approval and the write are all about the same bytes.
 */
@Component
public class ChangePreparer {

  static final int MAX_FILES = 50;

  /** Characters of all texts of a set, before and after: what a person could still review. */
  static final int MAX_TOTAL_LENGTH = 8 * 1024 * 1024;

  private static final int MAX_NAMED = 8;
  private static final String BYTE_ORDER_MARK = "\uFEFF";

  private final FileGuardian guardian;
  private final AuthorizedWriter writer;

  ChangePreparer(FileGuardian guardian, AuthorizedWriter writer) {
    this.guardian = guardian;
    this.writer = writer;
  }

  /**
   * @param approvedFiles the files the approved step names; others are allowed, with a warning
   * @throws ProposalRefusedException with the reason, for the model
   */
  public PreparedChanges prepare(
      ProjectInfo project, List<String> approvedFiles, ChangeDraft draft) {
    if (draft.files().size() > MAX_FILES) {
      throw new ProposalRefusedException("A step changes at most " + MAX_FILES + " files.");
    }
    List<FileChange> changes = new ArrayList<>();
    Set<String> seen = new HashSet<>();
    long length = 0;
    for (ChangeDraft.File file : draft.files()) {
      String path = path(file.path());
      // Compared without case: on macOS and Windows both names are the same file.
      if (!seen.add(path.toLowerCase(Locale.ROOT))) {
        throw refused(path, "appears twice; put all its changes in one entry");
      }
      FileChange change = prepare(project, path, file);
      length += length(change.before()) + length(change.after());
      if (length > MAX_TOTAL_LENGTH) {
        throw new ProposalRefusedException("The change set is too large to be reviewed.");
      }
      changes.add(change);
    }
    return new PreparedChanges(draft.summary(), changes, warnings(changes, approvedFiles));
  }

  private FileChange prepare(ProjectInfo project, String path, ChangeDraft.File file) {
    Optional<ExclusionReason> exclusion = guardian.exclusionOf(project, path);
    if (exclusion.isPresent()) {
      throw refused(
          path,
          exclusion.get() == ExclusionReason.SENSITIVE_FILE
              ? "may hold credentials, and DocGen never touches it"
              : "is ignored by the project, and DocGen does not touch it");
    }
    Optional<ExistingFile> current;
    try {
      current = writer.current(project.repositoryPath(), path);
      if (file.action() == ChangeAction.CREATE) {
        if (current.isPresent()) {
          throw refused(path, "already exists; modify it instead");
        }
        writer.requirePlace(project.repositoryPath(), path);
        return created(path, file);
      }
    } catch (WriteRefusedException e) {
      throw refused(
          path,
          switch (e.problem()) {
            case SYMBOLIC_LINK -> "goes through a symbolic link, and DocGen follows none";
            case NO_PARENT_DIRECTORY -> "would be inside something that is not a folder";
            default -> "is not a file DocGen can change";
          });
    }
    ExistingFile existing = current.orElseThrow(() -> refused(path, "does not exist"));
    String before =
        existing
            .text()
            .orElseThrow(() -> refused(path, "is too large or is not text, so it cannot be shown"));
    if (file.action() == ChangeAction.DELETE) {
      return new FileChange(ChangeAction.DELETE, path, before, existing.sha256(), null, null);
    }
    String after = edited(path, before, file.edits());
    return new FileChange(
        ChangeAction.MODIFY,
        path,
        before,
        existing.sha256(),
        after,
        AuthorizedWriter.sha256(after));
  }

  private static FileChange created(String path, ChangeDraft.File file) {
    String content = file.content();
    if (content == null) {
      throw refused(path, "is new and needs its content");
    }
    requireHonest(path, "", content);
    return new FileChange(
        ChangeAction.CREATE, path, null, null, content, AuthorizedWriter.sha256(content));
  }

  /**
   * Applies the edits in order. The model saw the file without its byte order mark and with plain
   * line breaks, so the edits are matched that way; both are put back as they were.
   */
  private static String edited(String path, String before, List<ChangeDraft.Edit> edits) {
    if (edits.isEmpty()) {
      throw refused(path, "is modified and needs at least one edit");
    }
    boolean marked = before.startsWith(BYTE_ORDER_MARK);
    LineEndings endings = LineEndings.of(before);
    String text = marked ? before.substring(1) : before;
    if (endings == LineEndings.CRLF) {
      text = text.replace("\r\n", "\n");
    }
    int number = 0;
    for (ChangeDraft.Edit edit : edits) {
      number++;
      String where = "edit " + number;
      String find = edit.find();
      String replace = edit.replace();
      if (find == null || find.isEmpty() || replace == null) {
        throw refused(path, where + " needs the text to find and its replacement");
      }
      if (endings != LineEndings.MIXED) {
        find = find.replace("\r\n", "\n");
        replace = replace.replace("\r\n", "\n");
      }
      int at = text.indexOf(find);
      if (at < 0) {
        throw refused(
            path,
            find.contains(SecretRedactor.PLACEHOLDER)
                ? where + " looks for a hidden secret; leave the lines that hold it alone"
                : where
                    + " looks for text the file does not have; copy it exactly, with its spaces");
      }
      if (text.indexOf(find, at + 1) >= 0) {
        throw refused(
            path, where + " looks for text that appears more than once; include lines around it");
      }
      requireHonest(path, find, replace);
      text = text.substring(0, at) + replace + text.substring(at + find.length());
    }
    if (endings == LineEndings.CRLF) {
      text = text.replace("\n", "\r\n");
    }
    String after = marked ? BYTE_ORDER_MARK + text : text;
    if (after.equals(before)) {
      throw refused(path, "would stay as it is; leave it out");
    }
    if (after.length() > AuthorizedWriter.MAX_PREVIEW_BYTES) {
      throw refused(path, "would become too large");
    }
    return after;
  }

  /** What takes the place of {@code before} adds no hidden character and no redacted secret. */
  private static void requireHonest(String path, String before, String after) {
    // T-49: the model saw [REDACTED] where a secret is. Writing that back would destroy it.
    if (occurrences(after) > occurrences(before)) {
      throw refused(
          path,
          "would get the text "
              + SecretRedactor.PLACEHOLDER
              + ", which stands for a secret you cannot see; leave those lines alone");
    }
    HiddenCharacters.added(before, after)
        .ifPresent(character -> {
          throw refused(
              path, "would get the invisible character " + character + "; write it as an escape");
        });
  }

  private static int occurrences(String text) {
    int count = 0;
    int length = SecretRedactor.PLACEHOLDER.length();
    for (int at = text.indexOf(SecretRedactor.PLACEHOLDER);
        at >= 0;
        at = text.indexOf(SecretRedactor.PLACEHOLDER, at + length)) {
      count++;
    }
    return count;
  }

  /** What deserves a second look, from the paths alone: the model's words play no part. */
  private static List<String> warnings(List<FileChange> changes, List<String> approvedFiles) {
    Set<String> approved =
        approvedFiles.stream()
            .map(file -> file.toLowerCase(Locale.ROOT))
            .collect(Collectors.toSet());
    List<String> warnings = new ArrayList<>();
    warn(
        warnings,
        changes,
        path -> !approved.contains(path.toLowerCase(Locale.ROOT)),
        "Not among the files of the step you approved: ");
    warn(
        warnings,
        changes,
        NotableFiles::isBuild,
        "Changes how the project is built or what it depends on: ");
    warn(
        warnings,
        changes,
        NotableFiles::isPipeline,
        "Changes the CI pipeline, which runs with the repository's permissions: ");
    warn(
        warnings,
        changes,
        NotableFiles::isMigration,
        "Changes a database migration. One that already ran must not be edited: ");
    return warnings;
  }

  private static void warn(
      List<String> warnings, List<FileChange> changes, Predicate<String> when, String text) {
    List<String> paths = changes.stream().map(FileChange::path).filter(when).toList();
    if (!paths.isEmpty()) {
      warnings.add(text + named(paths));
    }
  }

  /** The first paths of a list, and how many more there are. */
  static String named(List<String> paths) {
    String names = paths.stream().limit(MAX_NAMED).collect(Collectors.joining(", "));
    int more = paths.size() - MAX_NAMED;
    return more > 0 ? names + " and " + more + " more" : names;
  }

  private static String path(String written) {
    String path = written == null ? "" : written.strip().replace('\\', '/');
    while (path.startsWith("./")) {
      path = path.substring(2);
    }
    if (!AuthorizedWriter.isValidRelativePath(path)) {
      // Not repeated as it came: it may hold control characters.
      throw new ProposalRefusedException(
          "A path is not valid. Write it relative to the project, such as src/App.java.");
    }
    return path;
  }

  private static ProposalRefusedException refused(String path, String why) {
    return new ProposalRefusedException("\"" + path + "\" " + why + ".");
  }

  private static long length(String text) {
    return text == null ? 0 : text.length();
  }
}
