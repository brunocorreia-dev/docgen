package io.github.brunocorreiadev.docgen.desktop.ui;

import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import java.util.Objects;
import java.util.Optional;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar.ButtonData;
import javafx.scene.control.ButtonType;
import javafx.scene.control.TextInputDialog;

/**
 * Confirmation dialogs. Every action that writes outside DocGen's data, removes something or
 * downloads a model goes through one; the view model only acts with {@code confirmed = true}.
 */
public final class Dialogs {

  private final Messages messages;

  public Dialogs(Messages messages) {
    this.messages = Objects.requireNonNull(messages, "messages");
  }

  /** Asks the user; true only when they chose the confirming button. */
  public boolean confirm(String title, String body, String confirmLabel) {
    return confirm(title, body, confirmLabel, null);
  }

  /** Like {@link #confirm(String, String, String)}, with extra content such as a diff. */
  public boolean confirm(String title, String body, String confirmLabel, Node details) {
    ButtonType yes = new ButtonType(confirmLabel, ButtonData.OK_DONE);
    ButtonType no = new ButtonType(messages.get("dialog.cancel"), ButtonData.CANCEL_CLOSE);
    Alert alert = new Alert(Alert.AlertType.CONFIRMATION, body, yes, no);
    alert.setTitle(title);
    alert.setHeaderText(title);
    alert.setResizable(true);
    if (details != null) {
      alert.getDialogPane().setExpandableContent(details);
      alert.getDialogPane().setExpanded(true);
    }
    // The safe choice is the default one.
    ((javafx.scene.control.Button) alert.getDialogPane().lookupButton(yes)).setDefaultButton(false);
    ((javafx.scene.control.Button) alert.getDialogPane().lookupButton(no)).setDefaultButton(true);
    return alert.showAndWait().filter(yes::equals).isPresent();
  }

  /** Asks for a line of text; empty when cancelled. */
  public Optional<String> ask(String title, String prompt, String initial) {
    TextInputDialog dialog = new TextInputDialog(initial);
    dialog.setTitle(title);
    dialog.setHeaderText(title);
    dialog.setContentText(prompt);
    return dialog.showAndWait().map(String::strip).filter(text -> !text.isEmpty());
  }

  public void error(String title, String body) {
    Alert alert = new Alert(Alert.AlertType.ERROR, body);
    alert.setTitle(title);
    alert.setHeaderText(title);
    alert.showAndWait();
  }
}
