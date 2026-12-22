package io.github.brunocorreiadev.docgen.backend.memory;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A row of the note catalog (D-45). Package-private: only {@link NoteInfo} and {@link NoteDetail}
 * leave the Core. One row per note, wherever its content is kept; for a vault note the row also
 * holds a copy of the body, so that search and snippets never read the disk.
 */
@Entity
@Table(name = "memory_note")
class MemoryNote {

  @Id private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private NoteStore store;

  @Column(name = "source_id")
  private UUID sourceId;

  @Column(length = 1000)
  private String path;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private NoteState state;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private MemoryCategory category;

  @Column(name = "project_id")
  private UUID projectId;

  @Column(nullable = false, length = NoteText.MAX_TITLE_LENGTH)
  private String title;

  @Column(name = "title_key", nullable = false, length = NoteText.MAX_TITLE_LENGTH)
  private String titleKey;

  @Lob
  @Column(nullable = false)
  private String body;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 10)
  private NoteOrigin origin;

  @Column(name = "task_id")
  private UUID taskId;

  @Column(nullable = false)
  private boolean managed;

  @Column(name = "written_hash", length = 64)
  private String writtenHash;

  @Column(name = "body_hash", nullable = false, length = 64)
  private String bodyHash;

  @Column(name = "file_hash", length = 64)
  private String fileHash;

  @Column(name = "file_size")
  private Long fileSize;

  @Column(name = "file_modified")
  private Instant fileModified;

  @Column(name = "revision_of")
  private UUID revisionOf;

  @Column(name = "base_hash", length = 64)
  private String baseHash;

  @Column(name = "term_count", nullable = false)
  private int termCount;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version private long version;

  protected MemoryNote() {}

  private MemoryNote(UUID id, NoteState state, NoteOrigin origin, UUID taskId, Instant now) {
    this.id = Objects.requireNonNull(id, "id");
    this.state = state;
    this.origin = origin;
    this.taskId = taskId;
    this.createdAt = now;
    this.updatedAt = now;
  }

  /** A note DocGen writes, kept in the database until a provider places it elsewhere. */
  static MemoryNote managed(
      UUID id, NoteState state, NoteContent content, NoteOrigin origin, UUID taskId, Instant now) {
    if (origin == NoteOrigin.EXTERNAL) {
      throw new IllegalArgumentException("A managed note has an author inside DocGen");
    }
    MemoryNote note = new MemoryNote(id, state, origin, taskId, now);
    note.store = NoteStore.INTERNAL;
    note.managed = true;
    note.content(content);
    note.writtenHash = note.bodyHash;
    return note;
  }

  /**
   * A note DocGen wrote that a scan finds in the vault without a row: after the vault is connected
   * again, or when a commit failed after the file was written. The caller sets its content with
   * {@link #found} and its file with {@link #placedIn}.
   */
  static MemoryNote adopted(UUID id, NoteOrigin origin, UUID taskId, Instant created, Instant now) {
    if (origin == NoteOrigin.EXTERNAL) {
      throw new IllegalArgumentException("A managed note has an author inside DocGen");
    }
    MemoryNote note = new MemoryNote(id, NoteState.ACTIVE, origin, taskId, now);
    note.createdAt = created;
    note.managed = true;
    return note;
  }

  /** A note found in the vault that DocGen did not write: indexed, never rewritten. */
  static MemoryNote external(UUID id, NoteStore store, UUID sourceId, Instant now) {
    MemoryNote note = new MemoryNote(id, NoteState.ACTIVE, NoteOrigin.EXTERNAL, null, now);
    note.store = store;
    note.sourceId = sourceId;
    note.managed = false;
    return note;
  }

  /** Title, body and what follows from them; the caller has checked the text. */
  void content(NoteContent content) {
    this.category = content.category();
    this.projectId = content.projectId();
    this.title = content.title();
    this.titleKey = NoteText.titleKey(content.title());
    this.body = content.body();
    this.bodyHash = NoteText.bodyHash(content.body());
  }

  /** Content read from a file DocGen does not manage, or from a managed one the user changed. */
  void found(MemoryCategory category, UUID projectId, String title, String body, String written) {
    this.category = category;
    this.projectId = projectId;
    this.title = title;
    this.titleKey = NoteText.titleKey(title);
    this.body = body;
    this.bodyHash = NoteText.bodyHash(body);
    this.writtenHash = written;
  }

  /** Records that DocGen wrote the current body itself. */
  void written() {
    this.writtenHash = bodyHash;
  }

  /** Where the content now lives, for a note a provider placed or found in a file. */
  void placedIn(NoteStore store, UUID sourceId, String path, FileFacts file) {
    this.store = store;
    this.sourceId = sourceId;
    this.path = path;
    if (file == null) {
      this.fileHash = null;
      this.fileSize = null;
      this.fileModified = null;
    } else {
      this.fileHash = file.sha256();
      this.fileSize = file.size();
      this.fileModified = file.modified();
    }
  }

  void activate() {
    this.state = NoteState.ACTIVE;
    this.revisionOf = null;
    this.baseHash = null;
  }

  void revisionOf(UUID target, String baseHash) {
    this.revisionOf = target;
    this.baseHash = baseHash;
  }

  void termCount(int termCount) {
    this.termCount = termCount;
  }

  void touched(Instant now) {
    this.updatedAt = now;
  }

  /** Whether the user changed the body outside DocGen since DocGen last wrote it. */
  boolean editedOutside() {
    return managed && writtenHash != null && !writtenHash.equals(bodyHash);
  }

  UUID id() {
    return id;
  }

  NoteStore store() {
    return store;
  }

  UUID sourceId() {
    return sourceId;
  }

  String path() {
    return path;
  }

  NoteState state() {
    return state;
  }

  MemoryCategory category() {
    return category;
  }

  UUID projectId() {
    return projectId;
  }

  String title() {
    return title;
  }

  String titleKey() {
    return titleKey;
  }

  String body() {
    return body;
  }

  NoteOrigin origin() {
    return origin;
  }

  UUID taskId() {
    return taskId;
  }

  boolean isManaged() {
    return managed;
  }

  String writtenHash() {
    return writtenHash;
  }

  String bodyHash() {
    return bodyHash;
  }

  String fileHash() {
    return fileHash;
  }

  Long fileSize() {
    return fileSize;
  }

  Instant fileModified() {
    return fileModified;
  }

  UUID revisionOf() {
    return revisionOf;
  }

  String baseHash() {
    return baseHash;
  }

  int termCount() {
    return termCount;
  }

  Instant createdAt() {
    return createdAt;
  }

  Instant updatedAt() {
    return updatedAt;
  }

  NoteContent contentOf() {
    return new NoteContent(category, projectId, title, body);
  }
}
