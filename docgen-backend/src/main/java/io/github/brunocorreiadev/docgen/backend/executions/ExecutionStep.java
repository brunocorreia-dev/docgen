package io.github.brunocorreiadev.docgen.backend.executions;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** A row of {@code execution_step}: how far one step is, of the plan or added after it. */
@Entity
@Table(name = "execution_step")
class ExecutionStep {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

  @Id private UUID id;

  @Column(name = "execution_id", nullable = false, updatable = false)
  private UUID executionId;

  @Column(name = "step_index", nullable = false, updatable = false)
  private int index;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false, length = 20)
  private StepOrigin origin;

  @Column(nullable = false, updatable = false, length = 200)
  private String title;

  @Column(updatable = false, length = 4000)
  private String description;

  @Lob
  @Column(updatable = false)
  private String files;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private StepState state;

  @Column(nullable = false)
  private boolean answered;

  @Column(length = ExecutionWorkflow.MAX_SUMMARY_LENGTH)
  private String summary;

  @Column(name = "started_at")
  private Instant startedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  protected ExecutionStep() {}

  /** A step of the plan, which keeps its text. */
  ExecutionStep(UUID executionId, int index, String title) {
    this(executionId, index, StepOrigin.PLAN, title);
  }

  private ExecutionStep(UUID executionId, int index, StepOrigin origin, String title) {
    this.id = UUID.randomUUID();
    this.executionId = executionId;
    this.index = index;
    this.origin = origin;
    this.title = title;
    this.state = StepState.PENDING;
  }

  static ExecutionStep added(
      UUID executionId,
      int index,
      StepOrigin origin,
      String title,
      String description,
      List<String> files) {
    ExecutionStep step = new ExecutionStep(executionId, index, origin, title);
    step.description = description;
    step.files = write(files);
    return step;
  }

  static String write(List<String> values) {
    return JSON.writeValueAsString(values);
  }

  static List<String> read(String values) {
    return values == null ? List.of() : JSON.readValue(values, STRINGS);
  }

  void start(Instant now) {
    state = StepState.RUNNING;
    if (startedAt == null) {
      startedAt = now;
    }
    finishedAt = null;
  }

  void finish(StepState end, Instant now) {
    state = end;
    finishedAt = now;
  }

  void answer(String summary) {
    this.summary = summary;
    this.answered = true;
  }

  /** The answer no longer stands: the Executor is asked again. */
  void askAgain() {
    answered = false;
  }

  int index() {
    return index;
  }

  StepOrigin origin() {
    return origin;
  }

  String title() {
    return title;
  }

  StepState state() {
    return state;
  }

  boolean answered() {
    return answered;
  }

  StepInfo toInfo() {
    return new StepInfo(
        index, origin, title, description, read(files), state, summary, startedAt, finishedAt);
  }
}
