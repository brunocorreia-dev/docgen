package io.github.brunocorreiadev.docgen.backend.executions;

/** Where a step of an execution comes from (D-49). */
public enum StepOrigin {
  /** The plan the user approved. */
  PLAN,
  /** Added by DocGen after the last step of the plan, to keep the documentation true. */
  DOCUMENTATION,
  /** Added because the user accepted a correction. */
  CORRECTION
}
