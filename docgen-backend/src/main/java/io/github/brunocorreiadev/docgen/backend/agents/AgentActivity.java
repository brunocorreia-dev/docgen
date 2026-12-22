package io.github.brunocorreiadev.docgen.backend.agents;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** A row of {@code agent_activity}. Written once, never updated. */
@Entity
@Table(name = "agent_activity")
class AgentActivity {

  static final int MAX_SUMMARY_LENGTH = 500;
  static final int MAX_TOOL_LENGTH = 40;

  @Id private UUID id;

  @Column(name = "task_id", nullable = false)
  private UUID taskId;

  @Column(nullable = false)
  private int sequence;

  @Column(name = "agent_id", nullable = false, length = 40)
  private String agentId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, length = 20)
  private ActivityKind kind;

  @Column(length = MAX_TOOL_LENGTH)
  private String tool;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private ToolOutcome outcome;

  @Column(nullable = false, length = MAX_SUMMARY_LENGTH)
  private String summary;

  @Column(name = "occurred_at", nullable = false)
  private Instant occurredAt;

  protected AgentActivity() {}

  AgentActivity(
      UUID taskId,
      int sequence,
      String agentId,
      ActivityKind kind,
      String tool,
      ToolOutcome outcome,
      String summary,
      Instant occurredAt) {
    this.id = UUID.randomUUID();
    this.taskId = taskId;
    this.sequence = sequence;
    this.agentId = agentId;
    this.kind = kind;
    this.tool = tool;
    this.outcome = outcome;
    this.summary = summary;
    this.occurredAt = occurredAt;
  }

  int sequence() {
    return sequence;
  }

  AgentActivityInfo toInfo() {
    return new AgentActivityInfo(sequence, agentId, kind, tool, outcome, summary, occurredAt);
  }
}
