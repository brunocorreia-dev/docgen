package io.github.brunocorreiadev.docgen.backend.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.ai.AiTestBackend;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Chat history in DocGen, answers streamed by the engine (EP08, D-21). */
class ChatServiceTest {

  @TempDir Path temp;

  @Test
  void storesTheConversationAndStreamsTheAnswer() throws IOException {
    Path repo = Files.createDirectories(temp.resolve("repo"));
    Files.writeString(
        repo.resolve("pom.xml"), "<project><artifactId>sample</artifactId></project>");
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      ProjectInfo project = backend.bean(ProjectService.class).create("Sample", repo.toString());
      ChatService chat = backend.bean(ChatService.class);
      ConversationInfo conversation = chat.start(project.id(), "Build");
      List<StreamEvent> events = new CopyOnWriteArrayList<>();

      ChatMessageInfo answer =
          chat.send(conversation.id(), "How is it built?", null, events::add)
              .result()
              .orTimeout(30, TimeUnit.SECONDS)
              .join();
      chat.send(conversation.id(), "And tested?", AiTestBackend.MODEL, null)
          .result()
          .orTimeout(30, TimeUnit.SECONDS)
          .join();

      assertThat(answer.role()).isEqualTo(ChatRole.ASSISTANT);
      assertThat(answer.model()).isEqualTo(AiTestBackend.MODEL);
      assertThat(answer.operationId()).isNotNull();
      assertThat(events).hasAtLeastOneElementOfType(TokenEvent.class);
      assertThat(chat.messages(conversation.id()))
          .extracting(ChatMessageInfo::seq, ChatMessageInfo::role)
          .containsExactly(
              org.assertj.core.groups.Tuple.tuple(1, ChatRole.USER),
              org.assertj.core.groups.Tuple.tuple(2, ChatRole.ASSISTANT),
              org.assertj.core.groups.Tuple.tuple(3, ChatRole.USER),
              org.assertj.core.groups.Tuple.tuple(4, ChatRole.ASSISTANT));
      assertThat(chat.messages(conversation.id()).getLast().content()).contains("And tested?");

      chat.rename(conversation.id(), "Build and tests");
      assertThat(chat.conversations(project.id()))
          .extracting(ConversationInfo::title)
          .containsExactly("Build and tests");
      chat.delete(conversation.id());
      assertThat(chat.conversations(project.id())).isEmpty();
    }
  }

  @Test
  void refusesEmptyMessagesAndTitles() throws IOException {
    Path repo = Files.createDirectories(temp.resolve("repo"));
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      ProjectInfo project = backend.bean(ProjectService.class).create("Sample", repo.toString());
      ChatService chat = backend.bean(ChatService.class);
      ConversationInfo conversation = chat.start(project.id(), "Chat");

      assertThatThrownBy(() -> chat.send(conversation.id(), " ", null, null))
          .isInstanceOf(IllegalArgumentException.class);
      assertThatThrownBy(() -> chat.start(project.id(), "line\nbreak"))
          .isInstanceOf(IllegalArgumentException.class);
      assertThat(chat.messages(conversation.id())).isEmpty();
    }
  }

  @Test
  void aLongConversationStaysBelowTheEngineRequestLimit() throws IOException {
    Path repo = Files.createDirectories(temp.resolve("repo"));
    Files.writeString(repo.resolve("README.md"), "# Sample\n");
    try (BackendContext backend = AiTestBackend.start(temp.resolve("data"))) {
      ProjectInfo project = backend.bean(ProjectService.class).create("Sample", repo.toString());
      ChatService chat = backend.bean(ChatService.class);
      ChatMessageRepository stored = backend.bean(ChatMessageRepository.class);
      ConversationInfo conversation = chat.start(project.id(), "Long");
      // Twelve turns of about 120 KB each: 1.4 MB of history, above the engine's 1 MiB limit.
      int seq = 0;
      for (int turn = 0; turn < 12; turn++) {
        stored.saveAndFlush(message(conversation, ++seq, ChatRole.USER, "q".repeat(20_000)));
        stored.saveAndFlush(message(conversation, ++seq, ChatRole.ASSISTANT, "a".repeat(99_000)));
      }

      ChatMessageInfo answer =
          chat.send(conversation.id(), "And now?", null, null)
              .result()
              .orTimeout(30, TimeUnit.SECONDS)
              .join();

      assertThat(answer.role()).isEqualTo(ChatRole.ASSISTANT);
      assertThat(answer.content()).contains("And now?");
    }
  }

  private static ChatMessageEntity message(
      ConversationInfo conversation, int seq, ChatRole role, String content) {
    return new ChatMessageEntity(
        UUID.randomUUID(),
        conversation.id(),
        seq,
        role,
        content,
        role == ChatRole.ASSISTANT ? AiTestBackend.MODEL : null,
        null,
        Instant.now());
  }
}
