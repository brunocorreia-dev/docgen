package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.cli.CliContext;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import io.github.brunocorreiadev.docgen.cli.output.Markdown;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * A file that the user asked a command to write, in the format of its extension.
 *
 * <p>What looks like a password or a key is left out of it. It never replaces a file. Where it goes
 * is checked before the command does its work, so that a mistake in the name does not cost a long
 * wait.
 */
final class ExportFile {

  /** Of the option {@code --export}, the same in every command that has it. */
  static final String DESCRIPTION =
      "Also write it to this new file: Markdown (.md) or JSON (.json).";

  private static final String JSON = ".json";
  private static final String MARKDOWN = ".md";

  private final Path file;
  private final boolean json;

  private ExportFile(Path file, boolean json) {
    this.file = file;
    this.json = json;
  }

  /**
   * @param given what the user typed; a relative path starts in the working directory
   */
  static ExportFile of(CliContext context, Path given) {
    Path file = context.resolve(given);
    String name = file.getFileName() == null ? "" : file.getFileName().toString();
    String lower = name.toLowerCase(Locale.ROOT);
    if (!lower.endsWith(JSON) && !lower.endsWith(MARKDOWN)) {
      throw CliException.usage(
          "The name '" + name + "' does not say the format.",
          "End it with " + MARKDOWN + " to read it, or with " + JSON + " for a program.");
    }
    if (!Files.isDirectory(file.getParent())) {
      throw CliException.notFound(
          "The folder " + file.getParent() + " does not exist.",
          "Create it first, or choose another one.");
    }
    if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
      throw exists(file);
    }
    return new ExportFile(file, lower.endsWith(JSON));
  }

  /**
   * @param document for a {@code .json} file
   * @param text for a {@code .md} file
   * @return the file
   */
  Path write(Object document, Supplier<Markdown> text) {
    String content = json ? Output.document(document) + "\n" : text.get().toString();
    try {
      Files.writeString(file, content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    } catch (FileAlreadyExistsException e) {
      throw exists(file);
    } catch (IOException e) {
      throw new CliException(
          ExitCodes.CONFLICT,
          "FILE_NOT_WRITABLE",
          "Could not write " + file + " (" + e.getClass().getSimpleName() + ").",
          "Check the permissions of the folder and the free disk space, or choose another folder.");
    }
    return file;
  }

  private static CliException exists(Path file) {
    return new CliException(
        ExitCodes.CONFLICT,
        "FILE_EXISTS",
        file + " already exists; it was left as it is.",
        "Choose another name.");
  }
}
