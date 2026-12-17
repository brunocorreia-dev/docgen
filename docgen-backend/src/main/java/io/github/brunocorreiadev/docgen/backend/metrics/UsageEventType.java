package io.github.brunocorreiadev.docgen.backend.metrics;

/** Closed set of privacy-safe local usability and reliability event types. */
public enum UsageEventType {
  APP_STARTED,
  ENGINE_READY,
  ENGINE_RESTARTED,
  MILESTONE_REACHED,
  DOC_GENERATED,
  DOC_EDITED,
  DOC_APPLIED,
  DOC_EXPORTED,
  REQ_REVIEW_DONE,
  REQ_SUGGESTION_ACCEPTED,
  REQ_DOC_RENDERED,
  USER_FRICTION
}
