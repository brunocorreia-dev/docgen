package io.github.brunocorreiadev.docgen.desktop.chat;

import io.github.brunocorreiadev.docgen.backend.chat.ChatMessageInfo;
import io.github.brunocorreiadev.docgen.backend.chat.ChatRole;
import io.github.brunocorreiadev.docgen.backend.chat.ConversationInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.markdown.MarkdownView;
import io.github.brunocorreiadev.docgen.desktop.ui.Dialogs;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import javafx.collections.ListChangeListener;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** The chat area: conversations on the left, messages and the input on the right. */
public final class ChatView {

  private ChatView() {}

  public static VBox build(ChatViewModel viewModel, Messages messages) {
    Dialogs dialogs = new Dialogs(messages);
    MarkdownView markdown = new MarkdownView(messages);

    ListView<ConversationInfo> conversations = new ListView<>(viewModel.conversations());
    conversations.setPrefWidth(230);
    conversations.setPlaceholder(new Label(messages.get("chat.conversations.empty")));
    conversations.setCellFactory(view ->
        new ListCell<>() {
          @Override
          protected void updateItem(ConversationInfo item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : item.title());
          }
        });
    conversations
        .getSelectionModel()
        .selectedItemProperty()
        .addListener((obs, old, now) -> {
          if (now != null && !now.equals(viewModel.conversationProperty().get())) {
            viewModel.open(now);
          }
        });
    viewModel
        .conversationProperty()
        .addListener((obs, old, now) -> {
          if (now == null) {
            conversations.getSelectionModel().clearSelection();
          } else {
            conversations.getSelectionModel().select(now);
          }
        });
    Button newChat = new Button(messages.get("chat.new"));
    newChat.disableProperty().bind(viewModel.currentProjectProperty().isNull());
    newChat.setOnAction(event -> viewModel.newConversation());
    Button delete = new Button(messages.get("chat.delete"));
    delete
        .disableProperty()
        .bind(
            viewModel
                .conversationProperty()
                .isNull()
                .or(viewModel.answeringProperty().isNotNull()));
    delete.setOnAction(event ->
        viewModel.delete(
            dialogs.confirm(
                messages.get("chat.delete"),
                messages.get("chat.delete.confirm"),
                messages.get("chat.delete"))));
    VBox left = new VBox(8, conversations, new HBox(8, newChat, delete));
    VBox.setVgrow(conversations, Priority.ALWAYS);

    VBox thread = new VBox(12);
    thread.getStyleClass().add("chat-thread");
    Label streaming = new Label();
    streaming.setWrapText(true);
    streaming.getStyleClass().add("chat-streaming");
    streaming.textProperty().bind(viewModel.streamingProperty());
    streaming.visibleProperty().bind(viewModel.answeringProperty().isNotNull());
    streaming.managedProperty().bind(streaming.visibleProperty());
    ScrollPane scroll = new ScrollPane(new VBox(12, thread, streaming));
    scroll.setFitToWidth(true);
    VBox.setVgrow(scroll, Priority.ALWAYS);
    Runnable showMessages =
        () -> {
          thread.getChildren().clear();
          for (ChatMessageInfo message : viewModel.messages()) {
            thread.getChildren().add(bubble(message, markdown, messages));
          }
          scroll.setVvalue(1.0);
        };
    viewModel
        .messages()
        .addListener((ListChangeListener<ChatMessageInfo>) change -> showMessages.run());
    viewModel.streamingProperty().addListener((obs, old, now) -> scroll.setVvalue(1.0));

    TextArea input = new TextArea();
    input.setPromptText(messages.get("chat.input.prompt"));
    input.setPrefRowCount(3);
    input.setWrapText(true);
    input.textProperty().bindBidirectional(viewModel.inputProperty());
    input.disableProperty().bind(viewModel.currentProjectProperty().isNull());
    input.setOnKeyPressed(event -> {
      if (event.getCode() == KeyCode.ENTER && event.isControlDown()) {
        viewModel.send();
        event.consume();
      }
    });
    HBox.setHgrow(input, Priority.ALWAYS);
    Button send = new Button(messages.get("chat.send"));
    send.disableProperty()
        .bind(
            viewModel
                .answeringProperty()
                .isNotNull()
                .or(viewModel.currentProjectProperty().isNull()));
    send.setOnAction(event -> viewModel.send());
    Button cancel = new Button(messages.get("ai.cancel"));
    cancel.disableProperty().bind(viewModel.answeringProperty().isNull());
    cancel.setOnAction(event -> viewModel.cancel());

    VBox right =
        new VBox(
            8,
            Views.note(messages.get("chat.note")),
            scroll,
            Views.messageLine(viewModel),
            new HBox(8, input, new VBox(8, send, cancel)));
    HBox.setHgrow(right, Priority.ALWAYS);
    HBox columns = new HBox(12, left, right);
    VBox.setVgrow(columns, Priority.ALWAYS);
    return new VBox(columns);
  }

  private static Node bubble(ChatMessageInfo message, MarkdownView markdown, Messages messages) {
    boolean user = message.role() == ChatRole.USER;
    Label who =
        new Label(
            user
                ? messages.get("chat.you")
                : messages.format("chat.assistant", String.valueOf(message.model())));
    who.getStyleClass().add("chat-author");
    Node body;
    if (user) {
      Label text = new Label(message.content());
      text.setWrapText(true);
      body = text;
    } else {
      body = markdown.render(message.content());
    }
    VBox bubble = new VBox(4, who, body);
    bubble.getStyleClass().addAll("chat-message", user ? "chat-user" : "chat-assistant");
    return bubble;
  }
}
