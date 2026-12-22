package io.github.brunocorreiadev.docgen.backend.knowledge;

import io.github.brunocorreiadev.docgen.backend.knowledge.Manifest.Declared;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Reads the literal declarations of Gradle scripts. A script is a program: a version catalog, a
 * variable or a plugin can add anything, and only Gradle knows the result. So every Gradle module
 * is partial, and nothing here tries to run or guess (D-46).
 */
final class GradleManifest {

  private GradleManifest() {}

  /** {@code build.gradle} or {@code build.gradle.kts}: the {@code dependencies} blocks. */
  static Manifest readBuild(String content) {
    List<Declared> dependencies = new ArrayList<>();
    String version = null;
    for (Statement statement : statements(content)) {
      if (statement.blocks().isEmpty() && statement.text().startsWith("version")) {
        version = assignment(statement.text(), "version", version);
      }
      // buildscript { dependencies { } } lists the build's own plugins, not the project's.
      if (!"dependencies".equals(statement.block()) || statement.blocks().contains("buildscript")) {
        continue;
      }
      List<String> literals = literals(statement.text());
      String scope = firstWord(statement.text());
      if (literals.isEmpty() || scope.isEmpty()) {
        continue;
      }
      String literal = literals.getFirst();
      if (statement.text().contains("project(") || statement.text().contains("project (")) {
        dependencies.add(new Declared(literal, null, scope));
        continue;
      }
      String[] parts = literal.split(":", -1);
      if (parts.length >= 2 && !parts[0].isBlank() && !parts[1].isBlank()) {
        String declared = parts.length > 2 && !parts[2].isBlank() ? parts[2] : null;
        dependencies.add(new Declared(parts[0] + ":" + parts[1], declared, scope));
      }
    }
    return new Manifest(null, version, dependencies, List.of(), null, List.of(), true);
  }

  /** {@code settings.gradle}: the root's name and its subprojects, as directories. */
  static Manifest readSettings(String content) {
    String name = null;
    List<String> children = new ArrayList<>();
    for (Statement statement : statements(content)) {
      String text = statement.text();
      if (text.startsWith("rootProject.name")) {
        name = assignment(text, "rootProject.name", name);
      } else if (firstWord(text).equals("include")) {
        for (String path : literals(text)) {
          children.add((path.startsWith(":") ? path.substring(1) : path).replace(':', '/'));
        }
      }
    }
    return new Manifest(name, null, List.of(), children, null, List.of(), true);
  }

  private static String assignment(String text, String property, String otherwise) {
    String rest = text.substring(property.length()).strip();
    List<String> literals = literals(rest);
    boolean assigned = rest.startsWith("=") || rest.startsWith("'") || rest.startsWith("\"");
    return assigned && !literals.isEmpty() ? literals.getFirst() : otherwise;
  }

  private static String firstWord(String text) {
    int end = 0;
    while (end < text.length() && Character.isJavaIdentifierPart(text.charAt(end))) {
      end++;
    }
    return text.substring(0, end);
  }

  /** Quoted strings without interpolation; {@code "$group:lib"} says nothing without Gradle. */
  private static List<String> literals(String text) {
    List<String> found = new ArrayList<>();
    int i = 0;
    while (i < text.length()) {
      char quote = text.charAt(i);
      if (quote != '"' && quote != '\'') {
        i++;
        continue;
      }
      int end = text.indexOf(quote, i + 1);
      if (end < 0) {
        break;
      }
      String value = text.substring(i + 1, end);
      if (!value.isBlank() && !value.contains("$")) {
        found.add(value.strip());
      }
      i = end + 1;
    }
    return found;
  }

  /**
   * One statement and the blocks it is in, outermost first. The text before a <code>{</code> is a
   * statement too, because {@code implementation("g:a:1") { ... }} declares a dependency.
   */
  record Statement(List<String> blocks, String text) {
    String block() {
      return blocks.isEmpty() ? null : blocks.getLast();
    }
  }

  /** Splits a script in one pass, leaving comments out and strings whole. */
  static List<Statement> statements(String script) {
    List<Statement> statements = new ArrayList<>();
    Deque<String> blocks = new ArrayDeque<>();
    StringBuilder current = new StringBuilder();
    int parentheses = 0;
    int i = 0;
    while (i < script.length()) {
      char c = script.charAt(i);
      if (script.startsWith("//", i)) {
        i = end(script.indexOf('\n', i), script);
        continue;
      }
      if (script.startsWith("/*", i)) {
        int close = script.indexOf("*/", i + 2);
        i = close < 0 ? script.length() : close + 2;
        continue;
      }
      if (c == '"' || c == '\'') {
        int close = closing(script, i, c);
        current.append(script, i, close);
        i = close;
        continue;
      }
      switch (c) {
        case '(' -> {
          parentheses++;
          current.append(c);
        }
        case ')' -> {
          parentheses = Math.max(0, parentheses - 1);
          current.append(c);
        }
        case '{' -> {
          String text = current.toString().strip();
          add(statements, blocks, text);
          // Past any sane nesting the names stop mattering, but the braces still have to match.
          blocks.addLast(blocks.size() < 64 ? firstWord(text) : "");
          current.setLength(0);
          parentheses = 0;
        }
        case '}' -> {
          add(statements, blocks, current.toString().strip());
          blocks.pollLast();
          current.setLength(0);
          parentheses = 0;
        }
        case ';', '\n' -> {
          // include("a",\n "b") is one statement, and so is include 'a',\n 'b' in Groovy.
          if (c == '\n' && (parentheses > 0 || endsWithComma(current))) {
            // One space however many blank lines follow, so looking back for the comma stays cheap.
            if (!current.isEmpty() && current.charAt(current.length() - 1) != ' ') {
              current.append(' ');
            }
          } else {
            add(statements, blocks, current.toString().strip());
            current.setLength(0);
          }
        }
        default -> current.append(c);
      }
      i++;
    }
    add(statements, blocks, current.toString().strip());
    return statements;
  }

  private static void add(List<Statement> statements, Deque<String> blocks, String text) {
    if (!text.isEmpty()) {
      statements.add(new Statement(blocks.size() > 64 ? List.of() : List.copyOf(blocks), text));
    }
  }

  private static boolean endsWithComma(StringBuilder text) {
    int i = text.length() - 1;
    while (i >= 0 && text.charAt(i) == ' ') {
      i--;
    }
    return i >= 0 && text.charAt(i) == ',';
  }

  /** The index after a string's closing quote; a string that never closes ends with its line. */
  private static int closing(String script, int start, char quote) {
    String triple = String.valueOf(quote).repeat(3);
    if (script.startsWith(triple, start)) {
      int close = script.indexOf(triple, start + 3);
      return close < 0 ? script.length() : close + 3;
    }
    for (int i = start + 1; i < script.length(); i++) {
      char c = script.charAt(i);
      if (c == '\\') {
        i++;
      } else if (c == quote) {
        return i + 1;
      } else if (c == '\n') {
        return i;
      }
    }
    return script.length();
  }

  private static int end(int index, String text) {
    return index < 0 ? text.length() : index;
  }
}
