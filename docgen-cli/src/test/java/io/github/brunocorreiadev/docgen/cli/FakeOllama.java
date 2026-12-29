package io.github.brunocorreiadev.docgen.cli;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Answers the questions that say how Ollama is, as Ollama does, and refuses any other: a test that
 * starts it also proves that the command asked for no answer of a model and for no download.
 */
final class FakeOllama implements AutoCloseable {

  static final String VERSION = "9.8.7";

  private final HttpServer server;
  private final List<String> requests = new CopyOnWriteArrayList<>();

  private FakeOllama(HttpServer server) {
    this.server = server;
  }

  static FakeOllama with(String... models) throws IOException {
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    FakeOllama ollama = new FakeOllama(server);
    server.createContext("/", exchange -> ollama.answer(exchange, models));
    server.start();
    return ollama;
  }

  String url() {
    return "http://127.0.0.1:" + server.getAddress().getPort();
  }

  /** The address of an Ollama that is not running. */
  static String off() throws IOException {
    try (FakeOllama ollama = with()) {
      return ollama.url();
    }
  }

  /** Method and path of everything asked, such as {@code GET /api/tags}. */
  List<String> requests() {
    return List.copyOf(requests);
  }

  private void answer(HttpExchange exchange, String... models) throws IOException {
    String request = exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath();
    requests.add(request);
    String body =
        switch (request) {
          case "GET /api/version" -> "{\"version\":\"" + VERSION + "\"}";
          case "GET /api/tags" ->
              Stream.of(models)
                  .map(FakeOllama::model)
                  .collect(Collectors.joining(",", "{\"models\":[", "]}"));
          default -> null;
        };
    byte[] bytes =
        (body == null ? "{\"error\":\"not here\"}" : body).getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(body == null ? 404 : 200, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  private static String model(String name) {
    return """
    {"name":"%s","model":"%s","modified_at":"2026-12-01T10:00:00Z","size":4683087332,
     "digest":"%s","details":{"family":"llama","parameter_size":"8.0B",
     "quantization_level":"Q4_K_M"}}\
    """
        .formatted(name, name, "a".repeat(64));
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
