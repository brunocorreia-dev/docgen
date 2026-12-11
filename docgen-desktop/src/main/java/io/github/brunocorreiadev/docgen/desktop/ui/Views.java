package io.github.brunocorreiadev.docgen.desktop.ui;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;

/** Small builders shared by the area views. */
public final class Views {

  private Views() {}

  public static Label title(String text) {
    Label label = new Label(text);
    label.getStyleClass().add("section-title");
    return label;
  }

  public static Label note(String text) {
    Label label = new Label(text);
    label.getStyleClass().add("content-body");
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    return label;
  }

  /** The line under an area that shows the outcome of the last action. */
  public static Label messageLine(AsyncViewModel viewModel) {
    return messageLine(viewModel.messageProperty(), viewModel.messageIsErrorProperty());
  }

  public static Label messageLine(ReadOnlyStringProperty text, ReadOnlyBooleanProperty error) {
    Label label = new Label();
    label.setWrapText(true);
    label.setMinHeight(Region.USE_PREF_SIZE);
    label.textProperty().bind(text);
    Runnable style =
        () -> {
          label.getStyleClass().removeAll("result-failure");
          if (error.get()) {
            label.getStyleClass().add("result-failure");
          }
        };
    error.addListener((obs, old, now) -> style.run());
    style.run();
    return label;
  }
}
