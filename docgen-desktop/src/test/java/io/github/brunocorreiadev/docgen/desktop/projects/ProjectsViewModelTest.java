package io.github.brunocorreiadev.docgen.desktop.projects;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.workspace.OpenedProject;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import io.github.brunocorreiadev.docgen.desktop.projects.ProjectsViewModel.FileRules;
import io.github.brunocorreiadev.docgen.desktop.support.ViewModelTestSupport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class ProjectsViewModelTest extends ViewModelTestSupport {

  private final FakeProjects backend = new FakeProjects();
  private final ProjectsViewModel vm = new ProjectsViewModel(backend, shell, runner, messages);

  @Test
  void createsOpensAndMakesTheProjectCurrent() {
    vm.newNameProperty().set(" app ");
    vm.newPathProperty().set("/repos/app");

    vm.create();

    eventually(() -> shell.currentProject() != null);
    assertThat(shell.currentProject().name()).isEqualTo("app");
    assertThat(vm.projects()).extracting(ProjectInfo::name).containsExactly("app");
    assertThat(vm.repositoryStatusProperty().get()).isEqualTo(RepositoryStatus.AVAILABLE);
    assertThat(vm.respectGitignoreProperty().get()).isTrue();
    assertThat(vm.newNameProperty().get()).isEmpty();
  }

  @Test
  void aRefusedPathBecomesAReadableMessage() throws Exception {
    vm.newNameProperty().set("app");
    vm.newPathProperty().set("/");

    vm.create().get(5, TimeUnit.SECONDS);

    assertThat(vm.messageProperty().get()).startsWith("This folder is sensitive");
    assertThat(vm.messageIsErrorProperty().get()).isTrue();
    assertThat(shell.currentProject()).isNull();
  }

  @Test
  void writePermissionNeedsConfirmationToTurnOn() throws Exception {
    ProjectInfo app = backend.create("app", "/repos/app");
    vm.open(app).get(5, TimeUnit.SECONDS);

    vm.setWriteAllowed(true, false).get(5, TimeUnit.SECONDS);
    assertThat(shell.currentProject().repositoryWriteAllowed()).isFalse();

    vm.setWriteAllowed(true, true).get(5, TimeUnit.SECONDS);
    assertThat(shell.currentProject().repositoryWriteAllowed()).isTrue();

    vm.setWriteAllowed(false, false).get(5, TimeUnit.SECONDS);
    assertThat(shell.currentProject().repositoryWriteAllowed()).isFalse();
  }

  @Test
  void savesFileRulesAndRemovesOnlyWhenConfirmed() throws Exception {
    ProjectInfo app = backend.create("app", "/repos/app");
    vm.refresh().get(5, TimeUnit.SECONDS);
    vm.open(app).get(5, TimeUnit.SECONDS);
    vm.respectGitignoreProperty().set(false);
    vm.excludePatternsProperty().set("*.csv");

    vm.saveFileRules().get(5, TimeUnit.SECONDS);
    assertThat(backend.rules.get(app.id())).isEqualTo(new FileRules(false, "*.csv"));

    vm.remove(false).get(5, TimeUnit.SECONDS);
    assertThat(backend.projects).hasSize(1);

    vm.remove(true).get(5, TimeUnit.SECONDS);
    assertThat(backend.projects).isEmpty();
    assertThat(shell.currentProject()).isNull();
    assertThat(vm.projects()).isEmpty();
  }

  private static final class FakeProjects implements ProjectsViewModel.Backend {
    final List<ProjectInfo> projects = new ArrayList<>();
    final Map<UUID, FileRules> rules = new HashMap<>();

    @Override
    public synchronized List<ProjectInfo> list() {
      return List.copyOf(projects);
    }

    @Override
    public synchronized ProjectInfo create(String name, String repositoryPath) {
      if (repositoryPath.equals("/")) {
        throw new RepositoryPathException(
            RepositoryPathException.Problem.SENSITIVE_LOCATION, repositoryPath);
      }
      ProjectInfo created = project(name);
      projects.add(created);
      return created;
    }

    @Override
    public synchronized OpenedProject open(UUID id) {
      return new OpenedProject(find(id), RepositoryStatus.AVAILABLE);
    }

    @Override
    public synchronized ProjectInfo setRepositoryWriteAllowed(UUID id, boolean allowed) {
      ProjectInfo old = find(id);
      ProjectInfo updated =
          new ProjectInfo(
              id, old.name(), old.repositoryPath(), allowed, old.createdAt(), old.updatedAt());
      projects.replaceAll(project -> project.id().equals(id) ? updated : project);
      return updated;
    }

    @Override
    public synchronized void remove(UUID id) {
      projects.removeIf(project -> project.id().equals(id));
    }

    @Override
    public synchronized FileRules fileRules(UUID id) {
      return rules.getOrDefault(id, new FileRules(true, ""));
    }

    @Override
    public synchronized void saveFileRules(UUID id, FileRules saved) {
      rules.put(id, saved);
    }

    private ProjectInfo find(UUID id) {
      return projects.stream().filter(p -> p.id().equals(id)).findFirst().orElseThrow();
    }
  }
}
