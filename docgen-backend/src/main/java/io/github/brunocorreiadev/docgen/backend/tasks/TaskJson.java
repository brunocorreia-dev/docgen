package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** The JSON columns of the task tables: lists of strings, structured results, file hashes. */
final class TaskJson {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};
  private static final TypeReference<LinkedHashMap<String, Object>> OBJECT =
      new TypeReference<>() {};
  private static final TypeReference<LinkedHashMap<String, String>> FILES =
      new TypeReference<>() {};

  private TaskJson() {}

  static String write(Object value) {
    try {
      return JSON.writeValueAsString(value);
    } catch (JacksonException e) {
      throw new TaskException(TaskException.Reason.INVALID_INPUT, "not serializable as JSON");
    }
  }

  static List<String> strings(String json) {
    return JSON.readValue(json, STRINGS);
  }

  static Map<String, Object> object(String json) {
    return JSON.readValue(json, OBJECT);
  }

  /** Path → SHA-256, with null for a deleted file; in the order the step listed them. */
  static Map<String, String> files(String json) {
    return JSON.readValue(json, FILES);
  }
}
