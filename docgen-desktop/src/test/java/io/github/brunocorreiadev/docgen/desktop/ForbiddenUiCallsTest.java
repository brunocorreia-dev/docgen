package io.github.brunocorreiadev.docgen.desktop;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The interface never loads remote content (D-13, Phase 06 criterion 3): no WebView, no image
 * loaded from an address, no link handed to the system browser. Checked on the sources, so a new
 * screen cannot add one by accident.
 */
class ForbiddenUiCallsTest {

  private static final List<String> FORBIDDEN =
      List.of(
          "javafx.scene.web",
          "WebView",
          "WebEngine",
          "new Image(",
          "ImageView",
          "HostServices",
          "showDocument",
          "Hyperlink",
          "java.awt.Desktop");

  @Test
  void noSourceUsesAWebViewImagesOrTheBrowser() throws IOException {
    Path sources = Path.of("src/main/java");
    try (Stream<Path> files = Files.walk(sources)) {
      List<String> offenders =
          files
              .filter(file -> file.toString().endsWith(".java"))
              .flatMap(file -> {
                try {
                  String text = Files.readString(file);
                  return FORBIDDEN.stream()
                      .filter(text::contains)
                      .map(call -> sources.relativize(file) + ": " + call);
                } catch (IOException e) {
                  throw new java.io.UncheckedIOException(e);
                }
              })
              .toList();
      assertThat(offenders).isEmpty();
    }
  }
}
