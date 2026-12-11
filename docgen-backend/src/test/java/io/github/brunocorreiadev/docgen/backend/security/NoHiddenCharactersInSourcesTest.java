package io.github.brunocorreiadev.docgen.backend.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * No source file holds a character that changes how the code reads without being seen
 * (CVE-2021-42574, "Trojan Source"): bidirectional overrides and isolates, zero-width characters
 * and byte order marks. Code that needs one writes it as an escape, such as {@code \}{@code uFEFF}.
 */
class NoHiddenCharactersInSourcesTest {

  private static final Set<String> SKIPPED_DIRECTORIES =
      Set.of(
          ".git",
          "target",
          "node_modules",
          ".venv",
          "venv",
          "dist",
          "build",
          "__pycache__",
          ".mypy_cache",
          ".ruff_cache",
          ".pytest_cache",
          ".idea");

  private static final Set<String> EXTENSIONS =
      Set.of(
          "java",
          "py",
          "md",
          "yml",
          "yaml",
          "toml",
          "json",
          "properties",
          "css",
          "xml",
          "sh",
          "txt",
          "cmd",
          "ps1",
          "cfg",
          "ini");

  @Test
  void noSourceHoldsAnInvisibleOrBidirectionalCharacter() throws IOException {
    Path repository = Path.of("..").toRealPath();
    assertThat(repository.resolve("pom.xml")).exists();
    List<String> offenders = new ArrayList<>();
    try (Stream<Path> files =
        Files.walk(repository)
            .filter(path -> !skipped(repository, path))
            .filter(Files::isRegularFile)
            .filter(NoHiddenCharactersInSourcesTest::checked)) {
      files.forEach(file -> scan(repository, file, offenders));
    }
    assertThat(offenders).isEmpty();
  }

  private static boolean skipped(Path repository, Path path) {
    for (Path part : repository.relativize(path)) {
      if (SKIPPED_DIRECTORIES.contains(part.toString())) {
        return true;
      }
    }
    return false;
  }

  private static boolean checked(Path file) {
    String name = file.getFileName().toString();
    int dot = name.lastIndexOf('.');
    return dot >= 0 && EXTENSIONS.contains(name.substring(dot + 1));
  }

  private static void scan(Path repository, Path file, List<String> offenders) {
    String text;
    try {
      text =
          StandardCharsets.UTF_8
              .newDecoder()
              .decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(file)))
              .toString();
    } catch (CharacterCodingException e) {
      offenders.add(repository.relativize(file) + ": not UTF-8");
      return;
    } catch (IOException e) {
      throw new java.io.UncheckedIOException(e);
    }
    int line = 1;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '\n') {
        line++;
      } else if (hidden(c)) {
        offenders.add(
            repository.relativize(file) + ":" + line + ": U+" + String.format("%04X", (int) c));
      }
    }
  }

  private static boolean hidden(char c) {
    return (c >= '\u202A' && c <= '\u202E')
        || (c >= '\u2066' && c <= '\u2069')
        || (c >= '\u200B' && c <= '\u200F')
        || c == '\u061C'
        || c == '\uFEFF';
  }
}
