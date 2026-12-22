package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.UUID;

/**
 * Published when an approval stops being pending, inside the transaction of the decision: what the
 * approval was about changes with it, or not at all.
 *
 * @param version what the user named: the plan's version or the operation's number
 * @param decision {@code APPROVED}, {@code REJECTED} or {@code WITHDRAWN}
 * @param comment the user's words on a rejection, or null
 */
public record ApprovalDecided(
    UUID taskId, ApprovalKind kind, int version, ApprovalState decision, String comment) {}
