package io.github.brunocorreiadev.docgen.backend.agents;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What an agent knows about its task, kept within the model's window.
 *
 * <p>Built again for each run, never stored (D-47): what is on disk now matters more than what was
 * there when the task began. It has a base, gathered by the Orchestrator, and a history, which
 * grows with every tool call. When both no longer fit, the oldest tool results go first, because
 * the model already used them and can ask again; then the base, from its end.
 *
 * <p>Used by one thread.
 */
final class TaskContext {

  /** Items one request may carry, the engine contract's limit. */
  private static final int MAX_ITEMS = 200;

  /** Below this not even one short tool result fits. */
  private static final int MIN_BUDGET = 300;

  private final int budget;
  private final Map<String, Object> references;
  private final List<ContextItem> base;
  private final List<ContextItem> history = new ArrayList<>();

  /**
   * @param budget tokens all items may take together
   * @param base what was gathered before the first step, the most important first
   * @param references where {@code base} came from, without its text: what a checkpoint keeps
   * @throws AgentFailure when the user's words alone fill the window
   */
  TaskContext(int budget, List<ContextItem> base, Map<String, Object> references) {
    if (budget < MIN_BUDGET) {
      throw new AgentFailure(
          AgentFailure.CONTEXT_TOO_SMALL,
          "the request does not fit the model's context window; choose a larger window or write a"
              + " shorter request");
    }
    this.budget = budget;
    this.base = new ArrayList<>(base);
    this.references = Map.copyOf(references);
    fit();
  }

  Map<String, Object> references() {
    return references;
  }

  List<ContextItem> items() {
    List<ContextItem> items = new ArrayList<>(base);
    items.addAll(history);
    return items;
  }

  /** Room for the text of one tool result: a step's three calls together leave most of the base. */
  int resultTokens() {
    return Math.clamp(budget / 5, 60, 4_000);
  }

  void add(ContextItem item) {
    history.add(item);
    fit();
  }

  private void fit() {
    while (tokens() > budget || base.size() + history.size() > MAX_ITEMS) {
      if (!dropOldestResult() && !dropLastOfBase() && !dropOldestOfHistory()) {
        return;
      }
    }
  }

  private int tokens() {
    return base.stream().mapToInt(ContextItem::tokens).sum()
        + history.stream().mapToInt(ContextItem::tokens).sum();
  }

  /**
   * Puts a notice in the place of the oldest result, so that the model knows it saw something
   * there. The newest result always stays: it is what the model just asked for.
   */
  private boolean dropOldestResult() {
    int results = 0;
    int oldest = -1;
    for (int i = 0; i < history.size(); i++) {
      if (history.get(i).kind() == ContextItem.Kind.TOOL_RESULT) {
        results++;
        oldest = oldest < 0 ? i : oldest;
      }
    }
    if (results < 2) {
      return false;
    }
    String title = history.get(oldest).title();
    ContextItem notice =
        new ContextItem(
            ContextItem.Kind.NOTICE, title, "This result was removed to make room. Ask again.");
    if (notice.tokens() < history.get(oldest).tokens()) {
      history.set(oldest, notice);
    } else {
      history.remove(oldest);
    }
    return true;
  }

  private boolean dropLastOfBase() {
    if (base.isEmpty()) {
      return false;
    }
    base.removeLast();
    return true;
  }

  private boolean dropOldestOfHistory() {
    if (history.size() < 2) {
      return false;
    }
    history.removeFirst();
    return true;
  }
}
