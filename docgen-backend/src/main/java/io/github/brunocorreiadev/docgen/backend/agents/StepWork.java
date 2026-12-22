package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.executions.StepOrigin;
import io.github.brunocorreiadev.docgen.backend.tasks.PlanInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;

/**
 * One step of an execution, as the agent that carries it out gets it.
 *
 * @param plan the whole plan, so that the step can be seen in its place
 * @param step from the plan, or added to the execution later (D-49)
 * @param totalSteps steps of the execution now, the added ones included
 * @param feedback the user's words on the changes they rejected in this step, or null
 */
record StepWork(
    TaskInfo task,
    ProjectInfo project,
    PlanInfo plan,
    PlanInfo.Step step,
    StepOrigin origin,
    int totalSteps,
    String feedback) {

  StepWork answering(String words) {
    return new StepWork(task, project, plan, step, origin, totalSteps, words);
  }
}
