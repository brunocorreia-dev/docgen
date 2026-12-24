package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.agents.ChangedFiles.Changes;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow;
import io.github.brunocorreiadev.docgen.backend.executions.LogLevel;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.memory.NoteInfo;
import io.github.brunocorreiadev.docgen.backend.memory.TaskNotes;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * What a task leaves in the memory as it completes (D-49): its report, put together by DocGen, and
 * the notes the Memory Agent proposes, which nobody finds before the user approves them. The memory
 * only helps, so nothing that goes wrong here fails a task whose work is done.
 *
 * <p>In two steps, because a model may take minutes, in which the user may cancel the task or stop
 * DocGen. {@link #ask} waits for the model and keeps nothing; {@link #keep} is short, and what it
 * keeps exists only if the task ended with it.
 */
@Component
class ClosingMemory {

  /** The engine contract has the same limit. */
  private static final int MAX_NOTES = 3;

  private static final String NO_REPORT = "The report of the task was not saved: ";

  private final ExecutionWorkflow records;
  private final MemoryService memory;
  private final ChangedFiles changed;
  private final ChangeContexts contexts;
  private final AgentModelGateway model;
  private final ProjectContext settings;
  private final Toolbox toolbox;
  private final AgentDesk desk;
  private final AgentDefinition keeper;

  ClosingMemory(
      ExecutionWorkflow records,
      MemoryService memory,
      ChangedFiles changed,
      ChangeContexts contexts,
      AgentModelGateway model,
      ProjectContext settings,
      Toolbox toolbox,
      AgentDesk desk,
      AgentDefinition memoryDefinition) {
    this.records = records;
    this.memory = memory;
    this.changed = changed;
    this.contexts = contexts;
    this.model = model;
    this.settings = settings;
    this.toolbox = toolbox;
    this.desk = desk;
    this.keeper = memoryDefinition;
  }

  /**
   * What is known of a task that has nothing left to do.
   *
   * @param known what holds for the files as the task leaves them
   * @param text how the task ends, for its history and its report
   */
  record Ending(ExecutionInfo execution, ResultEvidence.Known known, String text) {}

  /** Asks the Memory Agent what is worth remembering. Nothing of the answer is kept yet. */
  List<NoteDraft> ask(
      AgentRun run, TaskInfo task, ProjectInfo project, Ending ending, Supplier<String> modelName) {
    UUID id = task.id();
    try {
      Toolbox.Session tools = toolbox.open(keeper, run, project);
      Changes changes = changed.of(ending.execution(), tools.reader());
      // A task that has proposals already got them from a version that kept them before the end.
      if (changes.isEmpty() || !memory.agentNotes(id).isEmpty()) {
        return List.of();
      }
      String name = modelName.get();
      return desk.doing(
          id,
          keeper,
          "Looking for what is worth remembering",
          () -> {
            TaskContext context =
                contexts.forNotes(task, report(task, ending, changes), changes, tools);
            return model
                .memoryNotes(
                    new AgentModelGateway.StepInput(
                        project,
                        task.request(),
                        null,
                        name,
                        settings.contextWindow(),
                        List.of(),
                        context.items(),
                        1),
                    run)
                .stream()
                .limit(MAX_NOTES)
                .toList();
          });
    } catch (RuntimeException e) {
      warn(id, "No note was proposed: ", e);
      return List.of();
    }
  }

  /**
   * Keeps the report and the proposals, and ends the task, all at once: a task that was cancelled
   * first leaves neither. A memory that cannot be written costs the task its notes, not its end.
   *
   * @param end ends the task; fails when it cannot end any more
   */
  void keep(
      AgentRun run,
      TaskInfo task,
      ProjectInfo project,
      Ending ending,
      List<NoteDraft> drafts,
      Runnable end) {
    UUID id = task.id();
    try {
      Changes changes = changed.of(ending.execution(), toolbox.open(keeper, run, project).reader());
      String title = TaskReport.title(task);
      String body = report(task, ending, changes);
      memory.endOfTask(
          project.id(),
          id,
          notes -> {
            report(id, notes, title, body);
            drafts.forEach(draft -> propose(id, project, notes, draft));
            if (notes.vaultOutOfReach()) {
              records.note(
                  id,
                  LogLevel.WARN,
                  "The vault cannot be reached: the memory of this task stays in DocGen's database"
                      + " until it can");
            }
            end.run();
          });
    } catch (RuntimeException e) {
      warn(id, NO_REPORT, e);
      end.run();
    }
  }

  private String report(TaskInfo task, Ending ending, Changes changes) {
    ExecutionInfo execution = ending.execution();
    return TaskReport.body(
        task, execution, changed.ofExecution(execution), changes, ending.known(), ending.text());
  }

  private void report(UUID taskId, TaskNotes notes, String title, String body) {
    try {
      notes.report(title, body);
    } catch (MemoryException e) {
      warn(taskId, NO_REPORT, e);
    }
  }

  /** One bad note does not take the others with it. */
  private void propose(UUID taskId, ProjectInfo project, TaskNotes notes, NoteDraft draft) {
    try {
      NoteContent content =
          new NoteContent(
              draft.category(), project.id(), redacted(draft.title()), redacted(draft.body()));
      Optional<NoteInfo> known = notes.similar(content);
      if (known.isPresent()) {
        records.note(
            taskId,
            LogLevel.INFO,
            "A note was not proposed, because the memory has one like it: "
                + redacted(known.get().title()));
        return;
      }
      NoteInfo note = notes.write(content);
      records.note(taskId, LogLevel.INFO, "Proposed for the memory: " + note.title());
    } catch (MemoryException e) {
      warn(taskId, "A note was not proposed: ", e);
    }
  }

  /** Not for what ends the task itself, such as a cancellation: that goes on to the caller. */
  private void warn(UUID taskId, String what, RuntimeException e) {
    records.note(taskId, LogLevel.WARN, what + AgentFailure.of(e).getMessage());
  }

  /** Redacted before it is cut: half a secret is no longer one the rules know. */
  private static String redacted(String text) {
    return TaskText.clean(SecretRedactor.redact(text).text(), 10_000);
  }
}
