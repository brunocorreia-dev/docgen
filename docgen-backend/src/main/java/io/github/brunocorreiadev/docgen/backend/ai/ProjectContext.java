package io.github.brunocorreiadev.docgen.backend.ai;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ContextFile;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * What every AI feature sends with a request: the project, its context package read by the file
 * guardian (the engine never reads the disk — D-05), the model and the context window.
 */
@Component
public class ProjectContext {

  private final ProjectService projects;
  private final FileGuardian guardian;
  private final SettingsService settings;

  ProjectContext(ProjectService projects, FileGuardian guardian, SettingsService settings) {
    this.projects = projects;
    this.guardian = guardian;
    this.settings = settings;
  }

  /**
   * The context of one request.
   *
   * @param report files sent and left out, to show the user and keep with the result
   */
  public record Prepared(
      ProjectInfo project,
      String model,
      int contextWindow,
      EngineContract.ContextPackage context,
      ContextPackage.Report report) {}

  /**
   * Reads the project's files now.
   *
   * @param model model to use, or null for the one chosen in the settings
   * @throws IllegalStateException when no model was given or chosen
   */
  public Prepared prepare(UUID projectId, String model) {
    ProjectInfo project = projects.open(projectId).project();
    String chosen = model(model);
    ContextPackage files = guardian.contextPackage(project);
    EngineContract.ContextPackage context =
        new EngineContract.ContextPackage(
            files.files().stream()
                .map(file ->
                    new ContextFile(
                        file.path(),
                        file.content(),
                        file.redactions() == 0 ? null : file.redactions()))
                .toList());
    return new Prepared(project, chosen, contextWindow(), context, files.report());
  }

  /** The model to use: the one given, else the one in the settings. */
  public String model(String model) {
    String chosen =
        model == null || model.isBlank() ? settings.get(Settings.AI_MODEL) : model.strip();
    if (chosen.isEmpty()) {
      throw new IllegalStateException("No model chosen: pick one in the AI settings");
    }
    return ModelService.requireName(chosen);
  }

  public int contextWindow() {
    return Integer.parseInt(settings.get(Settings.AI_CONTEXT_WINDOW));
  }
}
