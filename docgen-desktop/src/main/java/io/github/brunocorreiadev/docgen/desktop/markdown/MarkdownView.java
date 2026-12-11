package io.github.brunocorreiadev.docgen.desktop.markdown;

import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Block;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Code;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.CodeBlock;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Heading;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.ImagePlaceholder;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Inline;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.LineBreak;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Link;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.ListBlock;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Paragraph;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Quote;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Rule;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Table;
import io.github.brunocorreiadev.docgen.desktop.markdown.Markdown.Text;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextFlow;

/**
 * Shows a parsed Markdown document with native JavaFX nodes only (D-13, option a): no web engine,
 * no image loading, no link that opens anything. Everything the model wrote is shown as text.
 */
public final class MarkdownView {

  private final Messages messages;

  public MarkdownView(Messages messages) {
    this.messages = messages;
  }

  /** A scrollable pane that shows {@code markdown} and renders it again whenever it changes. */
  public javafx.scene.control.ScrollPane bound(
      javafx.beans.value.ObservableValue<String> markdown) {
    javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane();
    scroll.setFitToWidth(true);
    scroll.getStyleClass().add("markdown-scroll");
    Runnable show =
        () -> scroll.setContent(render(java.util.Objects.toString(markdown.getValue(), "")));
    markdown.addListener((obs, old, now) -> show.run());
    show.run();
    return scroll;
  }

  public VBox render(String markdown) {
    VBox root = new VBox();
    root.getStyleClass().add("markdown");
    root.getChildren().addAll(blocks(MarkdownParser.parse(markdown)));
    return root;
  }

  private List<Node> blocks(List<Block> blocks) {
    return blocks.stream().map(this::block).toList();
  }

  private Node block(Block block) {
    return switch (block) {
      case Heading heading -> styled(flow(heading.content()), "md-h" + heading.level());
      case Paragraph paragraph -> styled(flow(paragraph.content()), "md-paragraph");
      case CodeBlock code -> {
        Label label = new Label(code.text());
        label.getStyleClass().add("md-code-block");
        label.setWrapText(false);
        label.setMaxWidth(Double.MAX_VALUE);
        yield label;
      }
      case ListBlock list -> {
        VBox items = new VBox();
        items.getStyleClass().add("md-list");
        int number = list.start();
        for (List<Inline> item : list.items()) {
          Label marker = new Label(list.ordered() ? (number++) + "." : "•");
          marker.getStyleClass().add("md-list-marker");
          TextFlow text = flow(item);
          HBox row = new HBox(marker, text);
          row.getStyleClass().add("md-list-item");
          items.getChildren().add(row);
        }
        yield items;
      }
      case Quote quote -> {
        VBox content = new VBox();
        content.getChildren().addAll(blocks(quote.content()));
        yield styled(content, "md-quote");
      }
      case Rule rule -> new Separator();
      case Table table -> {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("md-table");
        for (int column = 0; column < table.header().size(); column++) {
          grid.add(styled(flow(table.header().get(column)), "md-table-header"), column, 0);
        }
        for (int row = 0; row < table.rows().size(); row++) {
          List<List<Inline>> cells = table.rows().get(row);
          for (int column = 0; column < cells.size(); column++) {
            grid.add(styled(flow(cells.get(column)), "md-table-cell"), column, row + 1);
          }
        }
        yield grid;
      }
    };
  }

  private TextFlow flow(List<Inline> content) {
    TextFlow flow = new TextFlow();
    for (Inline inline : content) {
      switch (inline) {
        case Text text -> {
          javafx.scene.text.Text node = new javafx.scene.text.Text(text.text());
          node.getStyleClass().add("md-text");
          if (text.strong()) {
            node.getStyleClass().add("md-strong");
          }
          if (text.emphasis()) {
            node.getStyleClass().add("md-emphasis");
          }
          flow.getChildren().add(node);
        }
        case Code code -> flow.getChildren().add(text(code.text(), "md-code"));
        case Link link -> {
          flow.getChildren().add(text(link.text(), "md-link"));
          if (!link.destination().isEmpty() && !link.destination().equals(link.text())) {
            flow.getChildren().add(text(" <" + link.destination() + ">", "md-link-destination"));
          }
        }
        case ImagePlaceholder image ->
            flow.getChildren()
                .add(
                    text(
                        messages.format(
                            "markdown.image-not-loaded", image.description(), image.destination()),
                        "md-image-placeholder"));
        case LineBreak lineBreak -> flow.getChildren().add(text("\n", "md-text"));
      }
    }
    return flow;
  }

  private static javafx.scene.text.Text text(String value, String styleClass) {
    javafx.scene.text.Text node = new javafx.scene.text.Text(value);
    node.getStyleClass().addAll("md-text", styleClass);
    return node;
  }

  private static <T extends Node> T styled(T node, String styleClass) {
    node.getStyleClass().add(styleClass);
    return node;
  }
}
