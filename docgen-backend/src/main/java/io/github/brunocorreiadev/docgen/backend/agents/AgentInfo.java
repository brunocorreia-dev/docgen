package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.UUID;

/**
 * An agent and what it is doing.
 *
 * @param currentTaskId the task it works on, or null while it is idle
 */
public record AgentInfo(AgentDefinition definition, UUID currentTaskId) {}
