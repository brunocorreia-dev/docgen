package io.github.brunocorreiadev.docgen.desktop.chat;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.chat.ChatMessageInfo;
import io.github.brunocorreiadev.docgen.backend.chat.ChatRole;
import io.github.brunocorreiadev.docgen.backend.chat.ConversationInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.support.ViewModelTestSupport;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class ChatViewModelTest extends ViewModelTestSupport {

  private final ProjectInfo app = project("app");
  private final FakeChat backend = new FakeChat();
  private final ChatViewModel vm = new ChatViewModel(backend, shell, runner, messages);

  @Test
  void theFirstMessageStartsAConversationAndTheAnswerStreams() throws Exception {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());
    vm.inputProperty().set("What does this project do?\nIn short.");

    vm.send().get(5, TimeUnit.SECONDS);

    assertThat(vm.conversations())
        .extracting(ConversationInfo::title)
        .containsExactly("What does this project do?");
    assertThat(vm.inputProperty().get()).isEmpty();
    assertThat(vm.answeringProperty().get()).isEqualTo(backend.operation);
    backend.events.accept(new TokenEvent(backend.operation, 1, "It "));
    backend.events.accept(new TokenEvent(backend.operation, 2, "documents."));
    assertThat(vm.streamingProperty().get()).isEqualTo("It documents.");

    backend.answer("It documents.");

    eventually(() -> vm.messages().size() == 2 && vm.answeringProperty().get() == null);
    assertThat(vm.messages())
        .extracting(ChatMessageInfo::role)
        .containsExactly(ChatRole.USER, ChatRole.ASSISTANT);
    assertThat(vm.streamingProperty().get()).isEmpty();
  }

  @Test
  void theAnswerIsShownOnlyInItsOwnConversation() throws Exception {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());
    vm.inputProperty().set("First question");
    vm.send().get(5, TimeUnit.SECONDS);
    ConversationInfo answered = vm.conversationProperty().get();
    backend.events.accept(new TokenEvent(backend.operation, 1, "Part "));

    vm.newConversation();
    backend.events.accept(new TokenEvent(backend.operation, 2, "two."));

    assertThat(vm.streamingProperty().get()).isEmpty();
    vm.open(answered).get(5, TimeUnit.SECONDS);
    assertThat(vm.streamingProperty().get()).isEqualTo("Part two.");

    backend.answer("Part two.");
    eventually(() -> vm.answeringProperty().get() == null);
    assertThat(vm.streamingProperty().get()).isEmpty();
  }

  @Test
  void tokensArrivingTogetherReachTheScreenInOneUpdate() throws Exception {
    // A UI that is busy: its tasks wait in a queue until the test runs them.
    Queue<Runnable> uiTasks = new ConcurrentLinkedQueue<>();
    ChatViewModel queued =
        new ChatViewModel(backend, shell, new UiTaskRunner(background, uiTasks::add), messages);
    backend.start(app.id(), "open");
    shell.setCurrentProject(app);
    eventually(() -> runAll(uiTasks) && !queued.busyProperty().get());
    queued.inputProperty().set("Question");
    queued.send();
    eventually(() ->
        runAll(uiTasks)
            && !queued.busyProperty().get()
            && queued.answeringProperty().get() != null);
    List<String> seen = new ArrayList<>();
    queued.streamingProperty().addListener((obs, old, now) -> seen.add(now));

    for (int i = 0; i < 100; i++) {
      backend.events.accept(new TokenEvent(backend.operation, i, "x"));
    }
    runAll(uiTasks);

    // One update for the hundred tokens, not one per token.
    assertThat(seen).containsExactly("x".repeat(100));
  }

  private static boolean runAll(Queue<Runnable> tasks) {
    for (Runnable task = tasks.poll(); task != null; task = tasks.poll()) {
      task.run();
    }
    return true;
  }

  @Test
  void deletesOnlyWhenConfirmed() throws Exception {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());
    ConversationInfo existing = backend.start(app.id(), "old");
    vm.load().get(5, TimeUnit.SECONDS);
    eventually(() -> existing.equals(vm.conversationProperty().get()));

    vm.delete(false).get(5, TimeUnit.SECONDS);
    assertThat(backend.conversations).hasSize(1);

    vm.delete(true).get(5, TimeUnit.SECONDS);
    assertThat(backend.conversations).isEmpty();
    assertThat(vm.conversationProperty().get()).isNull();
  }

  @Test
  void aReloadThatEndsLateDoesNotHideTheAnswer() throws Exception {
    shell.setCurrentProject(app);
    eventually(() -> !vm.busyProperty().get());
    CompletableFuture<Void> gate = new CompletableFuture<>();
    backend.holdNextMessages(gate);
    vm.inputProperty().set("Hello");

    vm.send().get(5, TimeUnit.SECONDS);
    // The reload started by the send read only the question and is still running.
    eventually(() -> backend.held);
    backend.answer("Hi.");
    eventually(() -> vm.messages().size() == 2 && vm.answeringProperty().get() == null);

    gate.complete(null);
    eventually(() -> !vm.busyProperty().get());
    assertThat(vm.messages())
        .extracting(ChatMessageInfo::role)
        .containsExactly(ChatRole.USER, ChatRole.ASSISTANT);
  }

  @Test
  void longTitlesAreShortened() {
    assertThat(ChatViewModel.title("x".repeat(100))).hasSize(ChatViewModel.TITLE_LENGTH);
  }

  private static final class FakeChat implements ChatViewModel.Backend {
    final List<ConversationInfo> conversations = new ArrayList<>();
    final List<ChatMessageInfo> stored = new ArrayList<>();
    final UUID operation = UUID.randomUUID();
    final CompletableFuture<ChatMessageInfo> result = new CompletableFuture<>();
    volatile Consumer<StreamEvent> events;
    volatile boolean held;
    private CompletableFuture<Void> gate;
    UUID conversationId;

    void answer(String text) {
      ChatMessageInfo message = message(ChatRole.ASSISTANT, text);
      synchronized (this) {
        stored.add(message);
      }
      result.complete(message);
    }

    private ChatMessageInfo message(ChatRole role, String text) {
      return new ChatMessageInfo(
          UUID.randomUUID(),
          conversationId,
          stored.size() + 1,
          role,
          text,
          "m",
          null,
          Instant.now());
    }

    @Override
    public synchronized List<ConversationInfo> conversations(UUID projectId) {
      return List.copyOf(conversations);
    }

    @Override
    public synchronized ConversationInfo start(UUID projectId, String title) {
      ConversationInfo started =
          new ConversationInfo(UUID.randomUUID(), projectId, title, Instant.now(), Instant.now());
      conversations.add(started);
      return started;
    }

    @Override
    public synchronized void delete(UUID id) {
      conversations.removeIf(conversation -> conversation.id().equals(id));
    }

    /** Makes the next read of the messages wait for {@code gate} after taking its snapshot. */
    void holdNextMessages(CompletableFuture<Void> gate) {
      this.gate = gate;
    }

    @Override
    public List<ChatMessageInfo> messages(UUID id) {
      List<ChatMessageInfo> snapshot;
      CompletableFuture<Void> wait;
      synchronized (this) {
        snapshot = List.copyOf(stored);
        wait = gate;
        gate = null;
      }
      if (wait != null) {
        held = true;
        wait.join();
      }
      return snapshot;
    }

    @Override
    public synchronized AiTicket<ChatMessageInfo> send(
        UUID id, String text, Consumer<StreamEvent> onEvent) {
      conversationId = id;
      stored.add(message(ChatRole.USER, text));
      events = onEvent;
      return new AiTicket<>(operation, result);
    }

    @Override
    public boolean cancel(UUID operationId) {
      return true;
    }
  }
}
