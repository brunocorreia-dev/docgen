package io.github.brunocorreiadev.docgen.desktop.analysis;

import io.github.brunocorreiadev.docgen.backend.files.Inventory;
import io.github.brunocorreiadev.docgen.backend.files.InventoryEntry;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.markdown.MarkdownView;
import io.github.brunocorreiadev.docgen.desktop.ui.Formats;
import io.github.brunocorreiadev.docgen.desktop.ui.SafeText;
import io.github.brunocorreiadev.docgen.desktop.ui.Views;
import java.util.HashMap;
import java.util.Map;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeView;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

/** The analysis area: run, cancel, and the latest report rendered safely. */
public final class AnalysisView {

  private AnalysisView() {}

  public static VBox build(AnalysisViewModel viewModel, Messages messages) {
    Label project = new Label();
    viewModel
        .currentProjectProperty()
        .addListener((obs, old, now) ->
            project.setText(
                now == null
                    ? messages.get("project.none")
                    : messages.format("project.current", now.name())));
    project.setText(messages.get("project.none"));

    Button analyze = new Button(messages.get("analysis.run"));
    analyze
        .disableProperty()
        .bind(
            viewModel
                .currentProjectProperty()
                .isNull()
                .or(viewModel.runningProperty().isNotNull()));
    analyze.setOnAction(event -> viewModel.analyze());
    Button cancel = new Button(messages.get("ai.cancel"));
    cancel.disableProperty().bind(viewModel.runningProperty().isNull());
    cancel.setOnAction(event -> viewModel.cancel());
    Label progress = new Label();
    progress.textProperty().bind(viewModel.progressProperty());

    ScrollPane report = new MarkdownView(messages).bound(viewModel.reportMarkdownProperty());
    TabPane tabs =
        new TabPane(
            new Tab(messages.get("analysis.tab.report"), report),
            new Tab(messages.get("analysis.tab.files"), files(viewModel, messages)));
    tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
    VBox.setVgrow(tabs, Priority.ALWAYS);

    return new VBox(
        10,
        project,
        Views.note(messages.get("analysis.note")),
        new HBox(8, analyze, cancel, progress),
        Views.messageLine(viewModel),
        tabs);
  }

  /** The repository as the guardian sees it: a tree of allowed files, and what is left out. */
  private static VBox files(AnalysisViewModel viewModel, Messages messages) {
    Button list = new Button(messages.get("analysis.files.list"));
    list.disableProperty().bind(viewModel.currentProjectProperty().isNull());
    list.setOnAction(event -> viewModel.loadInventory());
    Label summary = new Label();
    summary.setWrapText(true);
    TreeView<String> tree = new TreeView<>();
    tree.setShowRoot(false);
    ListView<String> excluded = new ListView<>();
    excluded.setPrefHeight(160);
    viewModel
        .inventoryProperty()
        .addListener((obs, old, now) -> {
          if (now == null) {
            summary.setText("");
            tree.setRoot(null);
            excluded.getItems().clear();
            return;
          }
          summary.setText(
              messages.format("analysis.files.summary", now.files().size(), now.excluded().size())
                  + (now.truncated() ? " " + messages.get("analysis.files.truncated") : ""));
          tree.setRoot(tree(now, messages));
          excluded
              .getItems()
              .setAll(
                  now.excluded().stream()
                      .map(entry ->
                          SafeText.name(entry.path())
                              + " — "
                              + messages.get("exclusion." + entry.reason().name()))
                      .toList());
        });
    VBox.setVgrow(tree, Priority.ALWAYS);
    return new VBox(
        8,
        Views.note(messages.get("analysis.files.note")),
        list,
        summary,
        tree,
        new Label(messages.get("analysis.report.context.excluded")),
        excluded);
  }

  static TreeItem<String> tree(Inventory inventory, Messages messages) {
    TreeItem<String> root = new TreeItem<>("");
    Map<String, TreeItem<String>> folders = new HashMap<>();
    folders.put("", root);
    for (InventoryEntry file : inventory.files()) {
      String[] parts = file.path().split("/");
      TreeItem<String> parent = root;
      StringBuilder path = new StringBuilder();
      for (int i = 0; i < parts.length - 1; i++) {
        path.append(parts[i]).append('/');
        TreeItem<String> current = parent;
        String name = parts[i];
        parent =
            folders.computeIfAbsent(
                path.toString(),
                key -> {
                  TreeItem<String> folder = new TreeItem<>(SafeText.name(name) + "/");
                  current.getChildren().add(folder);
                  return folder;
                });
      }
      parent
          .getChildren()
          .add(
              new TreeItem<>(
                  SafeText.name(parts[parts.length - 1])
                      + "  ("
                      + Formats.bytes(file.size(), messages.locale())
                      + ")"));
    }
    return root;
  }
}
