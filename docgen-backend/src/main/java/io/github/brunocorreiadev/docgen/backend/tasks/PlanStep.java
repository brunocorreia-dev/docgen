package io.github.brunocorreiadev.docgen.backend.tasks;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.util.UUID;

/** One step of a plan version. */
@Entity
@Table(name = "plan_step")
class PlanStep {

  @Id private UUID id;

  @Column(name = "plan_id", nullable = false)
  private UUID planId;

  @Column(name = "step_index", nullable = false)
  private int index;

  @Column(nullable = false, length = TaskWorkflow.MAX_STEP_TITLE_LENGTH)
  private String title;

  @Column(nullable = false, length = TaskWorkflow.MAX_TEXT_LENGTH)
  private String description;

  /** JSON array of repository-relative paths. */
  @Lob
  @Column(nullable = false)
  private String files;

  protected PlanStep() {}

  PlanStep(UUID planId, int index, String title, String description, String files) {
    this.id = UUID.randomUUID();
    this.planId = planId;
    this.index = index;
    this.title = title;
    this.description = description;
    this.files = files;
  }

  int index() {
    return index;
  }

  String title() {
    return title;
  }

  String description() {
    return description;
  }

  String files() {
    return files;
  }
}
