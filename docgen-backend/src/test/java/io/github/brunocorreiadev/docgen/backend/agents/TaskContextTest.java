package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.agents.ContextItem.Kind;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The context always fits the window, and loses first what the model can ask for again. */
class TaskContextTest {

  private static final ContextItem MAP = new ContextItem(Kind.PROJECT, "map", "x".repeat(400));
  private static final ContextItem CODE = new ContextItem(Kind.SNIPPET, "code", "y".repeat(400));

  @Test
  void theOldestToolResultGivesItsPlaceToANotice() {
    TaskContext context = new TaskContext(700, List.of(MAP, CODE), Map.of());

    context.add(result("first"));
    context.add(result("second"));
    assertThat(titles(context)).containsExactly("map", "code", "first", "second");
    context.add(result("third"));

    assertThat(tokens(context)).isLessThanOrEqualTo(700);
    assertThat(titles(context)).containsExactly("map", "code", "first", "second", "third");
    assertThat(context.items().get(2))
        .satisfies(item -> {
          assertThat(item.kind()).isEqualTo(Kind.NOTICE);
          assertThat(item.content()).contains("removed");
        });
    assertThat(context.items().getLast().kind()).isEqualTo(Kind.TOOL_RESULT);
  }

  @Test
  void theBaseGoesFromItsEndWhenTheResultsAreNotEnough() {
    TaskContext context = new TaskContext(300, List.of(MAP, CODE), Map.of());
    assertThat(titles(context)).containsExactly("map", "code");

    context.add(result("only"));

    assertThat(titles(context)).containsExactly("map", "only");
    assertThat(tokens(context)).isLessThanOrEqualTo(300);
  }

  @Test
  void neverCarriesMoreItemsThanTheContractAllows() {
    TaskContext context = new TaskContext(100_000, List.of(MAP), Map.of());
    for (int i = 0; i < 250; i++) {
      context.add(new ContextItem(Kind.NOTICE, "n" + i, "text"));
    }
    assertThat(context.items()).hasSizeLessThanOrEqualTo(200);
    assertThat(context.items().getLast().title()).isEqualTo("n249");
  }

  @Test
  void aWindowWithoutRoomIsAFailureWithACode() {
    assertThatThrownBy(() -> new TaskContext(-5, List.of(), Map.of()))
        .isInstanceOfSatisfying(
            AgentFailure.class,
            e -> assertThat(e.code()).isEqualTo(AgentFailure.CONTEXT_TOO_SMALL));
  }

  @Test
  void theBudgetIsTheEngines() {
    assertThat(ContextBudget.input(8192)).isEqualTo(8192 - 2867);
    assertThat(ContextBudget.input(2048)).isEqualTo(1024);
    assertThat(ContextBudget.input(1024)).isEqualTo(256);
  }

  private static ContextItem result(String title) {
    return new ContextItem(Kind.TOOL_RESULT, title, "z".repeat(600));
  }

  private static List<String> titles(TaskContext context) {
    return context.items().stream().map(ContextItem::title).toList();
  }

  private static int tokens(TaskContext context) {
    return context.items().stream().mapToInt(ContextItem::tokens).sum();
  }
}
