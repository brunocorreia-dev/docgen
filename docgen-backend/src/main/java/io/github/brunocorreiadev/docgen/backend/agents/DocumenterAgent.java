package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeAction;
import io.github.brunocorreiadev.docgen.backend.executions.ChangeDraft;
import io.github.brunocorreiadev.docgen.backend.executions.ChangePreparer;
import io.github.brunocorreiadev.docgen.backend.executions.FileChange;
import io.github.brunocorreiadev.docgen.backend.executions.PreparedChanges;
import io.github.brunocorreiadev.docgen.backend.knowledge.FileKinds;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Proposes what the documentation needs after a change. Whatever the model was told by a file it
 * read, a proposal that touches anything else is refused here (D-49).
 */
@Component
class DocumenterAgent {

  private final AgentModelGateway model;
  private final AgentLoop loop;
  private final ChangePreparer preparer;
  private final ProjectContext settings;

  DocumenterAgent(
      AgentModelGateway model, AgentLoop loop, ChangePreparer preparer, ProjectContext settings) {
    this.model = model;
    this.loop = loop;
    this.preparer = preparer;
    this.settings = settings;
  }

  /**
   * @return the changes, empty when the documentation is still true
   * @throws AgentFailure when the model did not get there
   */
  PreparedChanges propose(
      AgentDefinition documenter,
      StepWork work,
      String modelName,
      TaskContext context,
      Toolbox.Session tools,
      AgentRun run) {
    return loop.<ChangeDraft, PreparedChanges>run(
        documenter,
        "change set",
        context,
        tools,
        run,
        (offered, items, left) ->
            model.documenterStep(
                new AgentModelGateway.StepInput(
                    work.project(),
                    work.task().request(),
                    work.feedback(),
                    modelName,
                    settings.contextWindow(),
                    offered,
                    items,
                    left),
                run),
        proposed -> {
          if (proposed.files().stream().anyMatch(file -> file.action() == ChangeAction.DELETE)) {
            throw new AgentLoop.Refused("you do not delete files");
          }
          // Its step cannot name the files in advance, so none of them is a surprise.
          List<String> named =
              proposed.files().stream()
                  .map(ChangeDraft.File::path)
                  .filter(Objects::nonNull)
                  .map(ToolText::path)
                  .toList();
          PreparedChanges changes =
              ExecutorAgent.prepared(preparer, work.project(), named, proposed);
          // Checked on the paths the preparer settled: the ones that would be written.
          List<String> others =
              changes.files().stream()
                  .map(FileChange::path)
                  .filter(path -> !FileKinds.isDocumentation(path))
                  .toList();
          if (!others.isEmpty()) {
            throw new AgentLoop.Refused(
                "you only change documentation, and this is not: " + String.join(", ", others));
          }
          return changes;
        });
  }
}
