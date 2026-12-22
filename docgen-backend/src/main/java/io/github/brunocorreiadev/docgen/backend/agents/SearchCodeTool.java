package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetQuery;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetResult;
import io.github.brunocorreiadev.docgen.backend.knowledge.SnippetService;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** The snippets of the project that best match some words (D-46). */
@Component
class SearchCodeTool implements AgentTool {

  private static final int MAX_SNIPPETS = 6;

  private final SnippetService snippets;

  SearchCodeTool(SnippetService snippets) {
    this.snippets = snippets;
  }

  @Override
  public String name() {
    return "search_code";
  }

  @Override
  public String description() {
    return "Finds the parts of the project's files that best match some words, such as names of"
        + " classes or functions. Argument: the words.";
  }

  @Override
  public AgentCapability capability() {
    return AgentCapability.SEARCH_CODE;
  }

  @Override
  public ToolResult run(ToolContext context, String argument) {
    SnippetResult found;
    try {
      found =
          snippets.search(
              new SnippetQuery(
                  context.project().id(),
                  TaskText.truncate(argument, SnippetQuery.MAX_TEXT_LENGTH),
                  MAX_SNIPPETS,
                  Math.clamp(
                      context.maxTokens(), SnippetQuery.MIN_TOKENS, SnippetQuery.MAX_TOKENS)));
    } catch (KnowledgeException e) {
      if (e.reason() == KnowledgeException.Reason.INVALID_QUERY) {
        throw new ToolFailure("the argument has no word to look for");
      }
      throw e;
    }
    List<SnippetResult.Snippet> hits = found.snippets();
    if (hits.isEmpty()) {
      return new ToolResult("Nothing matches these words.", "no match");
    }
    String text =
        hits.stream()
            .map(
                hit -> hit.path() + ":" + hit.startLine() + "-" + hit.endLine() + "\n" + hit.text())
            .collect(Collectors.joining("\n\n"));
    return new ToolResult(
        ToolText.cut(text, context.maxTokens()),
        hits.size()
            + " snippet(s) in "
            + hits.stream().map(SnippetResult.Snippet::path).distinct().count()
            + " file(s)");
  }
}
