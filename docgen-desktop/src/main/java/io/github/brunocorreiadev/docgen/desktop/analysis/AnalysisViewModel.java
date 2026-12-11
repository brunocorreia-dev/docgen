package io.github.brunocorreiadev.docgen.desktop.analysis;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AnalysisComponent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.AnalysisNarrative;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Dependency;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.LanguageStat;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ManifestFacts;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ProgressEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.Technology;
import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.Report;
import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.Formats;
import io.github.brunocorreiadev.docgen.desktop.ui.Latest;
import io.github.brunocorreiadev.docgen.desktop.ui.SafeText;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * The analysis area: runs a code analysis of the current project and shows the latest report, with
 * which files were sent to the model and which were left out, and why (EP06).
 */
public final class AnalysisViewModel extends AsyncViewModel {

  /** At most this many excluded entries are listed; the total is always shown. */
  static final int MAX_EXCLUDED_SHOWN = 200;

  /** What this area needs from the backend; {@code AnalysisService} in the app. */
  public interface Backend {
    AiTicket<AnalysisReportInfo> analyze(UUID projectId, Consumer<StreamEvent> onEvent);

    Optional<AnalysisReportInfo> latest(UUID projectId);

    boolean cancel(UUID operationId);

    /** What the guardian would read now: allowed files and exclusions, without reading contents. */
    Inventory inventory(UUID projectId);
  }

  private final Backend backend;
  private final ShellViewModel shell;
  private final Latest reportLoads = new Latest();
  private final Latest inventoryLoads = new Latest();

  private final ObjectProperty<AnalysisReportInfo> report =
      new SimpleObjectProperty<>(this, "report");
  private final StringProperty reportMarkdown =
      new SimpleStringProperty(this, "reportMarkdown", "");
  private final StringProperty progress = new SimpleStringProperty(this, "progress", "");
  private final ObjectProperty<UUID> running = new SimpleObjectProperty<>(this, "running");
  private final ObjectProperty<Inventory> inventory = new SimpleObjectProperty<>(this, "inventory");

  public AnalysisViewModel(
      Backend backend, ShellViewModel shell, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
    this.shell = Objects.requireNonNull(shell, "shell");
    shell.currentProjectProperty().addListener((obs, old, now) -> load());
  }

  /** Shows the current project's latest report, if any. */
  public CompletableFuture<Void> load() {
    ProjectInfo project = shell.currentProject();
    clearMessage();
    inventory.set(null);
    long load = reportLoads.start();
    inventoryLoads.start();
    if (project == null) {
      show(null);
      return CompletableFuture.completedFuture(null);
    }
    // An answer for a project that is no longer the current one is dropped, so a slow load
    // cannot replace what the user switched to.
    return call(
        () -> backend.latest(project.id()),
        latest -> {
          if (reportLoads.isLatest(load) && project.equals(shell.currentProject())) {
            show(latest.orElse(null));
          }
        });
  }

  /** Lists the project's files as the guardian sees them now; nothing is sent anywhere. */
  public CompletableFuture<Void> loadInventory() {
    ProjectInfo project = shell.currentProject();
    long load = inventoryLoads.start();
    if (project == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> backend.inventory(project.id()),
        files -> {
          if (inventoryLoads.isLatest(load) && project.equals(shell.currentProject())) {
            inventory.set(files);
          }
        });
  }

  public CompletableFuture<Void> analyze() {
    ProjectInfo project = shell.currentProject();
    if (project == null || running.get() != null) {
      return CompletableFuture.completedFuture(null);
    }
    progress.set(messages.get("analysis.preparing"));
    return call(
        () ->
            backend.analyze(
                project.id(),
                event -> {
                  if (event instanceof ProgressEvent step) {
                    runner.onUi(() -> progress.set(describe(step)));
                  }
                }),
        ticket -> {
          running.set(ticket.operationId());
          progress.set(messages.get("analysis.queued"));
          runner.await(
              ticket.result(),
              done -> {
                running.set(null);
                progress.set("");
                showInfo(messages.get("analysis.done"));
                show(done);
              },
              error -> {
                running.set(null);
                progress.set("");
                showError(error);
              });
        },
        error -> progress.set(""));
  }

  private String describe(ProgressEvent step) {
    return step.percent() == null
        ? messages.format("analysis.stage", step.stage())
        : messages.format(
            "analysis.stage.percent",
            step.stage(),
            Formats.number(step.percent(), 0, messages.locale()));
  }

  public CompletableFuture<Void> cancel() {
    UUID id = running.get();
    if (id == null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(() -> backend.cancel(id), cancelled -> {});
  }

  private void show(AnalysisReportInfo latest) {
    report.set(latest);
    reportMarkdown.set(latest == null ? "" : markdown(latest));
  }

  /** The report as Markdown, shown by the safe view; nothing in it is loaded or executed. */
  String markdown(AnalysisReportInfo info) {
    StringBuilder md = new StringBuilder();
    CodeAnalysisResult result = info.result();
    AnalysisNarrative narrative = result.narrative();
    md.append("# ").append(messages.get("analysis.report.title")).append("\n\n");
    md.append(
            messages.format(
                "analysis.report.provenance",
                Formats.dateTime(info.createdAt(), messages.locale()),
                Objects.toString(info.model(), "?"),
                Objects.toString(info.promptVersion(), "?")))
        .append("\n\n");
    md.append(messages.get("analysis.report.ai-notice")).append("\n\n");
    if (narrative != null) {
      md.append("## ").append(messages.get("analysis.report.summary")).append("\n\n");
      md.append(Objects.toString(narrative.summary(), "")).append("\n\n");
      md.append("## ").append(messages.get("analysis.report.architecture")).append("\n\n");
      md.append(Objects.toString(narrative.architecture(), "")).append("\n\n");
      if (narrative.components() != null && !narrative.components().isEmpty()) {
        md.append("## ").append(messages.get("analysis.report.components")).append("\n\n");
        for (AnalysisComponent component : narrative.components()) {
          md.append("- **").append(component.name()).append("**: ").append(component.description());
          if (component.paths() != null && !component.paths().isEmpty()) {
            md.append(" (`").append(String.join("`, `", component.paths())).append("`)");
          }
          md.append('\n');
        }
        md.append('\n');
      }
      if (narrative.observations() != null && !narrative.observations().isEmpty()) {
        md.append("## ").append(messages.get("analysis.report.observations")).append("\n\n");
        narrative.observations().forEach(text -> md.append("- ").append(text).append('\n'));
        md.append('\n');
      }
    }
    facts(md, result);
    context(md, info.context());
    return md.toString();
  }

  private void facts(StringBuilder md, CodeAnalysisResult result) {
    md.append("## ").append(messages.get("analysis.report.facts")).append("\n\n");
    md.append(messages.get("analysis.report.facts-notice")).append("\n\n");
    var facts = result.facts();
    if (facts == null) {
      return;
    }
    if (facts.languages() != null && !facts.languages().isEmpty()) {
      md.append("| ")
          .append(messages.get("analysis.report.language"))
          .append(" | ")
          .append(messages.get("analysis.report.files"))
          .append(" | ")
          .append(messages.get("analysis.report.lines"))
          .append(" |\n|---|---|---|\n");
      for (LanguageStat language : facts.languages()) {
        md.append("| ")
            .append(cell(language.name()))
            .append(" | ")
            .append(language.files())
            .append(" | ")
            .append(language.lines())
            .append(" |\n");
      }
      md.append('\n');
    }
    if (facts.technologies() != null && !facts.technologies().isEmpty()) {
      md.append("**").append(messages.get("analysis.report.technologies")).append("**\n\n");
      for (Technology technology : facts.technologies()) {
        md.append("- ").append(SafeText.name(technology.name()));
        if (technology.evidence() != null && !technology.evidence().isEmpty()) {
          md.append(" (")
              .append(
                  String.join(", ", technology.evidence().stream().map(SafeText::code).toList()))
              .append(")");
        }
        md.append('\n');
      }
      md.append('\n');
    }
    if (facts.manifests() != null) {
      for (ManifestFacts manifest : facts.manifests()) {
        md.append("**")
            .append(SafeText.code(manifest.path()))
            .append("** (")
            .append(manifest.ecosystem());
        if (manifest.name() != null) {
          md.append(", ").append(SafeText.name(manifest.name()));
          if (manifest.version() != null) {
            md.append(' ').append(SafeText.name(manifest.version()));
          }
        }
        md.append(")\n\n");
        if (manifest.error() != null) {
          md.append(messages.format("analysis.report.manifest-error", manifest.error()))
              .append("\n\n");
        }
        List<Dependency> dependencies = manifest.dependencies();
        if (dependencies != null) {
          for (Dependency dependency : dependencies) {
            md.append("- ").append(SafeText.code(dependency.name()));
            if (dependency.version() != null) {
              md.append(' ').append(SafeText.name(dependency.version()));
            }
            if (dependency.scope() != null) {
              md.append(" (").append(SafeText.name(dependency.scope())).append(')');
            }
            md.append('\n');
          }
          md.append('\n');
        }
      }
    }
  }

  private void context(StringBuilder md, Report context) {
    md.append("## ").append(messages.get("analysis.report.context")).append("\n\n");
    if (context == null) {
      return;
    }
    md.append(
            messages.format(
                "analysis.report.context.summary",
                context.included().size(),
                Formats.bytes(context.bytes(), messages.locale()),
                context.redactions(),
                context.excluded().size()))
        .append("\n\n");
    if (context.truncated()) {
      md.append(messages.get("analysis.report.context.truncated")).append("\n\n");
    }
    md.append("**").append(messages.get("analysis.report.context.sent")).append("**\n\n");
    for (var file : context.included()) {
      md.append("- ").append(SafeText.code(file.path()));
      if (file.redactions() > 0) {
        md.append(' ')
            .append(messages.format("analysis.report.context.redacted", file.redactions()));
      }
      md.append('\n');
    }
    md.append('\n');
    if (!context.excluded().isEmpty()) {
      md.append("**").append(messages.get("analysis.report.context.excluded")).append("**\n\n");
      List<ExcludedEntry> shown =
          context.excluded().subList(0, Math.min(MAX_EXCLUDED_SHOWN, context.excluded().size()));
      for (ExcludedEntry entry : shown) {
        md.append("- ")
            .append(SafeText.code(entry.path()))
            .append(": ")
            .append(messages.get("exclusion." + entry.reason().name()))
            .append('\n');
      }
      if (context.excluded().size() > shown.size()) {
        md.append("- ")
            .append(
                messages.format(
                    "analysis.report.context.more", context.excluded().size() - shown.size()))
            .append('\n');
      }
    }
  }

  private static String cell(String text) {
    return SafeText.name(Objects.toString(text, "")).replace("|", "\\|");
  }

  public ReadOnlyObjectProperty<AnalysisReportInfo> reportProperty() {
    return report;
  }

  public ReadOnlyStringProperty reportMarkdownProperty() {
    return reportMarkdown;
  }

  public ReadOnlyObjectProperty<Inventory> inventoryProperty() {
    return inventory;
  }

  public ReadOnlyStringProperty progressProperty() {
    return progress;
  }

  public ReadOnlyObjectProperty<UUID> runningProperty() {
    return running;
  }

  public ReadOnlyObjectProperty<ProjectInfo> currentProjectProperty() {
    return shell.currentProjectProperty();
  }
}
