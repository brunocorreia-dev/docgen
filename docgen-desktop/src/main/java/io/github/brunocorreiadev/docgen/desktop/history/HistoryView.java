package io.github.brunocorreiadev.docgen.desktop.history;

import io.github.brunocorreiadev.docgen.backend.operations.OperationInfo;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.ui.Formats;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** The history area: a table of operations. */
public final class HistoryView {

  private HistoryView() {}

  public static VBox build(HistoryViewModel viewModel, Messages messages) {
    TableView<OperationInfo> table = new TableView<>(viewModel.operations());
    table.setPlaceholder(new Label(messages.get("history.empty")));
    table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    table
        .getColumns()
        .addAll(
            List.of(
                column(messages, "history.type", op -> type(messages, op.type())),
                column(
                    messages,
                    "history.state",
                    op -> messages.get("history.state." + op.state().name())),
                column(messages, "history.model", op -> Objects.toString(op.model(), "")),
                column(
                    messages,
                    "history.created",
                    op -> Formats.dateTime(op.createdAt(), messages.locale())),
                column(
                    messages,
                    "history.finished",
                    op -> Formats.dateTime(op.finishedAt(), messages.locale())),
                column(messages, "history.error", op -> Objects.toString(op.errorCode(), ""))));
    VBox.setVgrow(table, Priority.ALWAYS);

    CheckBox only = new CheckBox(messages.get("history.only-project"));
    only.selectedProperty().bindBidirectional(viewModel.onlyCurrentProjectProperty());
    Button refresh = new Button(messages.get("ai.refresh"));
    refresh.setOnAction(event -> viewModel.refresh());
    viewModel.refresh();
    return new VBox(
        10,
        Views.note(messages.get("history.note")),
        new HBox(12, only, refresh),
        Views.messageLine(viewModel),
        table);
  }

  static String type(Messages messages, String type) {
    try {
      return messages.get("operation.type." + type);
    } catch (java.util.MissingResourceException unknown) {
      return type;
    }
  }

  private static TableColumn<OperationInfo, String> column(
      Messages messages, String key, Function<OperationInfo, String> value) {
    TableColumn<OperationInfo, String> column = new TableColumn<>(messages.get(key));
    column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
    return column;
  }
}
