package io.github.brunocorreiadev.docgen.backend.tasks;

/**
 * A plan the user rejected and why.
 *
 * @param comment the user's words: an instruction for the next version, unlike the plan itself,
 *     which a model wrote
 */
public record PlanRejection(PlanInfo plan, String comment) {}
