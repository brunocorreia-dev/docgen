package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.List;

/**
 * What a {@code CORRECTION} operation asks the user to accept: one more step (D-49).
 *
 * @param cause what is wrong, written by a model
 * @param title title of the step it becomes
 * @param description what the step will do
 * @param files the files it means to change; the diff the user approves later is what counts
 */
public record CorrectionInfo(
    CorrectionSource source, String cause, String title, String description, List<String> files) {

  public CorrectionInfo {
    files = List.copyOf(files);
  }
}
