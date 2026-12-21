package io.github.brunocorreiadev.docgen.cli.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.core.InProcessCore;
import io.github.brunocorreiadev.docgen.cli.core.LocalGateway;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How a typed reference becomes a project, against projects stored by the real Core and read
 * through the in-process gateway.
 */
class ProjectResolverTest {

  @TempDir static Path dataDirectory;
  private static InProcessCore core;
  private static ProjectService projects;
  private static LocalGateway gateway;

  @TempDir Path workspace;
  private Path outer;
  private Path inner;
  private ProjectInfo outerProject;
  private ProjectInfo innerProject;

  @BeforeAll
  static void openCore() {
    core = InProcessCore.open(dataDirectory);
    projects = core.service(ProjectService.class);
    gateway = new LocalGateway(core);
  }

  @AfterAll
  static void closeCore() {
    core.close();
  }

  @BeforeEach
  void setUp() throws Exception {
    projects.list().forEach(p -> projects.remove(p.id()));
    outer = Files.createDirectories(workspace.resolve("mono"));
    inner = Files.createDirectories(outer.resolve("services/billing"));
    Files.createDirectories(inner.resolve("src"));
    outerProject = projects.create("mono", outer.toString());
    innerProject = projects.create("billing", inner.toString());
  }

  private ProjectResolver from(Path workingDirectory) {
    return new ProjectResolver(gateway, workingDirectory);
  }

  @Test
  void noReferenceMeansTheInnermostProjectContainingTheWorkingDirectory() {
    assertThat(from(inner.resolve("src")).resolve(null).id())
        .isEqualTo(innerProject.id().toString());
    assertThat(from(outer.resolve("services")).resolve(null).id())
        .isEqualTo(outerProject.id().toString());
  }

  @Test
  void noReferenceOutsideEveryProjectIsNotFound() {
    assertThatThrownBy(() -> from(workspace).resolve(null))
        .isInstanceOfSatisfying(
            CliException.class, e -> assertThat(e.exitCode()).isEqualTo(ExitCodes.NOT_FOUND));
  }

  @Test
  void aFullIdAStartOfIdANameOrADirectoryAllFindTheProject() {
    ProjectResolver resolver = from(workspace);

    assertThat(resolver.resolve(innerProject.id().toString()).id())
        .isEqualTo(innerProject.id().toString());
    assertThat(resolver.resolve(innerProject.id().toString().substring(0, 8)).id())
        .isEqualTo(innerProject.id().toString());
    assertThat(resolver.resolve("billing").id()).isEqualTo(innerProject.id().toString());
    assertThat(resolver.resolve("mono/services/billing/src").id())
        .isEqualTo(innerProject.id().toString());
  }

  @Test
  void anUnknownFullIdIsReportedByTheCoreAsProjectNotFound() {
    assertThatThrownBy(() -> from(workspace).resolve(UUID.randomUUID().toString()))
        .isInstanceOfSatisfying(
            WorkspaceException.class,
            e -> assertThat(e.reason()).isEqualTo(WorkspaceException.Reason.PROJECT_NOT_FOUND));
  }

  @Test
  void aDirectoryOutsideEveryProjectFallsBackToTheName() throws Exception {
    // A folder called "billing" next to the projects is not a project, but the name is.
    Files.createDirectories(workspace.resolve("billing"));

    assertThat(from(workspace).resolve("billing").id()).isEqualTo(innerProject.id().toString());
  }

  @Test
  void aNameSharedByTwoProjectsIsAnErrorThatListsBoth() throws Exception {
    Path other = Files.createDirectories(workspace.resolve("other"));
    ProjectInfo twin = projects.create("billing", other.toString());

    assertThatThrownBy(() -> from(workspace).resolve("billing"))
        .isInstanceOfSatisfying(
            CliException.class,
            e -> {
              assertThat(e.exitCode()).isEqualTo(ExitCodes.USAGE);
              assertThat(e.getMessage())
                  .contains(innerProject.id().toString(), twin.id().toString());
            });
  }

  @Test
  void aShortOrUnknownReferenceIsNotFound() {
    // Three characters are too few to be taken as the start of an id.
    String tooShort = innerProject.id().toString().substring(0, 3);

    assertThatThrownBy(() -> from(workspace).resolve(tooShort))
        .isInstanceOfSatisfying(
            CliException.class, e -> assertThat(e.exitCode()).isEqualTo(ExitCodes.NOT_FOUND));
    assertThatThrownBy(() -> from(workspace).resolve("nothing-here"))
        .isInstanceOf(CliException.class);
  }

  @Test
  void aBlankReferenceIsAUsageError() {
    assertThatThrownBy(() -> from(workspace).resolve("  "))
        .isInstanceOfSatisfying(
            CliException.class, e -> assertThat(e.exitCode()).isEqualTo(ExitCodes.USAGE));
  }
}
