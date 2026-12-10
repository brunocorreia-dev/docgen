package io.github.brunocorreiadev.docgen.backend.operations;

import static io.github.brunocorreiadev.docgen.backend.operations.OperationState.CANCELLED;
import static io.github.brunocorreiadev.docgen.backend.operations.OperationState.FAILED;
import static io.github.brunocorreiadev.docgen.backend.operations.OperationState.PENDING;
import static io.github.brunocorreiadev.docgen.backend.operations.OperationState.RUNNING;
import static io.github.brunocorreiadev.docgen.backend.operations.OperationState.SUCCEEDED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class OperationStateTest {

  private static final Map<OperationState, Set<OperationState>> ALLOWED =
      Map.of(
          PENDING, EnumSet.of(RUNNING, FAILED, CANCELLED),
          RUNNING, EnumSet.of(SUCCEEDED, FAILED, CANCELLED),
          SUCCEEDED, EnumSet.noneOf(OperationState.class),
          FAILED, EnumSet.noneOf(OperationState.class),
          CANCELLED, EnumSet.noneOf(OperationState.class));

  @Test
  void onlyTheDocumentedTransitionsAreAllowed() {
    for (OperationState from : OperationState.values()) {
      for (OperationState to : OperationState.values()) {
        assertThat(from.canMoveTo(to))
            .as("%s -> %s", from, to)
            .isEqualTo(ALLOWED.get(from).contains(to));
      }
    }
  }

  @Test
  void finalStatesAreTheOnesWithoutSuccessors() {
    assertThat(EnumSet.allOf(OperationState.class))
        .filteredOn(OperationState::isFinal)
        .containsExactlyInAnyOrder(SUCCEEDED, FAILED, CANCELLED);
  }
}
