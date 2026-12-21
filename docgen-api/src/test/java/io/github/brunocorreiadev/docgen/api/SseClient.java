package io.github.brunocorreiadev.docgen.api;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * A minimal SSE client for the tests: it reads the stream line by line on its own thread, as a
 * browser's EventSource does, and hands over whole messages. {@code RawHttp} cannot do this: it
 * reads a response to the end.
 */
public final class SseClient implements AutoCloseable {

  /** One SSE message, or a comment ({@code event} is {@link #COMMENT}, the text in data). */
  public record Message(String id, String event, String data) {}

  public static final String COMMENT = ":";

  /** Put in the queue when the server ends the stream. */
  private static final Message END = new Message(null, null, null);

  private static final HttpClient HTTP =
      HttpClient.newBuilder()
          .version(HttpClient.Version.HTTP_1_1)
          .proxy(HttpClient.Builder.NO_PROXY)
          .connectTimeout(Duration.ofSeconds(5))
          .build();

  private final HttpResponse<Stream<String>> response;
  private final BlockingQueue<Message> messages = new LinkedBlockingQueue<>();
  private final Thread reader;

  private SseClient(HttpResponse<Stream<String>> response) {
    this.response = response;
    this.reader = Thread.ofVirtual().start(this::read);
  }

  /** Opens {@code target} (a path with its query) with the given headers. */
  public static SseClient open(int port, String target, Map<String, String> headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + target))
            .header("Accept", "text/event-stream")
            .GET();
    headers.forEach(request::header);
    return new SseClient(HTTP.send(request.build(), HttpResponse.BodyHandlers.ofLines()));
  }

  public int status() {
    return response.statusCode();
  }

  public Optional<String> header(String name) {
    return response.headers().firstValue(name);
  }

  /** The next message or comment, or empty when none comes in time or the stream ended. */
  public Optional<Message> next(Duration timeout) throws InterruptedException {
    Message message = messages.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
    if (message == END) {
      messages.add(END); // stays ended for later calls
      return Optional.empty();
    }
    return Optional.ofNullable(message);
  }

  /** The next message that is not a comment; fails when none comes in time. */
  public Message nextEvent(Duration timeout) throws InterruptedException {
    long deadline = System.nanoTime() + timeout.toNanos();
    while (true) {
      Duration left = Duration.ofNanos(deadline - System.nanoTime());
      Message message =
          next(left.isNegative() ? Duration.ZERO : left)
              .orElseThrow(() -> new AssertionError("No event within " + timeout));
      if (!COMMENT.equals(message.event())) {
        return message;
      }
    }
  }

  /**
   * The events that arrive within {@code quiet} of each other, comments left out. Only an event
   * restarts the wait: keep-alive comments come more often than {@code quiet} in the tests.
   */
  public List<Message> drain(Duration quiet) throws InterruptedException {
    List<Message> events = new ArrayList<>();
    long deadline = System.nanoTime() + quiet.toNanos();
    while (true) {
      long left = deadline - System.nanoTime();
      if (left <= 0) {
        return events;
      }
      Optional<Message> message = next(Duration.ofNanos(left));
      if (message.isEmpty()) {
        return events;
      }
      if (!COMMENT.equals(message.get().event())) {
        events.add(message.get());
        deadline = System.nanoTime() + quiet.toNanos();
      }
    }
  }

  /** Whether the server ended the stream within {@code timeout}. */
  public boolean awaitEnd(Duration timeout) throws InterruptedException {
    reader.join(timeout);
    return !reader.isAlive();
  }

  private void read() {
    try (Stream<String> lines = response.body()) {
      String id = null;
      String event = null;
      StringBuilder data = null;
      Iterator<String> iterator = lines.iterator();
      while (iterator.hasNext()) {
        String line = iterator.next();
        if (line.isEmpty()) {
          if (data != null || event != null) {
            messages.add(new Message(id, event, data == null ? null : data.toString()));
          }
          id = null;
          event = null;
          data = null;
        } else if (line.startsWith(":")) {
          messages.add(new Message(null, COMMENT, line.substring(1).strip()));
        } else if (line.startsWith("id: ")) {
          id = line.substring(4);
        } else if (line.startsWith("event: ")) {
          event = line.substring(7);
        } else if (line.startsWith("data: ")) {
          data = data == null ? new StringBuilder() : data.append('\n');
          data.append(line.substring(6));
        } else {
          messages.add(new Message(null, "unexpected", line));
        }
      }
    } catch (RuntimeException e) {
      // The connection closed under the reader: the stream ended.
    } finally {
      messages.add(END);
    }
  }

  @Override
  public void close() {
    response.body().close();
    reader.interrupt();
  }
}
