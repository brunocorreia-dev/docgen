package io.github.brunocorreiadev.docgen.backend.agents;

import org.springframework.stereotype.Component;

/** The notes of the memory that best match some words: this project's and the global ones. */
@Component
class SearchMemoryTool implements AgentTool {

  private final ProjectNotes notes;

  SearchMemoryTool(ProjectNotes notes) {
    this.notes = notes;
  }

  @Override
  public String name() {
    return "search_memory";
  }

  @Override
  public String description() {
    return "Finds notes about this project and the developer's preferences: decisions,"
        + " conventions, known problems. Argument: the words to look for.";
  }

  @Override
  public AgentCapability capability() {
    return AgentCapability.SEARCH_MEMORY;
  }

  @Override
  public ToolResult run(ToolContext context, String argument) {
    var found = notes.find(context.project().id(), context.taskId(), argument, context.maxTokens());
    if (found.isEmpty()) {
      return new ToolResult("No note matches these words.", "no match");
    }
    StringBuilder text = new StringBuilder();
    for (ProjectNotes.Note note : found) {
      text.append(text.isEmpty() ? "" : "\n\n").append(note.title()).append('\n');
      text.append(note.body());
    }
    return new ToolResult(
        ToolText.cut(text.toString(), context.maxTokens()), found.size() + " note(s)");
  }
}
