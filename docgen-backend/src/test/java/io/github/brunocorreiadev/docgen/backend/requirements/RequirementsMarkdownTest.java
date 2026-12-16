package io.github.brunocorreiadev.docgen.backend.requirements;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class RequirementsMarkdownTest {

  private static RequirementInfo requirement(
      String code, String title, String description, RequirementCategory category) {
    return new RequirementInfo(
        UUID.randomUUID(),
        UUID.randomUUID(),
        code,
        title,
        description,
        category,
        RequirementPriority.MUST,
        RequirementStatus.APPROVED,
        Instant.EPOCH,
        Instant.EPOCH);
  }

  @Test
  void groupsByCategoryInAFixedOrder() {
    String markdown =
        RequirementsMarkdown.render(
            "App",
            List.of(
                requirement("REQ-001", "Fast", "", RequirementCategory.NON_FUNCTIONAL),
                requirement("REQ-002", "Login", "Text.", RequirementCategory.FUNCTIONAL)));

    assertThat(markdown.indexOf("## Requisitos funcionais"))
        .isLessThan(markdown.indexOf("## Requisitos não funcionais"));
    assertThat(markdown).contains("| 2 | 2 | 0 |", "### REQ-002 — Login\n", "\nText.\n");
  }

  @Test
  void aDescriptionCannotBreakTheOutlineAndATitleStaysOnOneLine() {
    String markdown =
        RequirementsMarkdown.render(
            "App",
            List.of(
                requirement(
                    "REQ-001",
                    "Two\nlines",
                    "# Not a heading\nok",
                    RequirementCategory.FUNCTIONAL)));

    assertThat(markdown).contains("### REQ-001 — Two lines\n", "\\# Not a heading\nok");
    assertThat(markdown.lines().filter(line -> line.startsWith("# "))).hasSize(1);
  }

  @Test
  void anEmptyListSaysSo() {
    assertThat(RequirementsMarkdown.render("App", List.of()))
        .isEqualTo("# Requisitos — App\n\nNenhum requisito cadastrado.\n");
  }
}
