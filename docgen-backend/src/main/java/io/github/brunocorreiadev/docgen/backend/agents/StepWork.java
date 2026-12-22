package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;

/**
 * One step of an approved plan, as the Executor gets it.
 *
 * @param plan the whole plan, so that the step can be seen in its place
 * @param feedback the user's words on the changes they rejected in this step, or null
 */
record StepWork(
    TaskInfo task, ProjectInfo project, PlanInfo plan, PlanInfo.Step step, String feedback) {}
