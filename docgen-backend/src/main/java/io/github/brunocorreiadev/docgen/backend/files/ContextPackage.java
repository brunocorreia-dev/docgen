package io.github.brunocorreiadev.docgen.backend.files;

import java.util.List;

/**
 * File contents that may be sent to the engine (D-05), and the report of what was and was not
 * included (EP05-T06). The report is shown to the user and stored with the operation.
 */
public record ContextPackage(List<PackagedFile> files, Report report) {

  public ContextPackage {
    files = List.copyOf(files);
  }

  /**
   * A file read, checked and redacted.
   *
   * @param path relative to the project root, with {@code /} as separator
   * @param content UTF-8 text with secrets replaced
   * @param redactions values replaced by {@link SecretRedactor}
   */
  public record PackagedFile(String path, String content, int redactions) {}

  /** A file in the package, as listed in the report. */
  public record IncludedFile(String path, long bytes, int redactions) {}

  /**
   * @param included files sent, in the order they are sent
   * @param excluded files and directories left out, with the reason
   * @param bytes UTF-8 bytes of the included contents
   * @param truncated whether a limit left readable files out
   */
  public record Report(
      List<IncludedFile> included, List<ExcludedEntry> excluded, long bytes, boolean truncated) {

    public Report {
      included = List.copyOf(included);
      excluded = List.copyOf(excluded);
    }

    public int redactions() {
      return included.stream().mapToInt(IncludedFile::redactions).sum();
    }
  }
}
