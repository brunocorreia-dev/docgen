package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.files.ExcludedEntry;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The risks DocGen sees by itself, whatever the model wrote. */
class PlanRisksTest {

  private static final Inventory INVENTORY =
      new Inventory(
          List.of(file("pom.xml"), file("src/App.java"), file(".github/workflows/ci.yml")),
          List.of(
              new ExcludedEntry("target/", ExclusionReason.GITIGNORE),
              new ExcludedEntry(".env", ExclusionReason.SENSITIVE_FILE)),
          false);

  @Test
  void aPlanThatOnlyTouchesOrdinaryFilesHasNone() {
    assertThat(PlanRisks.of(plan("src/App.java"), INVENTORY)).isEmpty();
  }

  @Test
  void namesEachKindOfDelicateFileOnce() {
    List<String> risks =
        PlanRisks.of(
            plan(
                ".env",
                "target/out.txt",
                "pom.xml",
                ".github/workflows/ci.yml",
                "db/migration/V2__users.sql",
                "src/New.java"),
            INVENTORY);

    assertThat(risks).allSatisfy(risk -> assertThat(risk).startsWith(PlanRisks.MARK));
    assertThat(risks)
        .satisfiesExactly(
            risk -> assertThat(risk).contains("credentials").endsWith(": .env"),
            risk -> assertThat(risk).contains("ignores").endsWith(": target/out.txt"),
            risk -> assertThat(risk).contains("built").endsWith(": pom.xml"),
            risk -> assertThat(risk).contains("CI").endsWith(": .github/workflows/ci.yml"),
            risk -> assertThat(risk).contains("migration").endsWith(": db/migration/V2__users.sql"),
            risk ->
                assertThat(risk)
                    .contains("do not exist")
                    .endsWith(": db/migration/V2__users.sql, src/New.java"));
  }

  @Test
  void aBackslashOrAnotherCaseDoesNotHideAFile() {
    assertThat(PlanRisks.of(plan(".GitHub\\workflows\\release.yml"), INVENTORY))
        .anySatisfy(risk -> assertThat(risk).contains("CI"));
    assertThat(PlanRisks.of(plan("config/.ENV"), INVENTORY))
        .anySatisfy(risk -> assertThat(risk).contains("credentials"));
  }

  @Test
  void aLargePlanIsARiskAndLongListsAreCut() {
    String[] files = IntStream.range(0, 30).mapToObj(i -> "n" + i + ".txt").toArray(String[]::new);

    List<String> risks = PlanRisks.of(plan(files), INVENTORY);

    assertThat(risks).hasSize(2);
    assertThat(risks.getFirst()).endsWith("n7.txt and 22 more");
    assertThat(risks.getLast()).contains("Large plan", "30 files");
  }

  private static PlanDraft plan(String... files) {
    return new PlanDraft(
        "summary",
        List.of(new PlanDraft.Step("step", "description", List.of(files))),
        List.of(),
        List.of());
  }

  private static InventoryEntry file(String path) {
    return new InventoryEntry(path, 1, 0);
  }
}
