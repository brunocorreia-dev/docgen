package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatMessage;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ContextFile;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ContextPackage;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.RequirementItem;

/**
 * Size of a request once written as JSON, so that DocGen never sends one the engine refuses: the
 * engine answers 413 to any body above {@value #ENGINE_LIMIT} bytes (contract, {@code
 * SecurityGuard}).
 */
public final class RequestSize {

  /** Largest request body the engine accepts. */
  public static final int ENGINE_LIMIT = 1024 * 1024;

  /**
   * What the files and texts of one request may take: the rest of the limit is kept for the other
   * fields (operation id, model, parameters, keys), which take less than 1 KiB.
   */
  public static final long BUDGET = ENGINE_LIMIT - 8 * 1024;

  /** Keys, quotes and commas around one file of a context package. */
  private static final int FILE_FRAME = 40;

  /** Keys, quotes and commas around one chat message. */
  private static final int MESSAGE_FRAME = 32;

  /** Keys, quotes and commas around one requirement. */
  private static final int REQUIREMENT_FRAME = 120;

  private RequestSize() {}

  /** Bytes the text takes once written as a JSON string, quotes included. */
  public static long json(String text) {
    if (text == null) {
      return 4;
    }
    long cost = 2;
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '"' || c == '\\' || c == '\n' || c == '\r' || c == '\t' || c == '\b' || c == '\f') {
        cost += 2;
      } else if (c < 0x20) {
        cost += 6;
      } else if (c < 0x80) {
        cost += 1;
      } else if (c < 0x800) {
        cost += 2;
      } else if (Character.isSurrogate(c)) {
        cost += 2;
      } else {
        cost += 3;
      }
    }
    return cost;
  }

  public static long file(String path, String content) {
    return json(path) + json(content) + FILE_FRAME;
  }

  public static long of(ContextPackage context) {
    if (context == null) {
      return 0;
    }
    long cost = 0;
    for (ContextFile file : context.files()) {
      cost += file(file.path(), file.content());
    }
    return cost;
  }

  public static long of(ChatMessage message) {
    return json(message.content()) + MESSAGE_FRAME;
  }

  public static long of(RequirementItem item) {
    return json(item.code())
        + json(item.title())
        + json(item.description())
        + json(item.category())
        + json(item.priority())
        + json(item.status())
        + REQUIREMENT_FRAME;
  }
}
