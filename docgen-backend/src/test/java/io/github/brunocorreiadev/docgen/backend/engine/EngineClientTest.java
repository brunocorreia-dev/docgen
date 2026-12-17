package io.github.brunocorreiadev.docgen.backend.engine;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.EchoRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import java.io.IOException;
import java.io.OutputStream;
import java.io.StringReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** EngineClient against a fake engine: timeouts, broken streams and structured errors. */
class EngineClientTest {

  private static final String TOKEN = "ab".repeat(32);
  private static final UUID OPERATION = UUID.fromString("0b7e2a52-6c1d-4f7e-9a3b-2d5c8e1f4a60");

  private HttpServer server;
  private final List<String> authorizations = new CopyOnWriteArrayList<>();
  private final List<String> hosts = new CopyOnWriteArrayList<>();
  private EngineClient client;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.start();
    client =
        new EngineClient(
            server.getAddress().getPort(),
            TOKEN,
            Duration.ofSeconds(1),
            // The first request of a JVM can take over half a second on a busy Windows runner;
            // the slow-answer test still waits longer than this.
            Duration.ofMillis(1_500),
            Duration.ofMillis(500));
  }

  @AfterEach
  void stopServer() {
    client.close();
    server.stop(0);
  }

  private void respond(String path, int status, String body) {
    server.createContext(
        path,
        exchange -> {
          record(exchange);
          send(exchange, status, body);
        });
  }

  private void record(HttpExchange exchange) {
    authorizations.add(exchange.getRequestHeaders().getFirst("Authorization"));
    hosts.add(exchange.getRequestHeaders().getFirst("Host"));
  }

  private static void send(HttpExchange exchange, int status, String body) throws IOException {
    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    try (OutputStream out = exchange.getResponseBody()) {
      out.write(bytes);
    }
  }

  /** Streams the lines, pausing {@code pauseMillis} before the line at {@code pauseBefore}. */
  private void stream(List<String> lines, int pauseBefore, long pauseMillis) {
    server.createContext(
        "/v1/pipelines/echo",
        exchange -> {
          record(exchange);
          exchange.getRequestBody().readAllBytes();
          exchange.getResponseHeaders().set("Content-Type", "application/x-ndjson");
          exchange.sendResponseHeaders(200, 0);
          try (OutputStream out = exchange.getResponseBody()) {
            for (int i = 0; i < lines.size(); i++) {
              if (i == pauseBefore) {
                sleep(pauseMillis);
              }
              out.write((lines.get(i) + "\n").getBytes(StandardCharsets.UTF_8));
              out.flush();
            }
          } catch (IOException ignored) {
            // The client gave up on the stream.
          }
        });
  }

  private static String progress(int seq) {
    return "{\"type\":\"progress\",\"operation_id\":\""
        + OPERATION
        + "\",\"seq\":"
        + seq
        + ",\"stage\":\"echoing\"}";
  }

  private static String token(int seq, String text) {
    return "{\"type\":\"token\",\"operation_id\":\""
        + OPERATION
        + "\",\"seq\":"
        + seq
        + ",\"text\":\""
        + text
        + "\"}";
  }

  private static String result(int seq, String text) {
    return "{\"type\":\"result\",\"operation_id\":\""
        + OPERATION
        + "\",\"seq\":"
        + seq
        + ",\"payload\":{\"text\":\""
        + text
        + "\"},\"provenance\":{\"provider\":\"fake\","
        + "\"model\":\"echo\",\"prompt_version\":\"echo-v1\",\"result_schema_version\":\"1\"}}";
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private ResultEvent echo(List<StreamEvent> received) {
    return client.echo(new EchoRequest(OPERATION, "hi there", null), received::add);
  }

  @Test
  void healthSendsTheTokenToLoopback() {
    respond(
        "/v1/health",
        200,
        "{\"status\":\"degraded\",\"engine_version\":\"0.1.0\",\"contract_version\":\"1.1\","
            + "\"providers\":{}}");

    assertThat(client.health().status()).isEqualTo("degraded");
    assertThat(authorizations).containsExactly("Bearer " + TOKEN);
    assertThat(hosts).containsExactly("127.0.0.1:" + server.getAddress().getPort());
  }

  @Test
  void aContractErrorKeepsItsCode() {
    respond(
        "/v1/health",
        401,
        "{\"error\":{\"code\":\"UNAUTHORIZED\",\"message\":\"missing or invalid bearer token\"}}");

    assertThatThrownBy(client::health)
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.UNAUTHORIZED));
  }

  @Test
  void anAnswerOutsideTheContractIsInvalidOutput() {
    respond("/v1/health", 500, "<html>oops</html>");

    assertThatThrownBy(client::health)
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OUTPUT_INVALID));
  }

  @Test
  void aSlowAnswerTimesOut() {
    server.createContext(
        "/v1/health",
        exchange -> {
          sleep(2_000);
          send(exchange, 200, "{}");
        });

    assertThatThrownBy(client::health)
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.TIMEOUT));
  }

  @Test
  void aClosedPortMeansUnavailable() throws IOException {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      closedPort = socket.getLocalPort();
    }
    try (EngineClient unreachable =
        new EngineClient(
            closedPort,
            TOKEN,
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1))) {
      assertThatThrownBy(unreachable::health).isInstanceOf(EngineUnavailableException.class);
    }
  }

  @Test
  void aStreamDeliversEveryEventAndTheResult() {
    stream(List.of(progress(0), token(1, "hi "), token(2, "there"), result(3, "hi there")), -1, 0);
    List<StreamEvent> received = new ArrayList<>();

    ResultEvent result = echo(received);

    assertThat(result.payload()).containsEntry("text", "hi there");
    assertThat(received).extracting(StreamEvent::seq).containsExactly(0, 1, 2, 3);
  }

  @Test
  void aStreamErrorEventKeepsItsCode() {
    stream(
        List.of(
            progress(0),
            "{\"type\":\"error\",\"operation_id\":\""
                + OPERATION
                + "\",\"seq\":1,\"error\":"
                + "{\"code\":\"CANCELLED\",\"message\":\"operation cancelled by request\"}}"),
        -1,
        0);

    assertThatThrownBy(() -> echo(new ArrayList<>()))
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.CANCELLED));
  }

  @Test
  void aSequenceGapIsInvalidOutput() {
    stream(List.of(progress(0), token(2, "skipped one")), -1, 0);

    assertThatThrownBy(() -> echo(new ArrayList<>()))
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OUTPUT_INVALID));
  }

  @Test
  void aStreamThatStopsWithoutAnEndingIsInvalidOutput() {
    stream(List.of(progress(0), token(1, "cut")), -1, 0);

    assertThatThrownBy(() -> echo(new ArrayList<>()))
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OUTPUT_INVALID));
  }

  @Test
  void aBrokenLineIsInvalidOutput() {
    stream(List.of(progress(0), "{\"type\":\"token\",\"oops"), -1, 0);

    assertThatThrownBy(() -> echo(new ArrayList<>()))
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OUTPUT_INVALID));
  }

  @Test
  void aStreamThatGoesQuietTimesOut() {
    stream(List.of(progress(0), token(1, "late"), result(2, "late")), 1, 3_000);
    long started = System.nanoTime();

    assertThatThrownBy(() -> echo(new ArrayList<>()))
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.TIMEOUT));
    assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(2));
  }

  @Test
  void aLargeResultWithinTheLimitIsRead() {
    String text = "d".repeat(1_000_000);
    stream(List.of(progress(0), result(1, text)), -1, 0);

    ResultEvent result = echo(new ArrayList<>());

    assertThat(result.payload()).containsEntry("text", text);
  }

  @Test
  void aStreamLineAboveTheLimitIsRefusedBeforeItIsReadWhole() {
    stream(
        List.of(progress(0), token(1, "x".repeat(EngineClient.MAX_EVENT_CHARS)), result(2, "")),
        -1,
        0);

    assertThatThrownBy(() -> echo(new ArrayList<>()))
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OUTPUT_INVALID));
  }

  @Test
  void anAnswerAboveTheLimitIsInvalidOutput() {
    respond("/v1/health", 200, "{\"pad\":\"" + "x".repeat(EngineClient.MAX_RESPONSE_BYTES) + "\"}");

    assertThatThrownBy(client::health)
        .isInstanceOfSatisfying(
            EngineException.class, e -> assertThat(e.code()).isEqualTo(ErrorCode.OUTPUT_INVALID));
  }

  @Test
  void linesEndAtNewLinesAndDropACarriageReturn() throws IOException {
    EngineClient.LineReader reader =
        new EngineClient.LineReader(new StringReader("one\r\ntwo\n\nlast"), 10);

    assertThat(reader.next()).isEqualTo("one");
    assertThat(reader.next()).isEqualTo("two");
    assertThat(reader.next()).isEmpty();
    assertThat(reader.next()).isEqualTo("last");
    assertThat(reader.next()).isNull();
  }

  @Test
  void aLineOfExactlyTheLimitIsReadAndOneMoreIsRefused() throws IOException {
    EngineClient.LineReader reader =
        new EngineClient.LineReader(new StringReader("12345\r\n123456\n"), 5);

    assertThat(reader.next()).isEqualTo("12345");
    assertThatThrownBy(reader::next).isInstanceOf(EngineException.class);
  }
}
