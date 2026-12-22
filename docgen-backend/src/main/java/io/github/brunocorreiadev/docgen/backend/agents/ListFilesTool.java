package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * The files of one folder. Only what the guardian allows is listed: the model learns how many paths
 * were left out, not their names, because the name of an ignored file is already information.
 */
@Component
class ListFilesTool implements AgentTool {

  @Override
  public String name() {
    return "list_files";
  }

  @Override
  public String description() {
    return "Lists the files and folders directly inside a folder of the project. Argument: the"
        + " folder's path, or nothing for the project's root.";
  }

  @Override
  public AgentCapability capability() {
    return AgentCapability.READ_FILES;
  }

  @Override
  public ToolResult run(ToolContext context, String argument) {
    String folder = ToolText.path(argument);
    String prefix = folder.isEmpty() ? "" : folder + "/";
    Map<String, Integer> folders = new TreeMap<>();
    List<String> files = new ArrayList<>();
    for (InventoryEntry entry : context.inventory().files()) {
      if (!entry.path().startsWith(prefix)) {
        continue;
      }
      String rest = entry.path().substring(prefix.length());
      int slash = rest.indexOf('/');
      if (slash < 0) {
        files.add(prefix + rest + " (" + entry.size() + " bytes)");
      } else {
        folders.merge(prefix + rest.substring(0, slash + 1), 1, Integer::sum);
      }
    }
    if (files.isEmpty() && folders.isEmpty()) {
      throw new ToolFailure("no readable file in \"" + folder + "\"");
    }
    List<String> lines = new ArrayList<>();
    folders.forEach((path, count) -> lines.add(path + " (" + count + " files)"));
    lines.addAll(files);
    long hidden =
        context.inventory().excluded().stream()
            .filter(entry -> entry.path().startsWith(prefix))
            .count();
    String note = hidden == 0 ? "" : hidden + " ignored or sensitive path(s) are not shown.\n";
    ToolText.Cut cut = ToolText.lines(lines, context.maxTokens() - ToolText.tokens(note));
    return new ToolResult(
        note + cut.text(),
        (folder.isEmpty() ? "project root" : folder)
            + ": "
            + folders.size()
            + " folder(s), "
            + files.size()
            + " file(s)");
  }
}
