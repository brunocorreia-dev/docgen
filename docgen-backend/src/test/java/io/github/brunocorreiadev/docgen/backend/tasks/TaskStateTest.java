package io.github.brunocorreiadev.docgen.backend.tasks;

import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.ANALYZING;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.APPROVED;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.CANCELLED;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.COMPLETED;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.CREATED;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.EXECUTING;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.FAILED;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.PLANNING;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.REVIEWING;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.VALIDATING;
import static io.github.brunocorreiadev.docgen.backend.tasks.TaskState.WAITING_APPROVAL;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Every origin → target pair of the 11 states, against the table of target architecture §5.2. */
class TaskStateTest {

  private static final Map<TaskState, Set<TaskState>> ALLOWED = new EnumMap<>(TaskState.class);

  static {
    ALLOWED.put(CREATED, EnumSet.of(ANALYZING, CANCELLED, FAILED));
    ALLOWED.put(ANALYZING, EnumSet.of(PLANNING, CANCELLED, FAILED));
    ALLOWED.put(PLANNING, EnumSet.of(WAITING_APPROVAL, CANCELLED, FAILED));
    ALLOWED.put(WAITING_APPROVAL, EnumSet.of(APPROVED, PLANNING, EXECUTING, CANCELLED, FAILED));
    ALLOWED.put(APPROVED, EnumSet.of(EXECUTING, CANCELLED, FAILED));
    ALLOWED.put(EXECUTING, EnumSet.of(WAITING_APPROVAL, VALIDATING, CANCELLED, FAILED));
    ALLOWED.put(VALIDATING, EnumSet.of(REVIEWING, EXECUTING, CANCELLED, FAILED));
    ALLOWED.put(REVIEWING, EnumSet.of(EXECUTING, COMPLETED, CANCELLED, FAILED));
    ALLOWED.put(COMPLETED, EnumSet.noneOf(TaskState.class));
    ALLOWED.put(FAILED, EnumSet.noneOf(TaskState.class));
    ALLOWED.put(CANCELLED, EnumSet.noneOf(TaskState.class));
  }

  @Test
  void theTableCoversEveryState() {
    assertThat(ALLOWED.keySet()).containsExactlyInAnyOrder(TaskState.values());
  }

  @Test
  void onlyTheDocumentedTransitionsAreAllowed() {
    int checked = 0;
    for (TaskState from : TaskState.values()) {
      for (TaskState to : TaskState.values()) {
        assertThat(from.canMoveTo(to))
            .as("%s -> %s", from, to)
            .isEqualTo(ALLOWED.get(from).contains(to));
        checked++;
      }
    }
    assertThat(checked).isEqualTo(121);
  }

  @Test
  void noStateMovesToItself() {
    for (TaskState state : TaskState.values()) {
      assertThat(state.canMoveTo(state)).as("%s -> %s", state, state).isFalse();
    }
  }

  @Test
  void finalStatesAreTheOnesWithoutSuccessors() {
    assertThat(EnumSet.allOf(TaskState.class))
        .filteredOn(TaskState::isFinal)
        .containsExactlyInAnyOrder(COMPLETED, FAILED, CANCELLED);
  }

  @Test
  void everyStateThatIsNotFinalCanBeCancelledOrFail() {
    for (TaskState state : TaskState.values()) {
      if (!state.isFinal()) {
        assertThat(state.successors()).as("%s", state).contains(CANCELLED, FAILED);
      }
    }
  }

  @Test
  void workingStatesAreTheOnesAnAgentRunsIn() {
    assertThat(EnumSet.allOf(TaskState.class))
        .filteredOn(TaskState::isWorking)
        .containsExactlyInAnyOrder(ANALYZING, PLANNING, EXECUTING, VALIDATING, REVIEWING);
  }

  @Test
  void onlyTheWayBackToExecutingFromValidationOrReviewIsACorrection() {
    for (TaskState from : TaskState.values()) {
      for (TaskState to : TaskState.values()) {
        boolean expected = to == EXECUTING && (from == VALIDATING || from == REVIEWING);
        assertThat(from.isCorrection(to)).as("%s -> %s", from, to).isEqualTo(expected);
      }
    }
  }

  @Test
  void everyStateCanBeReachedFromCreated() {
    Set<TaskState> reached = EnumSet.of(CREATED);
    boolean grew = true;
    while (grew) {
      Set<TaskState> next = EnumSet.copyOf(reached);
      reached.forEach(state -> next.addAll(state.successors()));
      grew = next.size() > reached.size();
      reached = next;
    }
    assertThat(reached).containsExactlyInAnyOrder(TaskState.values());
  }
}
