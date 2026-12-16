package io.github.brunocorreiadev.docgen.backend.requirements;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Renders REQUIREMENTS.md from the stored requirements, deterministically and without a model
 * (principle 5.1 of the vision: deterministic first). Same input, same bytes.
 */
public final class RequirementsMarkdown {

  private static final Map<RequirementCategory, String> CATEGORY =
      Map.of(
          RequirementCategory.FUNCTIONAL, "Requisitos funcionais",
          RequirementCategory.NON_FUNCTIONAL, "Requisitos não funcionais",
          RequirementCategory.CONSTRAINT, "Restrições",
          RequirementCategory.BUSINESS_RULE, "Regras de negócio");
  private static final Map<RequirementPriority, String> PRIORITY =
      Map.of(
          RequirementPriority.MUST, "Obrigatório (Must)",
          RequirementPriority.SHOULD, "Importante (Should)",
          RequirementPriority.COULD, "Desejável (Could)",
          RequirementPriority.WONT, "Fora desta versão (Won't)");
  private static final Map<RequirementStatus, String> STATUS =
      Map.of(RequirementStatus.DRAFT, "Rascunho", RequirementStatus.APPROVED, "Aprovado");
  private static final Pattern LEADING_HEADING = Pattern.compile("(?m)^(\\s{0,3})#");

  private RequirementsMarkdown() {}

  public static String render(String projectName, List<RequirementInfo> requirements) {
    StringBuilder out = new StringBuilder();
    out.append("# Requisitos — ").append(singleLine(projectName)).append("\n\n");
    if (requirements.isEmpty()) {
      out.append("Nenhum requisito cadastrado.\n");
      return out.toString();
    }
    long approved =
        requirements.stream().filter(r -> r.status() == RequirementStatus.APPROVED).count();
    out.append("| Total | Aprovados | Rascunhos |\n|---|---|---|\n")
        .append("| ")
        .append(requirements.size())
        .append(" | ")
        .append(approved)
        .append(" | ")
        .append(requirements.size() - approved)
        .append(" |\n");
    for (RequirementCategory category : RequirementCategory.values()) {
      List<RequirementInfo> inCategory =
          requirements.stream().filter(r -> r.category() == category).toList();
      if (inCategory.isEmpty()) {
        continue;
      }
      out.append("\n## ").append(CATEGORY.get(category)).append("\n");
      for (RequirementInfo requirement : inCategory) {
        out.append("\n### ")
            .append(requirement.code())
            .append(" — ")
            .append(singleLine(requirement.title()))
            .append("\n\n- **Prioridade:** ")
            .append(PRIORITY.get(requirement.priority()))
            .append("\n- **Situação:** ")
            .append(STATUS.get(requirement.status()))
            .append("\n");
        if (!requirement.description().isBlank()) {
          out.append("\n").append(body(requirement.description())).append("\n");
        }
      }
    }
    return out.toString();
  }

  private static String singleLine(String text) {
    return String.join(" ", text.strip().split("\\s+"));
  }

  /** A description cannot open headings of its own, so it never breaks the document's outline. */
  private static String body(String text) {
    return LEADING_HEADING.matcher(text.strip().replace("\r\n", "\n")).replaceAll("$1\\\\#");
  }
}
