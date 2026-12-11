package io.github.brunocorreiadev.docgen.backend.documents;

import java.util.List;
import java.util.Optional;

/**
 * What applying a version would change in the repository, shown before the user confirms.
 *
 * @param currentSha256 hash of the file there now, empty when it does not exist; pass it back to
 *     {@link DocumentService#apply} so that a file changed in the meantime is not overwritten
 * @param currentText the file there now, when it is text small enough to show
 * @param diff from the file there now (or nothing) to the version
 * @param writeAllowed whether the project allows writing into its repository
 */
public record ApplyPreview(
    DocumentVersionInfo version,
    String targetPath,
    Optional<String> currentSha256,
    Optional<String> currentText,
    List<LineDiff.Line> diff,
    boolean writeAllowed) {

  /** Whether the repository already holds exactly this version. */
  public boolean unchanged() {
    return currentSha256.isPresent() && currentSha256.get().equals(version.sha256());
  }
}
