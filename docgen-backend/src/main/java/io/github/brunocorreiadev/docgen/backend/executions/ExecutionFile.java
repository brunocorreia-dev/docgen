package io.github.brunocorreiadev.docgen.backend.executions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
import java.util.UUID;

/** A row of {@code execution_file}. Written once, never updated. */
@Entity
@Table(name = "execution_file")
class ExecutionFile {

  @Id private UUID id;

  @Column(name = "operation_id", nullable = false)
  private UUID operationId;

  @Column(nullable = false)
  private int position;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private ChangeAction action;

  @Column(nullable = false, length = 1000)
  private String path;

  @Lob
  @Column(name = "before_text")
  private String before;

  @Column(name = "before_sha256", length = 64)
  private String beforeSha256;

  @Lob
  @Column(name = "after_text")
  private String after;

  @Column(name = "after_sha256", length = 64)
  private String afterSha256;

  /** Only for a file to delete, and only once the change set began. */
  @Column(name = "before_permissions", length = 9)
  private String beforePermissions;

  @Column(name = "lines_added", nullable = false)
  private int added;

  @Column(name = "lines_removed", nullable = false)
  private int removed;

  protected ExecutionFile() {}

  ExecutionFile(UUID operationId, int position, FileChange change) {
    this.id = UUID.randomUUID();
    this.operationId = operationId;
    this.position = position;
    this.action = change.action();
    this.path = change.path();
    this.before = change.before();
    this.beforeSha256 = change.beforeSha256();
    this.after = change.after();
    this.afterSha256 = change.afterSha256();
    UnifiedDiff diff = UnifiedDiff.of(before, after);
    this.added = diff.added();
    this.removed = diff.removed();
  }

  /** Records the permissions of a file about to be deleted, which go away with it. */
  void remember(Set<PosixFilePermission> permissions) {
    beforePermissions = PosixFilePermissions.toString(permissions);
  }

  /** What {@link #remember} recorded, or null. */
  Set<PosixFilePermission> beforePermissions() {
    return beforePermissions == null ? null : PosixFilePermissions.fromString(beforePermissions);
  }

  FileChange toChange() {
    return new FileChange(action, path, before, beforeSha256, after, afterSha256);
  }
}
