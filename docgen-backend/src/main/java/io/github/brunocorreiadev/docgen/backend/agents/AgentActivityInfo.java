package io.github.brunocorreiadev.docgen.backend.agents;

import java.time.Instant;

/**
 * One line of what the agents did on a task.
 *
 * @param sequence position in the task's activity, from 1
 * @param tool for {@link ActivityKind#TOOL}, the name the model used; it may name no real tool
 * @param outcome for {@link ActivityKind#TOOL}; null otherwise
 * @param summary one line, possibly with text a model wrote: untrusted, to show as text only
 */
public record AgentActivityInfo(
    int sequence,
    String agentId,
    ActivityKind kind,
    String tool,
    ToolOutcome outcome,
    String summary,
    Instant at) {}
