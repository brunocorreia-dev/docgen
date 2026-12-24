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
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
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

  /**
   * Longest line of a stream, in characters. The largest event is a result with a whole document
   * (the engine stops a model at 400,000 characters) and its provenance; anything longer is a
   * broken or hostile engine, and is refused before it fills the heap.
   */
  static final int MAX_EVENT_CHARS = 4 * 1024 * 1024;

  /** Largest answer of a request that does not stream, and of an error. */
  static final int MAX_RESPONSE_BYTES = 1024 * 1024;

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

  /** One step of the planner (1.5): its tool calls, or the plan. */
  public ResultEvent plannerStep(
      EngineContract.PlannerStepRequest step, Consumer<StreamEvent> onEvent) {
    return stream(streamRequest("/v1/agents/planner/step", step), step.operationId(), onEvent);
  }

  /** One step of the executor (1.6): its tool calls, or a change set. */
  public ResultEvent executorStep(
      EngineContract.ExecutorStepRequest step, Consumer<StreamEvent> onEvent) {
    return stream(streamRequest("/v1/agents/executor/step", step), step.operationId(), onEvent);
  }

  /** One step of the reviewer (1.7): its tool calls, or a review. */
  public ResultEvent reviewerStep(
      EngineContract.AgentStepRequest step, Consumer<StreamEvent> onEvent) {
    return stream(streamRequest("/v1/agents/reviewer/step", step), step.operationId(), onEvent);
  }

  /** One step of the debugger (1.7): its tool calls, or a diagnosis. */
  public ResultEvent debuggerStep(
      EngineContract.AgentStepRequest step, Consumer<StreamEvent> onEvent) {
    return stream(streamRequest("/v1/agents/debugger/step", step), step.operationId(), onEvent);
  }

  /** One step of the documenter (1.7): its tool calls, or a change set. */
  public ResultEvent documenterStep(
      EngineContract.AgentStepRequest step, Consumer<StreamEvent> onEvent) {
    return stream(streamRequest("/v1/agents/documenter/step", step), step.operationId(), onEvent);
  }

  /** The notes the memory agent proposes for a finished task (1.7): a single call. */
  public ResultEvent memoryNotes(
      EngineContract.MemoryNotesRequest request, Consumer<StreamEvent> onEvent) {
    return stream(
        streamRequest("/v1/agents/memory/notes", request), request.operationId(), onEvent);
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
    HttpResponse<byte[]> response;
    try {
      response = http.send(request, info -> new LimitedBody(MAX_RESPONSE_BYTES));
    } catch (HttpTimeoutException e) {
      throw new EngineException(ErrorCode.TIMEOUT, "engine did not answer in time", e);
    } catch (IOException e) {
      if (causedBy(e, ResponseTooLargeException.class)) {
        throw new EngineException(ErrorCode.OUTPUT_INVALID, "engine answer is too large", e);
      }
      throw new EngineUnavailableException("engine could not be reached", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new EngineUnavailableException("interrupted while calling the engine", e);
    }
    String body = new String(response.body(), StandardCharsets.UTF_8);
    if (response.statusCode() != expectedStatus) {
      throw error(response.statusCode(), body);
    }
    try {
      return EngineContract.JSON.readValue(body, type);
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
        throw error(
            response.statusCode(),
            new String(body.readNBytes(MAX_RESPONSE_BYTES), StandardCharsets.UTF_8));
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
      LineReader reader =
          new LineReader(new InputStreamReader(body, StandardCharsets.UTF_8), MAX_EVENT_CHARS);
      int expectedSeq = 0;
      String line;
      while ((line = reader.next()) != null) {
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

  private static boolean causedBy(Throwable failure, Class<? extends Throwable> type) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (type.isInstance(cause)) {
        return true;
      }
    }
    return false;
  }

  /** An answer longer than the client accepts. */
  static final class ResponseTooLargeException extends IOException {
    ResponseTooLargeException(long limit) {
      super("answer longer than " + limit + " bytes");
    }
  }

  /**
   * Collects an answer's bytes up to a limit, and stops reading as soon as it is passed, so that a
   * broken engine cannot fill the heap. Keeps the timing of the JDK's own handlers.
   */
  static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
    private final HttpResponse.BodySubscriber<byte[]> bytes =
        HttpResponse.BodySubscribers.ofByteArray();
    private final long limit;
    private long received;
    private boolean refused;
    private Flow.Subscription subscription;

    LimitedBody(long limit) {
      this.limit = limit;
    }

    @Override
    public CompletionStage<byte[]> getBody() {
      return bytes.getBody();
    }

    @Override
    public void onSubscribe(Flow.Subscription subscription) {
      this.subscription = subscription;
      bytes.onSubscribe(subscription);
    }

    @Override
    public void onNext(List<ByteBuffer> items) {
      if (refused) {
        return;
      }
      for (ByteBuffer item : items) {
        received += item.remaining();
      }
      if (received > limit) {
        refused = true;
        subscription.cancel();
        bytes.onError(new ResponseTooLargeException(limit));
        return;
      }
      bytes.onNext(items);
    }

    @Override
    public void onError(Throwable throwable) {
      if (!refused) {
        bytes.onError(throwable);
      }
    }

    @Override
    public void onComplete() {
      if (!refused) {
        bytes.onComplete();
      }
    }
  }

  /**
   * Reads lines ended by {@code \n} (an {@code \r} before it is dropped), refusing any line longer
   * than a limit before it is read whole; {@link java.io.BufferedReader#readLine()} has no limit.
   */
  static final class LineReader {
    private final Reader in;
    private final int maxChars;
    private final char[] buffer = new char[8192];
    private int position;
    private int end;

    LineReader(Reader in, int maxChars) {
      this.in = in;
      this.maxChars = maxChars;
    }

    /** The next line, or null at the end of the stream. */
    String next() throws IOException {
      StringBuilder line = null;
      while (true) {
        if (position == end) {
          end = in.read(buffer);
          position = 0;
          if (end <= 0) {
            end = 0;
            return line == null ? null : strip(line);
          }
        }
        int start = position;
        while (position < end && buffer[position] != '\n') {
          position++;
        }
        if (line == null) {
          line = new StringBuilder(Math.min(maxChars, Math.max(64, position - start)));
        }
        if (line.length() + (position - start) > maxChars + 1) {
          throw new EngineException(ErrorCode.OUTPUT_INVALID, "stream event is too long");
        }
        line.append(buffer, start, position - start);
        if (position < end) {
          position++;
          return strip(line);
        }
      }
    }

    private String strip(StringBuilder line) {
      int length = line.length();
      if (length > 0 && line.charAt(length - 1) == '\r') {
        length--;
      }
      if (length > maxChars) {
        throw new EngineException(ErrorCode.OUTPUT_INVALID, "stream event is too long");
      }
      return line.substring(0, length);
    }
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
