package io.github.brunocorreiadev.docgen.desktop.chat;

import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.chat.ChatMessageInfo;
import io.github.brunocorreiadev.docgen.backend.chat.ConversationInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.TokenEvent;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.shell.ShellViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.AsyncViewModel;
import io.github.brunocorreiadev.docgen.desktop.ui.Latest;
import io.github.brunocorreiadev.docgen.desktop.ui.UiTaskRunner;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/**
 * The chat area (EP08): conversations about the current project, answers streamed as the model
 * writes them, and cancellation. Answers are shown with the safe Markdown view.
 */
public final class ChatViewModel extends AsyncViewModel {

  /** Longest automatic title taken from the first message. */
  static final int TITLE_LENGTH = 60;

  /** What this area needs from the backend; {@code ChatService} in the app. */
  public interface Backend {
    List<ConversationInfo> conversations(UUID projectId);

    ConversationInfo start(UUID projectId, String title);

    void delete(UUID conversationId);

    List<ChatMessageInfo> messages(UUID conversationId);

    AiTicket<ChatMessageInfo> send(UUID conversationId, String text, Consumer<StreamEvent> onEvent);

    boolean cancel(UUID operationId);
  }

  private final Backend backend;
  private final ShellViewModel shell;

  private final ObservableList<ConversationInfo> conversations =
      FXCollections.observableArrayList();
  private final ObjectProperty<ConversationInfo> conversation =
      new SimpleObjectProperty<>(this, "conversation");
  private final ObservableList<ChatMessageInfo> chatMessages = FXCollections.observableArrayList();
  private final StringProperty streaming = new SimpleStringProperty(this, "streaming", "");
  private final StringProperty input = new SimpleStringProperty(this, "input", "");
  private final ObjectProperty<UUID> answering = new SimpleObjectProperty<>(this, "answering");
  private final Latest conversationLoads = new Latest();
  private final Latest messageLoads = new Latest();

  // The answer being written, on the UI thread: shown only while its conversation is open, and
  // kept, so that going back to that conversation shows it again.
  private UUID answeredConversation;
  private final StringBuilder answerSoFar = new StringBuilder();

  // Tokens that arrived on the lane's thread and are not on the UI yet. A single UI task takes
  // all of them, however many came, instead of one task and one copy of the answer per token.
  private final Object pendingLock = new Object();
  private final StringBuilder pendingTokens = new StringBuilder();
  private UUID pendingConversation;
  private boolean flushScheduled;

  public ChatViewModel(
      Backend backend, ShellViewModel shell, UiTaskRunner runner, Messages messages) {
    super(runner, messages);
    this.backend = Objects.requireNonNull(backend, "backend");
    this.shell = Objects.requireNonNull(shell, "shell");
    shell.currentProjectProperty().addListener((obs, old, now) -> load());
  }

  /** Reads the current project's conversations and opens the newest. */
  public CompletableFuture<Void> load() {
    ProjectInfo project = shell.currentProject();
    long load = conversationLoads.start();
    if (project == null) {
      conversations.clear();
      open(null);
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> backend.conversations(project.id()),
        list -> {
          // Dropped when the user moved to another project meanwhile.
          if (conversationLoads.isLatest(load) && project.equals(shell.currentProject())) {
            conversations.setAll(list);
            open(list.isEmpty() ? null : list.getFirst());
          }
        });
  }

  public CompletableFuture<Void> open(ConversationInfo chosen) {
    conversation.set(chosen);
    showAnswerSoFar();
    if (chosen == null) {
      chatMessages.clear();
      return CompletableFuture.completedFuture(null);
    }
    return reloadMessages(chosen);
  }

  private CompletableFuture<Void> reloadMessages(ConversationInfo shown) {
    // Reloads run in the background and may end out of order: only the latest one is shown, so
    // the reload started when a message is sent cannot hide the answer that arrived after it.
    long load = messageLoads.start();
    return call(
        () -> backend.messages(shown.id()),
        list -> {
          if (messageLoads.isLatest(load) && shown.equals(conversation.get())) {
            chatMessages.setAll(list);
          }
        });
  }

  /** Starts an empty conversation; the first message gives it a title. */
  public void newConversation() {
    open(null);
  }

  /** Sends the input; starts a conversation first when none is open. */
  public CompletableFuture<Void> send() {
    ProjectInfo project = shell.currentProject();
    String text = input.get().strip();
    if (project == null || text.isEmpty() || answering.get() != null) {
      return CompletableFuture.completedFuture(null);
    }
    ConversationInfo current = conversation.get();
    input.set("");
    clearAnswer();
    clearMessage();
    return call(
        () -> {
          ConversationInfo target =
              current != null ? current : backend.start(project.id(), title(text));
          AiTicket<ChatMessageInfo> ticket =
              backend.send(
                  target.id(),
                  text,
                  event -> {
                    if (event instanceof TokenEvent token) {
                      received(target.id(), token.text());
                    }
                  });
          return new Sent(target, ticket);
        },
        sent -> {
          if (current == null) {
            conversations.addFirst(sent.conversation());
            conversation.set(sent.conversation());
            showAnswerSoFar();
          }
          answering.set(sent.ticket().operationId());
          reloadMessages(sent.conversation());
          runner.await(
              sent.ticket().result(),
              answer -> finished(sent.conversation()),
              error -> {
                finished(sent.conversation());
                showError(error);
              });
        },
        error -> input.set(text));
  }

  private record Sent(ConversationInfo conversation, AiTicket<ChatMessageInfo> ticket) {}

  private void finished(ConversationInfo shown) {
    answering.set(null);
    clearAnswer();
    if (isOpen(shown.id())) {
      reloadMessages(shown);
    }
  }

  /** On the lane's thread: keeps the token and makes sure one UI task will show it. */
  private void received(UUID conversationId, String text) {
    boolean schedule;
    synchronized (pendingLock) {
      if (!conversationId.equals(pendingConversation)) {
        pendingConversation = conversationId;
        pendingTokens.setLength(0);
      }
      pendingTokens.append(text);
      schedule = !flushScheduled;
      flushScheduled = true;
    }
    if (schedule) {
      runner.onUi(this::flushTokens);
    }
  }

  private void flushTokens() {
    String chunk;
    UUID conversationId;
    synchronized (pendingLock) {
      chunk = pendingTokens.toString();
      conversationId = pendingConversation;
      pendingTokens.setLength(0);
      flushScheduled = false;
    }
    if (chunk.isEmpty() || conversationId == null) {
      return;
    }
    if (!conversationId.equals(answeredConversation)) {
      answeredConversation = conversationId;
      answerSoFar.setLength(0);
    }
    answerSoFar.append(chunk);
    showAnswerSoFar();
  }

  /** The answer being written when its conversation is open; nothing otherwise. */
  private void showAnswerSoFar() {
    streaming.set(
        answeredConversation != null && isOpen(answeredConversation) ? answerSoFar.toString() : "");
  }

  private void clearAnswer() {
    synchronized (pendingLock) {
      pendingTokens.setLength(0);
      pendingConversation = null;
    }
    answeredConversation = null;
    answerSoFar.setLength(0);
    streaming.set("");
  }

  private boolean isOpen(UUID conversationId) {
    ConversationInfo open = conversation.get();
    return open != null && open.id().equals(conversationId);
  }

  static String title(String text) {
    String line = text.strip().lines().findFirst().orElse("").strip();
    return line.length() <= TITLE_LENGTH ? line : line.substring(0, TITLE_LENGTH - 1) + "…";
  }

  public CompletableFuture<Void> cancel() {
    UUID id = answering.get();
    return id == null
        ? CompletableFuture.completedFuture(null)
        : call(() -> backend.cancel(id), cancelled -> {});
  }

  public CompletableFuture<Void> delete(boolean confirmed) {
    ConversationInfo current = conversation.get();
    if (current == null || !confirmed || answering.get() != null) {
      return CompletableFuture.completedFuture(null);
    }
    return call(
        () -> {
          backend.delete(current.id());
          return current;
        },
        removed -> {
          conversations.remove(removed);
          open(conversations.isEmpty() ? null : conversations.getFirst());
        });
  }

  public ObservableList<ConversationInfo> conversations() {
    return conversations;
  }

  public ReadOnlyObjectProperty<ConversationInfo> conversationProperty() {
    return conversation;
  }

  public ObservableList<ChatMessageInfo> messages() {
    return chatMessages;
  }

  public ReadOnlyStringProperty streamingProperty() {
    return streaming;
  }

  public StringProperty inputProperty() {
    return input;
  }

  public ReadOnlyObjectProperty<UUID> answeringProperty() {
    return answering;
  }

  public ReadOnlyObjectProperty<ProjectInfo> currentProjectProperty() {
    return shell.currentProjectProperty();
  }
}
