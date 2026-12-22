package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.files.ContextPackage.PackagedFile;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Part of one file, read by the guardian: only a path of the inventory opens, secrets are already
 * replaced, and a refused file answers the same as one that does not exist.
 */
@Component
class ReadFileTool implements AgentTool {

  /** {@code path} or {@code path:120}. The number is short, so it always fits an int. */
  private static final Pattern FROM_LINE = Pattern.compile("(.+):([0-9]{1,7})");

  @Override
  public String name() {
    return "read_file";
  }

  @Override
  public String description() {
    return "Reads a text file of the project, as much as fits. Argument: the file's path, or"
        + " path:N to start at line N.";
  }

  @Override
  public AgentCapability capability() {
    return AgentCapability.READ_FILES;
  }

  @Override
  public ToolResult run(ToolContext context, String argument) {
    String path = argument.strip();
    int first = 1;
    Matcher matcher = FROM_LINE.matcher(path);
    if (matcher.matches()) {
      path = matcher.group(1);
      first = Math.max(1, Integer.parseInt(matcher.group(2)));
    }
    path = ToolText.path(path);
    String wanted = path;
    PackagedFile file =
        context
            .reader()
            .read(path)
            .orElseThrow(() ->
                new ToolFailure(
                    "\"" + wanted + "\" does not exist, is not text or may not be read"));
    List<String> lines = file.content().lines().toList();
    if (lines.isEmpty()) {
      return new ToolResult("The file is empty.", path + ": empty");
    }
    if (first > lines.size()) {
      throw new ToolFailure("\"" + path + "\" has only " + lines.size() + " lines");
    }
    // Room for the header line below, whatever the numbers in it.
    ToolText.Cut cut =
        ToolText.lines(lines.subList(first - 1, lines.size()), context.maxTokens() - 24);
    int last = first + cut.lines() - 1;
    String header = "Lines " + first + " to " + last + " of " + lines.size() + ".";
    if (last < lines.size() && cut.lines() > 0) {
      header += " For more, read_file with :" + (last + 1) + " after the path.";
    }
    return new ToolResult(header + "\n" + cut.text(), path + ": lines " + first + " to " + last);
  }
}
