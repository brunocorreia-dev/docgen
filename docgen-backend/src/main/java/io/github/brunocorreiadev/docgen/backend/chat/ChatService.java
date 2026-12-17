package io.github.brunocorreiadev.docgen.backend.chat;

import io.github.brunocorreiadev.docgen.backend.ai.AiOperations;
import io.github.brunocorreiadev.docgen.backend.ai.AiTicket;
import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.ai.ProjectContext;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatMessage;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatResult;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.tasks.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Chat about a project, without tools (EP08): the model only answers, it cannot read files beyond
 * the context package or run anything. The history lives in DocGen's database; every answer is
 * streamed and can be cancelled, and each one records the model that wrote it.
 */
@Service
public class ChatService {

  public static final String OPERATION_TYPE = "CHAT";
  public static final int MAX_MESSAGE_LENGTH = 20_000;
  public static final int MAX_TITLE_LENGTH = 200;

  /** Messages sent to the engine at most (the contract allows 200); older ones are left out. */
  static final int MAX_HISTORY = 199;

  private final AiOperations ai;
  private final ProjectContext context;
  private final ProjectService projects;
  private final ConversationRepository conversations;
  private final ChatMessageRepository messages;
  private final TransactionTemplate transactions;
  private final MetricsService metrics;
  private final Clock clock;

  ChatService(
      AiOperations ai,
      ProjectContext context,
      ProjectService projects,
      ConversationRepository conversations,
      ChatMessageRepository messages,
      TransactionTemplate transactions,
      MetricsService metrics,
      Clock clock) {
    this.ai = ai;
    this.context = context;
    this.projects = projects;
    this.conversations = conversations;
    this.messages = messages;
    this.transactions = transactions;
    this.metrics = metrics;
    this.clock = clock;
  }

  public ConversationInfo start(UUID projectId, String title) {
    ThreadGuard.requireNotUiThread("start conversation");
    projects.open(projectId);
    String valid = validTitle(title);
    return transactions.execute(status ->
        conversations
            .saveAndFlush(new Conversation(UUID.randomUUID(), projectId, valid, clock.instant()))
            .toInfo());
  }

  public ConversationInfo rename(UUID conversationId, String title) {
    ThreadGuard.requireNotUiThread("rename conversation");
    String valid = validTitle(title);
    return transactions.execute(status -> {
      Conversation conversation = find(conversationId);
      conversation.rename(valid, clock.instant());
      return conversations.saveAndFlush(conversation).toInfo();
    });
  }

  public void delete(UUID conversationId) {
    ThreadGuard.requireNotUiThread("delete conversation");
    transactions.executeWithoutResult(status -> conversations.delete(find(conversationId)));
  }

  /** The project's conversations, most recently used first. */
  public List<ConversationInfo> conversations(UUID projectId) {
    ThreadGuard.requireNotUiThread("read conversations");
    return transactions.execute(status ->
        conversations.findByProjectIdOrderByUpdatedAtDesc(projectId).stream()
            .map(Conversation::toInfo)
            .toList());
  }

  public List<ChatMessageInfo> messages(UUID conversationId) {
    ThreadGuard.requireNotUiThread("read messages");
    return transactions.execute(status ->
        messages.findByConversationIdOrderBySeqAsc(conversationId).stream()
            .map(ChatMessageEntity::toInfo)
            .toList());
  }

  /**
   * Stores the user's message at once, reads the project's files, and queues the answer. The answer
   * is stored when it completes; a cancelled or failed answer stores nothing, and the user's
   * message stays.
   *
   * @param model model for this answer, or null for the one in the settings
   * @param onEvent stream events (tokens included), on the inference lane's thread
   */
  public AiTicket<ChatMessageInfo> send(
      UUID conversationId, String text, String model, Consumer<StreamEvent> onEvent) {
    ThreadGuard.requireNotUiThread("send chat message");
    if (text == null || text.isBlank() || text.length() > MAX_MESSAGE_LENGTH) {
      throw new IllegalArgumentException(
          "A message must have 1 to " + MAX_MESSAGE_LENGTH + " characters");
    }
    UUID projectId = transactions.execute(status -> find(conversationId).projectId());
    ProjectContext.Prepared prepared = context.prepare(projectId, model);
    append(conversationId, ChatRole.USER, text, null, null);
    List<ChatMessage> history = history(conversationId);
    return ai.submit(
        Lane.INFERENCE,
        projectId,
        OPERATION_TYPE,
        prepared.model(),
        null,
        (client, operationId, events) -> {
          metrics.recordOperationContext(operationId, prepared.report());
          ResultEvent result =
              client.chat(
                  new ChatRequest(
                      operationId,
                      prepared.model(),
                      history,
                      prepared.context(),
                      prepared.contextWindow(),
                      null),
                  events);
          ChatResult answer = EngineContract.payload(result, ChatResult.class);
          return append(
              conversationId,
              ChatRole.ASSISTANT,
              answer.message().content(),
              result.provenance().model(),
              operationId);
        },
        onEvent);
  }

  /** The newest messages that the contract accepts, oldest first, starting with a user message. */
  private List<ChatMessage> history(UUID conversationId) {
    List<ChatMessageEntity> all =
        transactions.execute(status -> messages.findByConversationIdOrderBySeqAsc(conversationId));
    List<ChatMessageEntity> recent = all.subList(Math.max(0, all.size() - MAX_HISTORY), all.size());
    return recent.stream()
        .map(ChatMessageEntity::toInfo)
        .dropWhile(message -> message.role() != ChatRole.USER)
        .map(message ->
            new ChatMessage(
                message.role() == ChatRole.USER
                    ? EngineContract.ChatRole.USER
                    : EngineContract.ChatRole.ASSISTANT,
                message.content()))
        .toList();
  }

  private ChatMessageInfo append(
      UUID conversationId, ChatRole role, String content, String model, UUID operationId) {
    return transactions.execute(status -> {
      Conversation conversation = find(conversationId);
      int seq =
          messages
                  .findFirstByConversationIdOrderBySeqDesc(conversationId)
                  .map(ChatMessageEntity::seq)
                  .orElse(0)
              + 1;
      conversation.touch(clock.instant());
      conversations.saveAndFlush(conversation);
      return messages
          .saveAndFlush(
              new ChatMessageEntity(
                  UUID.randomUUID(),
                  conversationId,
                  seq,
                  role,
                  content,
                  model,
                  operationId,
                  clock.instant()))
          .toInfo();
    });
  }

  private Conversation find(UUID id) {
    return conversations
        .findById(id)
        .orElseThrow(() -> new IllegalArgumentException("No conversation " + id));
  }

  private static String validTitle(String title) {
    String stripped = title == null ? "" : title.strip();
    if (stripped.isEmpty()
        || stripped.length() > MAX_TITLE_LENGTH
        || stripped.chars().anyMatch(Character::isISOControl)) {
      throw new IllegalArgumentException(
          "A title must have 1 to " + MAX_TITLE_LENGTH + " characters, without control ones");
    }
    return stripped;
  }
}
