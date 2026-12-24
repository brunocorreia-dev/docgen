package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.tasks.PlanDraft;

/**
 * Why a verification failed, as a model explains it.
 *
 * @param correction what to change, or null when changing files of the project does not solve it
 */
record DiagnosisDraft(String cause, PlanDraft.Step correction) {}
