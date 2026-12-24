package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.files.FileGuardian;
import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import java.util.UUID;

/**
 * What a tool may look at, for the tool calls of one step.
 *
 * <p>The inventory is taken once and shared: it is what decides which files exist for an agent, and
 * walking the repository again for each call would only make them slower.
 *
 * @param taskId the task the agent works for
 * @param maxTokens most the result's text may take
 */
record ToolContext(
    ProjectInfo project,
    UUID taskId,
    Inventory inventory,
    FileGuardian.Reader reader,
    int maxTokens) {}
