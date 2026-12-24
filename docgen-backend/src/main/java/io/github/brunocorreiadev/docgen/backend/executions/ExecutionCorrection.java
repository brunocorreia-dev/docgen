package io.github.brunocorreiadev.docgen.backend.executions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.util.UUID;

/** A row of {@code execution_correction}: the step a CORRECTION operation becomes if accepted. */
@Entity
@Table(name = "execution_correction")
class ExecutionCorrection {

  @Id
  @Column(name = "operation_id")
  private UUID operationId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false, length = 20)
  private CorrectionSource source;

  @Column(nullable = false, updatable = false, length = ExecutionWorkflow.MAX_SUMMARY_LENGTH)
  private String cause;

  @Column(nullable = false, updatable = false, length = 200)
  private String title;

  @Column(nullable = false, updatable = false, length = 4000)
  private String description;

  @Lob
  @Column(nullable = false, updatable = false)
  private String files;

  protected ExecutionCorrection() {}

  ExecutionCorrection(UUID operationId, CorrectionInfo correction) {
    this.operationId = operationId;
    this.source = correction.source();
    this.cause = correction.cause();
    this.title = correction.title();
    this.description = correction.description();
    this.files = ExecutionStep.write(correction.files());
  }

  UUID operationId() {
    return operationId;
  }

  CorrectionInfo toInfo() {
    return new CorrectionInfo(source, cause, title, description, ExecutionStep.read(files));
  }
}
