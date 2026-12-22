package io.github.brunocorreiadev.docgen.backend.reviews;

/** A review that cannot be asked for, or does not exist. */
public class ReviewException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  public enum Reason {
    REVIEW_NOT_FOUND,
    /** The task is not over: its own review is still to come. */
    TASK_NOT_OVER,
    /** No execution of the task changed a file. */
    NOTHING_TO_REVIEW,
    /** The last request was not answered yet. */
    REVIEW_RUNNING
  }

  private final Reason reason;

  public ReviewException(Reason reason, String message) {
    super(message);
    this.reason = reason;
  }

  public Reason reason() {
    return reason;
  }
}
