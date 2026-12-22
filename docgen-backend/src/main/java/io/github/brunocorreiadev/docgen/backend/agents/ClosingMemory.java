package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.agents.ChangedFiles.Changes;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionInfo;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionService;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionWorkflow;
import io.github.brunocorreiadev.docgen.backend.executions.LogLevel;
import io.github.brunocorreiadev.docgen.backend.executions.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryService;
import io.github.brunocorreiadev.docgen.backend.memory.NoteContent;
import io.github.brunocorreiadev.docgen.backend.memory.NoteInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewInfo;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * What a task leaves in the memory before it completes (D-49): its report, put together by DocGen,
 * and the notes the Memory Agent proposes, which nobody finds before the user approves them. The
 * memory only helps, so nothing that goes wrong here fails a task whose work is done.
 */
@Component
class ClosingMemory {

  /** The engine contract has the same limit. */
  private static final int MAX_NOTES = 3;

  private final ExecutionService executions;
  private final ExecutionWorkflow records;
  private final ReviewService reviews;
  private final MemoryService memory;
  private final ChangedFiles changed;
  private final ChangeContexts contexts;
  private final AgentModelGateway model;
  private final ProjectContext settings;
  private final Toolbox toolbox;
  private final AgentDesk desk;
  private final AgentDefinition keeper;

  ClosingMemory(
      ExecutionService executions,
      ExecutionWorkflow records,
      ReviewService reviews,
      MemoryService memory,
      ChangedFiles changed,
      ChangeContexts contexts,
      AgentModelGateway model,
      ProjectContext settings,
      Toolbox toolbox,
      AgentDesk desk,
      AgentDefinition memoryDefinition) {
    this.executions = executions;
    this.records = records;
    this.reviews = reviews;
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
   * @param ending how the task is about to end
   */
  void keep(
      AgentRun run, TaskInfo task, ProjectInfo project, String ending, Supplier<String> modelName) {
    UUID id = task.id();
    ExecutionInfo execution = executions.list(id).getLast();
    Toolbox.Session tools;
    Changes changes;
    String report;
    try {
      tools = toolbox.open(keeper, run, project);
      changes = changed.of(execution, tools.reader());
      report = report(task, execution, changes, ending);
      memory.taskReport(project.id(), id, TaskReport.title(task), report);
    } catch (RuntimeException e) {
      warn(id, "The report of the task was not saved: ", e);
      return;
    }
    run.check();
    // Notes from before an interruption: asking again would only propose them in other words.
    if (changes.isEmpty() || !memory.agentNotes(id).isEmpty()) {
      return;
    }
    try {
      String name = modelName.get();
      desk.doing(
          id,
          keeper,
          "Looking for what is worth remembering",
          () -> {
            TaskContext context = contexts.forNotes(task, report, changes, tools);
            List<NoteDraft> drafts =
                model.memoryNotes(
                    new AgentModelGateway.StepInput(
                        project,
                        task.request(),
                        null,
                        name,
                        settings.contextWindow(),
                        List.of(),
                        context.items(),
                        1),
                    run);
            run.check();
            drafts.stream().limit(MAX_NOTES).forEach(draft -> propose(id, project, draft));
            return null;
          });
    } catch (RuntimeException e) {
      warn(id, "No note was proposed: ", e);
    }
  }

  private String report(TaskInfo task, ExecutionInfo execution, Changes changes, String ending) {
    ReviewInfo review =
        reviews
            .latest(task.id())
            .filter(last -> last.executionId().equals(execution.id()))
            .orElse(null);
    List<OperationInfo> operations = changed.ofExecution(execution);
    return TaskReport.body(task, execution, operations, changes, review, ending);
  }

  /** One bad note does not take the others with it. */
  private void propose(UUID taskId, ProjectInfo project, NoteDraft draft) {
    try {
      NoteContent content =
          new NoteContent(
              draft.category(), project.id(), redacted(draft.title()), redacted(draft.body()));
      Optional<NoteInfo> known = memory.similar(content);
      if (known.isPresent()) {
        records.note(
            taskId,
            LogLevel.INFO,
            "A note was not proposed, because the memory has one like it: "
                + redacted(known.get().title()));
        return;
      }
      NoteInfo note = memory.agentWrite(content, taskId).info();
      records.note(taskId, LogLevel.INFO, "Proposed for the memory: " + note.title());
    } catch (MemoryException e) {
      warn(taskId, "A note was not proposed: ", e);
    }
  }

  private void warn(UUID taskId, String what, RuntimeException e) {
    records.note(taskId, LogLevel.WARN, what + AgentFailure.of(e).getMessage());
  }

  private static String redacted(String text) {
    return SecretRedactor.redact(TaskText.clean(text, 10_000)).text();
  }
}
