package io.github.brunocorreiadev.docgen.backend.workspace;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;

/** A project: a name and the user's repository it points to. DocGen never owns the repository. */
@Entity
@Table(name = "project")
class Project {

  @Id private UUID id;

  @Column(nullable = false, length = 100)
  private String name;

  @Column(name = "repository_path", nullable = false, length = 4096)
  private String repositoryPath;

  @Column(name = "repository_write_allowed", nullable = false)
  private boolean repositoryWriteAllowed;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version private long version;

  protected Project() {}

  Project(UUID id, String name, String repositoryPath, Instant now) {
    this.id = id;
    this.name = name;
    this.repositoryPath = repositoryPath;
    this.repositoryWriteAllowed = false; // writing to the repository is opt-in (threat model)
    this.createdAt = now;
    this.updatedAt = now;
  }

  void rename(String newName, Instant now) {
    this.name = newName;
    this.updatedAt = now;
  }

  void allowRepositoryWrite(boolean allowed, Instant now) {
    this.repositoryWriteAllowed = allowed;
    this.updatedAt = now;
  }

  ProjectInfo toInfo() {
    return new ProjectInfo(
        id,
        name,
        java.nio.file.Path.of(repositoryPath),
        repositoryWriteAllowed,
        createdAt,
        updatedAt);
  }

  UUID id() {
    return id;
  }

  String repositoryPath() {
    return repositoryPath;
  }
}
