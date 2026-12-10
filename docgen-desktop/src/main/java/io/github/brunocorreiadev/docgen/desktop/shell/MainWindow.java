package io.github.brunocorreiadev.docgen.desktop.shell;

import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import java.util.Objects;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

/**
 * Main window: navigation on the left, the selected area in the center, a status bar at the bottom.
 * Built in code; all texts come from {@link Messages}.
 */
public final class MainWindow {

  static final double MIN_WIDTH = 960;
  static final double MIN_HEIGHT = 600;

  private final ShellViewModel viewModel;
  private final Messages messages;

  public MainWindow(ShellViewModel viewModel, Messages messages) {
    this.viewModel = Objects.requireNonNull(viewModel, "viewModel");
    this.messages = Objects.requireNonNull(messages, "messages");
  }

  public void show(Stage stage) {
    BorderPane root = new BorderPane();
    root.getStyleClass().add("shell");
    root.setLeft(navigation());
    root.setCenter(content());
    root.setBottom(statusBar());

    Scene scene = new Scene(root, 1200, 760);
    scene
        .getStylesheets()
        .add(
            Objects.requireNonNull(
                    MainWindow.class.getResource("/styles/docgen.css"), "docgen.css missing")
                .toExternalForm());

    stage.setTitle(messages.get("app.title"));
    stage.setMinWidth(MIN_WIDTH);
    stage.setMinHeight(MIN_HEIGHT);
    stage.setScene(scene);
    stage.show();
  }

  private VBox navigation() {
    Label brand = new Label(messages.get("app.name"));
    brand.getStyleClass().add("brand");

    VBox nav = new VBox(brand);
    nav.getStyleClass().add("navigation");

    ToggleGroup group = new ToggleGroup();
    for (NavigationSection section : NavigationSection.values()) {
      ToggleButton button = new ToggleButton(messages.get(section.labelKey()));
      button.getStyleClass().add("nav-item");
      button.setMaxWidth(Double.MAX_VALUE);
      button.setUserData(section);
      button.setToggleGroup(group);
      button.setSelected(section == viewModel.selectedSection());
      nav.getChildren().add(button);
    }
    group
        .selectedToggleProperty()
        .addListener((obs, previous, current) -> {
          if (current == null) {
            // Keep one area selected: clicking the active item must not clear it.
            group.selectToggle(previous);
          } else {
            viewModel.select((NavigationSection) current.getUserData());
          }
        });
    return nav;
  }

  private VBox content() {
    Label title = new Label();
    title.getStyleClass().add("content-title");
    Label body = new Label(messages.get("content.placeholder"));
    body.getStyleClass().add("content-body");
    body.setWrapText(true);

    Runnable refresh = () -> title.setText(messages.get(viewModel.selectedSection().labelKey()));
    refresh.run();
    viewModel.selectedSectionProperty().addListener((obs, old, now) -> refresh.run());

    VBox content = new VBox(title, body);
    content.getStyleClass().add("content");
    content.setAlignment(Pos.TOP_LEFT);
    return content;
  }

  private HBox statusBar() {
    Label version = new Label(messages.format("status.version", viewModel.version()));
    Region spacer = new Region();
    HBox.setHgrow(spacer, Priority.ALWAYS);
    Label data = new Label(messages.format("status.data-directory", viewModel.dataDirectory()));
    HBox bar = new HBox(version, spacer, data);
    bar.getStyleClass().add("status-bar");
    return bar;
  }
}
