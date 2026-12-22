package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.FileChange;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.executions.OperationKind;
import io.github.brunocorreiadev.docgen.backend.executions.OperationStatus;
import io.github.brunocorreiadev.docgen.backend.executions.UnifiedDiff;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * What an execution changed, seen as a whole: each file as it was before the first change to it,
 * and as it is on disk now (D-49). Not the sum of the approved diffs, because a later step may have
 * undone one, and the user may have corrected a file by hand.
 */
@Component
class ChangedFiles {

  private static final String BYTE_ORDER_MARK = "\uFEFF";

  private final ExecutionService executions;

  ChangedFiles(ExecutionService executions) {
    this.executions = executions;
  }

  /**
   * @param before null for a file the execution created
   * @param after null for one that is gone; like {@code before}, without secrets
   */
  record Changed(String path, String before, String after) {

    ChangeAction action() {
      return before == null
          ? ChangeAction.CREATE
          : after == null ? ChangeAction.DELETE : ChangeAction.MODIFY;
    }

    String diff() {
      return UnifiedDiff.of(before, after).text();
    }
  }

  /**
   * @param unreadable the files that changed and cannot be shown, such as one that is too large now
   */
  record Changes(List<Changed> files, List<String> unreadable) {

    Changes {
      files = List.copyOf(files);
      unreadable = List.copyOf(unreadable);
    }

    boolean isEmpty() {
      return files.isEmpty() && unreadable.isEmpty();
    }
  }

  Changes of(ExecutionInfo execution, FileGuardian.Reader reader) {
    Map<String, FileChange> first = new LinkedHashMap<>();
    Map<String, FileChange> last = new LinkedHashMap<>();
    for (OperationInfo operation : written(ofExecution(execution))) {
      for (FileChange change : executions.changes(execution.taskId(), operation.number())) {
        first.putIfAbsent(change.path(), change);
        last.put(change.path(), change);
      }
    }
    List<Changed> files = new ArrayList<>();
    List<String> unreadable = new ArrayList<>();
    first.forEach((path, change) -> {
      String before = shown(change.before());
      Optional<String> now = reader.read(path).map(file -> file.content());
      if (now.isEmpty() && last.get(path).action() != ChangeAction.DELETE) {
        unreadable.add(path);
      } else if (!now.equals(Optional.ofNullable(before))) {
        files.add(new Changed(path, before, now.orElse(null)));
      }
    });
    return new Changes(files, unreadable);
  }

  /** Every operation of the execution, oldest first. */
  List<OperationInfo> ofExecution(ExecutionInfo execution) {
    return executions.operations(execution.taskId()).stream()
        .filter(operation -> operation.executionId().equals(execution.id()))
        .toList();
  }

  static List<OperationInfo> written(List<OperationInfo> operations) {
    return operations.stream()
        .filter(
            operation -> operation.status() == OperationStatus.DONE && !operation.files().isEmpty())
        .toList();
  }

  /** The last run of each verification, whatever changed since. */
  static List<OperationInfo> lastChecks(List<OperationInfo> operations) {
    Map<String, OperationInfo> byName = new LinkedHashMap<>();
    for (OperationInfo operation : operations) {
      if (operation.stepIndex() == null
          && operation.kind() == OperationKind.COMMAND
          && ExecutionFlow.hasResult(operation.command())) {
        byName.put(operation.command().name(), operation);
      }
    }
    return List.copyOf(byName.values());
  }

  /** The verifications that ran on the files as the execution left them. */
  static List<OperationInfo> currentChecks(List<OperationInfo> operations) {
    int change = written(operations).stream().mapToInt(OperationInfo::number).max().orElse(0);
    return lastChecks(operations).stream().filter(check -> check.number() > change).toList();
  }

  /** As the guardian's reader shows a file: the two sides must differ only where they did. */
  private static String shown(String text) {
    if (text == null) {
      return null;
    }
    String plain = text.startsWith(BYTE_ORDER_MARK) ? text.substring(1) : text;
    return SecretRedactor.redact(plain).text();
  }
}
