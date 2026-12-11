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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
  void longTitlesAreShortened() {
    assertThat(ChatViewModel.title("x".repeat(100))).hasSize(ChatViewModel.TITLE_LENGTH);
  }

  private static final class FakeChat implements ChatViewModel.Backend {
    final List<ConversationInfo> conversations = new ArrayList<>();
    final List<ChatMessageInfo> stored = new ArrayList<>();
    final UUID operation = UUID.randomUUID();
    final CompletableFuture<ChatMessageInfo> result = new CompletableFuture<>();
    volatile Consumer<StreamEvent> events;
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

    @Override
    public synchronized List<ChatMessageInfo> messages(UUID id) {
      return List.copyOf(stored);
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
