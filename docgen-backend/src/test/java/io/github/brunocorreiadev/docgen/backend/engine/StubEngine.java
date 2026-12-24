package io.github.brunocorreiadev.docgen.backend.engine;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A fake engine process for the start-failure cases the real engine never produces. */
public final class StubEngine {

  private static final Pattern TOKEN =
      Pattern.compile(
          "\\{\"token\":\"([0-9a-f]{64})\",\"ollama_url\":\"http://127\\.0\\.0\\.1:11434\"}");

  private StubEngine() {}

  public static void main(String[] args) throws IOException {
    BufferedReader in =
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    PrintStream out = System.out;
    String line = in.readLine();
    Matcher token = TOKEN.matcher(line == null ? "" : line);
    switch (args[0]) {
      case "contract-2" -> out.println(ready("2.0"));
      case "failed" -> {
        out.println(
            "{\"event\":\"failed\",\"code\":\"INTERNAL_ERROR\",\"message\":\"stub cannot start\"}");
        out.flush();
        System.exit(2);
      }
      case "garbage" -> out.println("this is not a handshake");
      case "silent" -> {
        // Never answers.
      }
      case "exit" -> System.exit(1);
      case "where" -> {
        out.println(failed("runs in " + java.nio.file.Path.of("").toRealPath().toUri()));
        out.flush();
        System.exit(2);
      }
      case "check-token" -> {
        if (!token.matches()) {
          out.println(failed("token missing from stdin"));
        } else if (leaked(token.group(1))) {
          out.println(failed("token found in arguments or environment"));
        } else {
          out.println(ready("1.0"));
        }
      }
      case "leak-token" -> {
        // A misbehaving engine that repeats its token everywhere it can: the backend must not.
        String received = token.matches() ? token.group(1) : "";
        java.nio.file.Files.writeString(java.nio.file.Path.of(args[1]), received);
        System.err.println("received token " + received);
        System.err.flush();
        out.println(failed("cannot start with token " + received));
        out.flush();
        System.exit(2);
      }
      default -> throw new IllegalArgumentException(args[0]);
    }
    out.flush();
    while (in.read() != -1) {
      // Stays alive until stdin closes, like the real engine.
    }
  }

  private static boolean leaked(String token) {
    boolean inArguments =
        ProcessHandle.current()
            .info()
            .arguments()
            .map(a -> String.join(" ", a))
            .orElse("")
            .contains(token);
    boolean inEnvironment = System.getenv().values().stream().anyMatch(v -> v.contains(token));
    return inArguments || inEnvironment;
  }

  /** Port 1 is never an engine: the health check after a valid handshake fails. */
  private static String ready(String contract) {
    return "{\"event\":\"ready\",\"port\":1,\"engine_version\":\"0.0.0\",\"contract_version\":\""
        + contract
        + "\"}";
  }

  private static String failed(String message) {
    return "{\"event\":\"failed\",\"code\":\"INTERNAL_ERROR\",\"message\":\"" + message + "\"}";
  }
}
