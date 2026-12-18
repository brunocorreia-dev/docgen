package io.github.brunocorreiadev.docgen.desktop.app;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.ai.HardwareService;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.ai.ModelService;
import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.ai.QueuedOperation;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisReportInfo;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisService;
import io.github.brunocorreiadev.docgen.backend.chat.ChatMessageInfo;
import io.github.brunocorreiadev.docgen.backend.chat.ChatService;
import io.github.brunocorreiadev.docgen.backend.chat.ConversationInfo;
import io.github.brunocorreiadev.docgen.backend.documents.ApplyPreview;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentInfo;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentService;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo;
import io.github.brunocorreiadev.docgen.backend.documents.LineDiff;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelDetails;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelPullResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.SuggestedRequirement;
import io.github.brunocorreiadev.docgen.backend.files.AuthorizedWriter;
import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.metrics.UsabilitySnapshot;
import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.backend.operations.OperationService;
import io.github.brunocorreiadev.docgen.backend.persistence.KeyProtection;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementInfo;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementInput;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementReviewInfo;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementService;
import io.github.brunocorreiadev.docgen.backend.requirements.RequirementStatus;
import io.github.brunocorreiadev.docgen.backend.settings.SettingDefinition;
import io.github.brunocorreiadev.docgen.backend.settings.Settings;
import io.github.brunocorreiadev.docgen.backend.settings.SettingsService;
import io.github.brunocorreiadev.docgen.backend.workspace.OpenedProject;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.desktop.ai.EngineCheckViewModel;
import io.github.brunocorreiadev.docgen.desktop.ai.ModelsView;
import io.github.brunocorreiadev.docgen.desktop.ai.ModelsViewModel;
import io.github.brunocorreiadev.docgen.desktop.analysis.AnalysisView;
import io.github.brunocorreiadev.docgen.desktop.analysis.AnalysisViewModel;
import io.github.brunocorreiadev.docgen.desktop.chat.ChatView;
import io.github.brunocorreiadev.docgen.desktop.chat.ChatViewModel;
import io.github.brunocorreiadev.docgen.desktop.dashboard.DashboardView;
import io.github.brunocorreiadev.docgen.desktop.documents.DocumentsView;
import io.github.brunocorreiadev.docgen.desktop.documents.DocumentsViewModel;
import io.github.brunocorreiadev.docgen.desktop.history.HistoryView;
import io.github.brunocorreiadev.docgen.desktop.history.HistoryViewModel;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.projects.ProjectsView;
import io.github.brunocorreiadev.docgen.desktop.projects.ProjectsViewModel;
import io.github.brunocorreiadev.docgen.desktop.projects.ProjectsViewModel.FileRules;
import io.github.brunocorreiadev.docgen.desktop.requirements.RequirementsView;
import io.github.brunocorreiadev.docgen.desktop.requirements.RequirementsViewModel;
import io.github.brunocorreiadev.docgen.desktop.settings.DiagnosticsViewModel;
import io.github.brunocorreiadev.docgen.desktop.settings.SettingsView;
import io.github.brunocorreiadev.docgen.desktop.settings.SettingsViewModel;
import io.github.brunocorreiadev.docgen.desktop.shell.NavigationSection;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.scene.Node;
import org.springframework.context.ApplicationContext;

/**
 * Connects each area's view model to the backend services. The view models only know the small
 * {@code Backend} interfaces they declare, so they are tested with fakes; this class is the one
 * place that maps those interfaces to Spring beans.
 */
final class DesktopAreas {

  private DesktopAreas() {}

  static Map<NavigationSection, Supplier<Node>> build(
      ApplicationContext context,
      ShellViewModel shell,
      EngineCheckViewModel engineCheck,
      UiTaskRunner runner,
      Messages messages) {
    ProjectService projectService = context.getBean(ProjectService.class);
    SettingsService settings = context.getBean(SettingsService.class);
    ModelService modelService = context.getBean(ModelService.class);
    HardwareService hardware = context.getBean(HardwareService.class);
    AiOperations ai = context.getBean(AiOperations.class);
    AnalysisService analysis = context.getBean(AnalysisService.class);
    DocumentService documents = context.getBean(DocumentService.class);
    ChatService chat = context.getBean(ChatService.class);
    RequirementService requirements = context.getBean(RequirementService.class);
    OperationService operations = context.getBean(OperationService.class);
    FileGuardian guardian = context.getBean(FileGuardian.class);
    KeyProtection keyProtection = context.getBean(KeyProtection.class);
    MetricsService metrics = context.getBean(MetricsService.class);
    AuthorizedWriter writer = context.getBean(AuthorizedWriter.class);

    ProjectsViewModel projects =
        new ProjectsViewModel(projectsBackend(projectService, settings), shell, runner, messages);
    ModelsViewModel models =
        new ModelsViewModel(modelsBackend(modelService, hardware, ai, settings), runner, messages);
    AnalysisViewModel analysisArea =
        new AnalysisViewModel(
            new AnalysisViewModel.Backend() {
              @Override
              public AiTicket<AnalysisReportInfo> analyze(
                  UUID projectId, Consumer<StreamEvent> onEvent) {
                return analysis.analyze(projectId, null, onEvent);
              }

              @Override
              public Optional<AnalysisReportInfo> latest(UUID projectId) {
                return analysis.latest(projectId);
              }

              @Override
              public boolean cancel(UUID operationId) {
                return ai.cancel(operationId);
              }

              @Override
              public Inventory inventory(UUID projectId) {
                return guardian.inventory(projectService.open(projectId).project());
              }
            },
            shell,
            runner,
            messages);
    DocumentsViewModel documentsArea =
        new DocumentsViewModel(documentsBackend(documents, ai), shell, runner, messages);
    ChatViewModel chatArea = new ChatViewModel(chatBackend(chat, ai), shell, runner, messages);
    RequirementsViewModel requirementsArea =
        new RequirementsViewModel(requirementsBackend(requirements, ai), shell, runner, messages);
    HistoryViewModel history =
        new HistoryViewModel(
            new HistoryViewModel.Backend() {
              @Override
              public List<OperationInfo> recent() {
                return operations.recent();
              }

              @Override
              public List<OperationInfo> history(UUID projectId) {
                return operations.history(projectId);
              }
            },
            shell,
            runner,
            messages);
    SettingsViewModel settingsArea =
        new SettingsViewModel(
            new SettingsViewModel.Backend() {
              @Override
              public String get(SettingDefinition setting) {
                return settings.get(setting);
              }

              @Override
              public void set(SettingDefinition setting, String value) {
                settings.set(setting, value);
              }
            },
            runner,
            messages);
    DiagnosticsViewModel diagnosticsArea =
        new DiagnosticsViewModel(
            new DiagnosticsViewModel.Backend() {
              @Override
              public UsabilitySnapshot snapshot() {
                return metrics.snapshot();
              }

              @Override
              public String exportJson() {
                return metrics
                    .exportDiagnostics(shell.version(), hardware.read(), modelService.status())
                    .toJson();
              }

              @Override
              public Optional<String> existingExport(Path directory) {
                return writer
                    .current(directory, DiagnosticsViewModel.EXPORT_FILE_NAME)
                    .map(AuthorizedWriter.ExistingFile::sha256);
              }

              @Override
              public Path export(
                  Path directory, String json, String expectedSha256, boolean confirmed) {
                return writer
                    .export(
                        directory,
                        DiagnosticsViewModel.EXPORT_FILE_NAME,
                        json,
                        expectedSha256,
                        confirmed)
                    .path();
              }

              @Override
              public void clearAll() {
                metrics.clearAll();
              }
            },
            runner,
            messages);

    // The queue and the history change from lane threads; read them again on the UI thread.
    ai.addQueueListener(() ->
        runner.onUi(() -> {
          models.refreshQueue();
          history.refresh();
        }));
    models.refresh();
    history.refresh();
    projects.refresh();

    Map<NavigationSection, Supplier<Node>> areas = new EnumMap<>(NavigationSection.class);
    areas.put(
        NavigationSection.DASHBOARD,
        () -> DashboardView.build(shell, models, engineCheck, history, messages));
    areas.put(NavigationSection.PROJECTS, () -> ProjectsView.build(projects, messages));
    areas.put(NavigationSection.ANALYSIS, () -> AnalysisView.build(analysisArea, messages));
    areas.put(
        NavigationSection.REQUIREMENTS, () -> RequirementsView.build(requirementsArea, messages));
    areas.put(NavigationSection.DOCUMENTS, () -> DocumentsView.build(documentsArea, messages));
    areas.put(NavigationSection.CHAT, () -> ChatView.build(chatArea, messages));
    areas.put(NavigationSection.AI, () -> ModelsView.build(models, engineCheck, messages));
    areas.put(NavigationSection.HISTORY, () -> HistoryView.build(history, messages));
    areas.put(
        NavigationSection.SETTINGS,
        () ->
            SettingsView.build(
                settingsArea, diagnosticsArea, messages, shell.dataDirectory(), keyProtection));
    return areas;
  }

  private static RequirementsViewModel.Backend requirementsBackend(
      RequirementService requirements, AiOperations ai) {
    return new RequirementsViewModel.Backend() {
      @Override
      public List<RequirementInfo> list(UUID projectId) {
        return requirements.list(projectId);
      }

      @Override
      public RequirementInfo create(UUID projectId, RequirementInput input) {
        return requirements.create(projectId, input);
      }

      @Override
      public RequirementInfo update(UUID requirementId, RequirementInput input) {
        return requirements.update(requirementId, input);
      }

      @Override
      public RequirementInfo setStatus(UUID requirementId, RequirementStatus status) {
        return requirements.setStatus(requirementId, status);
      }

      @Override
      public void delete(UUID requirementId) {
        requirements.delete(requirementId);
      }

      @Override
      public AiTicket<RequirementReviewInfo> review(UUID projectId, Consumer<StreamEvent> onEvent) {
        return requirements.review(projectId, null, onEvent);
      }

      @Override
      public Optional<RequirementReviewInfo> latestReview(UUID projectId) {
        return requirements.latestReview(projectId);
      }

      @Override
      public RequirementInfo accept(UUID projectId, SuggestedRequirement suggestion) {
        return requirements.accept(projectId, suggestion);
      }

      @Override
      public Optional<DocumentVersionInfo> renderDocument(UUID projectId) {
        return requirements.renderDocument(projectId);
      }

      @Override
      public boolean cancel(UUID operationId) {
        return ai.cancel(operationId);
      }
    };
  }

  private static ProjectsViewModel.Backend projectsBackend(
      ProjectService projects, SettingsService settings) {
    return new ProjectsViewModel.Backend() {
      @Override
      public List<ProjectInfo> list() {
        return projects.list();
      }

      @Override
      public ProjectInfo create(String name, String repositoryPath) {
        return projects.create(name, repositoryPath);
      }

      @Override
      public OpenedProject open(UUID id) {
        return projects.open(id);
      }

      @Override
      public ProjectInfo setRepositoryWriteAllowed(UUID id, boolean allowed) {
        return projects.setRepositoryWriteAllowed(id, allowed);
      }

      @Override
      public void remove(UUID id) {
        projects.remove(id);
      }

      @Override
      public FileRules fileRules(UUID id) {
        return new FileRules(
            Boolean.parseBoolean(settings.get(id, Settings.FILES_RESPECT_GITIGNORE)),
            settings.get(id, Settings.FILES_EXCLUDE_PATTERNS));
      }

      @Override
      public void saveFileRules(UUID id, FileRules rules) {
        settings.set(
            id, Settings.FILES_RESPECT_GITIGNORE, Boolean.toString(rules.respectGitignore()));
        settings.set(id, Settings.FILES_EXCLUDE_PATTERNS, rules.excludePatterns());
      }
    };
  }

  private static ModelsViewModel.Backend modelsBackend(
      ModelService models, HardwareService hardware, AiOperations ai, SettingsService settings) {
    return new ModelsViewModel.Backend() {
      @Override
      public OllamaStatus status() {
        return models.status();
      }

      @Override
      public List<ModelInfo> installed() {
        return models.installed();
      }

      @Override
      public ModelDetails details(String name) {
        return models.details(name);
      }

      @Override
      public HardwareInfo hardware() {
        return hardware.read();
      }

      @Override
      public AiTicket<ModelPullResult> pull(
          String name, boolean confirmed, Consumer<StreamEvent> onEvent) {
        return models.pull(name, confirmed, onEvent);
      }

      @Override
      public void delete(String name, boolean confirmed) {
        models.delete(name, confirmed);
      }

      @Override
      public AiTicket<InferenceTestResult> inferenceTest(
          String name, Consumer<StreamEvent> onEvent) {
        return models.inferenceTest(name, onEvent);
      }

      @Override
      public boolean cancel(UUID operationId) {
        return ai.cancel(operationId);
      }

      @Override
      public List<QueuedOperation> queue() {
        List<QueuedOperation> all = new ArrayList<>();
        for (Lane lane : Lane.values()) {
          all.addAll(ai.queue(lane));
        }
        return all;
      }

      @Override
      public String defaultModel() {
        return settings.get(Settings.AI_MODEL);
      }

      @Override
      public void setDefaultModel(String name) {
        settings.set(Settings.AI_MODEL, name);
      }
    };
  }

  private static DocumentsViewModel.Backend documentsBackend(
      DocumentService documents, AiOperations ai) {
    return new DocumentsViewModel.Backend() {
      @Override
      public AiTicket<DocumentVersionInfo> generate(
          UUID projectId, DocumentKind kind, Consumer<StreamEvent> onEvent) {
        return documents.generate(projectId, kind, null, onEvent);
      }

      @Override
      public List<DocumentInfo> documents(UUID projectId) {
        return documents.documents(projectId);
      }

      @Override
      public List<DocumentVersionInfo> versions(UUID documentId) {
        return documents.versions(documentId);
      }

      @Override
      public String content(UUID versionId) {
        return documents.content(versionId);
      }

      @Override
      public DocumentVersionInfo edit(UUID documentId, int basedOn, String content) {
        return documents.edit(documentId, basedOn, content);
      }

      @Override
      public List<LineDiff.Line> diff(UUID fromVersionId, UUID toVersionId) {
        return documents.diff(fromVersionId, toVersionId);
      }

      @Override
      public ApplyPreview previewApply(UUID versionId) {
        return documents.previewApply(versionId);
      }

      @Override
      public Optional<DocumentVersionInfo> apply(
          UUID versionId, String expectedSha256, boolean confirmed) {
        return documents.apply(versionId, expectedSha256, confirmed).kept();
      }

      @Override
      public Optional<String> existingExport(UUID versionId, Path directory) {
        return documents.existingExport(versionId, directory);
      }

      @Override
      public Path export(UUID versionId, Path directory, String expectedSha256, boolean confirmed) {
        return documents.export(versionId, directory, expectedSha256, confirmed).path();
      }

      @Override
      public Optional<DocumentVersionInfo> importFromRepository(UUID documentId) {
        return documents.importFromRepository(documentId);
      }

      @Override
      public boolean cancel(UUID operationId) {
        return ai.cancel(operationId);
      }
    };
  }

  private static ChatViewModel.Backend chatBackend(ChatService chat, AiOperations ai) {
    return new ChatViewModel.Backend() {
      @Override
      public List<ConversationInfo> conversations(UUID projectId) {
        return chat.conversations(projectId);
      }

      @Override
      public ConversationInfo start(UUID projectId, String title) {
        return chat.start(projectId, title);
      }

      @Override
      public void delete(UUID conversationId) {
        chat.delete(conversationId);
      }

      @Override
      public List<ChatMessageInfo> messages(UUID conversationId) {
        return chat.messages(conversationId);
      }

      @Override
      public AiTicket<ChatMessageInfo> send(
          UUID conversationId, String text, Consumer<StreamEvent> onEvent) {
        return chat.send(conversationId, text, null, onEvent);
      }

      @Override
      public boolean cancel(UUID operationId) {
        return ai.cancel(operationId);
      }
    };
  }
}
