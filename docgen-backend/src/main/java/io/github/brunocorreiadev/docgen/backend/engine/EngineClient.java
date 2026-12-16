package io.github.brunocorreiadev.docgen.backend.engine;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CancelResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ChatRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.CodeAnalysisRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.DocumentRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.EchoRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.HealthResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.InferenceTestRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelDeleteResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelDetails;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelListResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelPullRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ModelRequest;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ResultEvent;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ShutdownResponse;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.StreamEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import tools.jackson.core.JacksonException;

/**
 * HTTP client of one running engine (JDK {@link HttpClient}, no other library — D-01).
 *
 * <p>Every request carries the session token. Timeouts (ADR 0004): connect, response headers, and
 * inactivity between two lines of a stream. Errors become {@link EngineException} with the
 * contract's code, or {@link EngineUnavailableException} when the engine cannot be reached.
 */
public final class EngineClient implements AutoCloseable {

  private static final String NDJSON = "application/x-ndjson";

  private final URI base;
  private final String authorization;
  private final Duration requestTimeout;
  private final Duration streamInactivityTimeout;
  private final HttpClient http;
  private final ScheduledExecutorService watchdog;

  public EngineClient(int port, String token, EngineProperties properties) {
    this(
        port,
        token,
        properties.connectTimeout(),
        properties.requestTimeout(),
        properties.streamInactivityTimeout());
  }

  EngineClient(
      int port,
      String token,
      Duration connectTimeout,
      Duration requestTimeout,
      Duration streamInactivityTimeout) {
    this.base = URI.create("http://127.0.0.1:" + port);
    this.authorization = "Bearer " + Objects.requireNonNull(token, "token");
    this.requestTimeout = requestTimeout;
    this.streamInactivityTimeout = streamInactivityTimeout;
    this.http =
        HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(connectTimeout)
            .followRedirects(HttpClient.Redirect.NEVER)
            .proxy(HttpClient.Builder.NO_PROXY)
            .build();
    this.watchdog =
        Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("engine-stream-watchdog").factory());
  }

  public int port() {
    return base.getPort();
  }

  public HealthResponse health() {
    return send(request("/v1/health").GET().build(), 200, HealthResponse.class);
  }

  public ShutdownResponse shutdown() {
    return send(
        request("/v1/shutdown").POST(HttpRequest.BodyPublishers.noBody()).build(),
        202,
        ShutdownResponse.class);
  }

  public CancelResponse cancel(UUID operationId) {
    return send(
        request("/v1/operations/" + operationId + "/cancel")
            .POST(HttpRequest.BodyPublishers.noBody())
            .build(),
        202,
        CancelResponse.class);
  }

  /**
   * Runs the echo pipeline, passing every event to {@code onEvent}, and returns the final result.
   *
   * @throws EngineException with code {@code CANCELLED} when the operation was cancelled, or the
   *     code of any other {@code error} event
   */
  public ResultEvent echo(EchoRequest echoRequest, Consumer<StreamEvent> onEvent) {
    HttpRequest httpRequest =
        request("/v1/pipelines/echo")
            .header("Content-Type", "application/json")
            .header("Accept", NDJSON)
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    EngineContract.JSON.writeValueAsString(echoRequest)))
            .build();
    return stream(httpRequest, echoRequest.operationId(), onEvent);
  }

  // ---------- Models (1.2) ----------

  public ModelListResponse listModels() {
    return send(request("/v1/models").GET().build(), 200, ModelListResponse.class);
  }

  /**
   * @throws EngineException with code {@code MODEL_NOT_FOUND} when the model is not installed
   */
  public ModelDetails modelDetails(String name) {
    return send(post("/v1/models/details", new ModelRequest(name)), 200, ModelDetails.class);
  }

  public ModelDeleteResponse deleteModel(String name) {
    return send(post("/v1/models/delete", new ModelRequest(name)), 200, ModelDeleteResponse.class);
  }

  public ResultEvent pullModel(ModelPullRequest pull, Consumer<StreamEvent> onEvent) {
    return stream(streamRequest("/v1/models/pull", pull), pull.operationId(), onEvent);
  }

  // ---------- Pipelines (1.2) ----------

  public ResultEvent inferenceTest(InferenceTestRequest test, Consumer<StreamEvent> onEvent) {
    return stream(streamRequest("/v1/pipelines/inference-test", test), test.operationId(), onEvent);
  }

  public ResultEvent codeAnalysis(CodeAnalysisRequest analysis, Consumer<StreamEvent> onEvent) {
    return stream(
        streamRequest("/v1/pipelines/code-analysis", analysis), analysis.operationId(), onEvent);
  }

  public ResultEvent document(DocumentRequest document, Consumer<StreamEvent> onEvent) {
    return stream(
        streamRequest("/v1/pipelines/documents", document), document.operationId(), onEvent);
  }

  public ResultEvent requirementsReview(
      EngineContract.RequirementsReviewRequest review, Consumer<StreamEvent> onEvent) {
    return stream(
        streamRequest("/v1/pipelines/requirements-review", review), review.operationId(), onEvent);
  }

  public ResultEvent chat(ChatRequest chat, Consumer<StreamEvent> onEvent) {
    return stream(streamRequest("/v1/pipelines/chat", chat), chat.operationId(), onEvent);
  }

  private HttpRequest post(String path, Object body) {
    return request(path)
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(EngineContract.JSON.writeValueAsString(body)))
        .build();
  }

  private HttpRequest streamRequest(String path, Object body) {
    return request(path)
        .header("Content-Type", "application/json")
        .header("Accept", NDJSON)
        .POST(HttpRequest.BodyPublishers.ofString(EngineContract.JSON.writeValueAsString(body)))
        .build();
  }

  private HttpRequest.Builder request(String path) {
    return HttpRequest.newBuilder(base.resolve(path))
        .timeout(requestTimeout)
        .header("Authorization", authorization);
  }

  private <T> T send(HttpRequest request, int expectedStatus, Class<T> type) {
    HttpResponse<String> response;
    try {
      response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    } catch (HttpTimeoutException e) {
      throw new EngineException(ErrorCode.TIMEOUT, "engine did not answer in time", e);
    } catch (IOException e) {
      throw new EngineUnavailableException("engine could not be reached", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new EngineUnavailableException("interrupted while calling the engine", e);
    }
    if (response.statusCode() != expectedStatus) {
      throw error(response.statusCode(), response.body());
    }
    try {
      return EngineContract.JSON.readValue(response.body(), type);
    } catch (JacksonException e) {
      throw new EngineException(ErrorCode.OUTPUT_INVALID, "engine answer breaks the contract", e);
    }
  }

  private ResultEvent stream(HttpRequest request, UUID operationId, Consumer<StreamEvent> onEvent) {
    HttpResponse<InputStream> response;
    try {
      response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
    } catch (HttpTimeoutException e) {
      throw new EngineException(ErrorCode.TIMEOUT, "engine did not answer in time", e);
    } catch (IOException e) {
      throw new EngineUnavailableException("engine could not be reached", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new EngineUnavailableException("interrupted while calling the engine", e);
    }
    try (InputStream body = response.body()) {
      if (response.statusCode() != 200) {
        throw error(response.statusCode(), new String(body.readAllBytes(), StandardCharsets.UTF_8));
      }
      return readEvents(body, operationId, onEvent);
    } catch (IOException e) {
      throw new EngineUnavailableException("engine stream failed", e);
    }
  }

  private ResultEvent readEvents(InputStream body, UUID operationId, Consumer<StreamEvent> onEvent)
      throws IOException {
    AtomicLong lastActivity = new AtomicLong(System.nanoTime());
    AtomicBoolean timedOut = new AtomicBoolean();
    long limitNanos = streamInactivityTimeout.toNanos();
    ScheduledFuture<?> check =
        watchdog.scheduleAtFixedRate(
            () -> {
              if (System.nanoTime() - lastActivity.get() > limitNanos) {
                timedOut.set(true);
                closeQuietly(body);
              }
            },
            100,
            100,
            TimeUnit.MILLISECONDS);
    try {
      BufferedReader reader =
          new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
      int expectedSeq = 0;
      String line;
      while ((line = reader.readLine()) != null) {
        lastActivity.set(System.nanoTime());
        if (line.isBlank()) {
          continue;
        }
        StreamEvent event = parseEvent(line);
        if (!operationId.equals(event.operationId()) || event.seq() != expectedSeq) {
          throw new EngineException(
              ErrorCode.OUTPUT_INVALID, "stream event out of order or for another operation");
        }
        expectedSeq++;
        onEvent.accept(event);
        if (event instanceof ResultEvent result) {
          return result;
        }
        if (event instanceof ErrorEvent failed) {
          throw new EngineException(failed.error().code(), failed.error().message());
        }
      }
    } catch (IOException e) {
      if (timedOut.get()) {
        throw new EngineException(ErrorCode.TIMEOUT, "engine stream went quiet", e);
      }
      throw e;
    } finally {
      check.cancel(false);
    }
    if (timedOut.get()) {
      throw new EngineException(ErrorCode.TIMEOUT, "engine stream went quiet");
    }
    throw new EngineException(ErrorCode.OUTPUT_INVALID, "stream ended without a result or error");
  }

  private static StreamEvent parseEvent(String line) {
    try {
      return EngineContract.JSON.readValue(line, StreamEvent.class);
    } catch (JacksonException e) {
      throw new EngineException(ErrorCode.OUTPUT_INVALID, "stream event breaks the contract", e);
    }
  }

  private static EngineException error(int status, String body) {
    try {
      ErrorResponse response = EngineContract.JSON.readValue(body, ErrorResponse.class);
      if (response.error() != null && response.error().code() != null) {
        return new EngineException(response.error().code(), response.error().message());
      }
    } catch (JacksonException ignored) {
      // Falls through to the generic error below.
    }
    return new EngineException(
        ErrorCode.OUTPUT_INVALID, "engine answered HTTP " + status + " without a contract error");
  }

  private static void closeQuietly(InputStream body) {
    try {
      body.close();
    } catch (IOException ignored) {
      // The stream is being abandoned.
    }
  }

  @Override
  public void close() {
    watchdog.shutdownNow();
    http.close();
  }
}
