package io.github.brunocorreiadev.docgen.api.events;

import io.github.brunocorreiadev.docgen.api.error.ApiException;
import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import io.github.brunocorreiadev.docgen.api.model.EventView;
import io.github.brunocorreiadev.docgen.api.security.ApiCredentials;
import io.github.brunocorreiadev.docgen.api.security.ApiPrincipal;
import io.github.brunocorreiadev.docgen.api.security.SessionEnded;
import io.github.brunocorreiadev.docgen.backend.events.EventLog;
import io.github.brunocorreiadev.docgen.backend.events.EventRecord;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * The open SSE streams of {@code GET /api/v1/events} (D-34).
 *
 * <p>Each stream runs on its own request thread, a virtual thread in server mode, and writes the
 * response directly: wait for a commit in the {@link EventLog}, read what is new, write it, flush.
 * No SseEmitter and no executor: a blocked virtual thread costs almost nothing, and the loop reads
 * top to bottom.
 *
 * <p>Where a stream starts:
 *
 * <ul>
 *   <li>without {@code Last-Event-ID}: at the newest event, so only what happens next is sent;
 *   <li>with an id the log still covers: right after it, so what was missed is replayed;
 *   <li>with an id that is malformed, newer than anything logged (another database, a restored
 *       backup) or older than what is kept: a {@code stream.reset}, then the newest event. The
 *       client reloads its state through the REST endpoints.
 * </ul>
 *
 * <p>A stream ends when the client goes away, its session ends (logout) or the server stops. A
 * client holds at most {@link #MAX_STREAMS_PER_CLIENT} streams at a time: each one keeps a
 * connection and a thread.
 */
@Component
public class EventStreams implements SmartLifecycle {

  /** Open streams per principal (api-conventions, section 7). */
  public static final int MAX_STREAMS_PER_CLIENT = 4;

  /** Events read per query; a long replay is sent in several batches. */
  static final int BATCH = 200;

  // Up to 19 digits fits a long; the server sends 16.
  private static final Pattern EVENT_ID = Pattern.compile("[0-9]{1,18}");
  private static final byte[] KEEP_ALIVE = ": keep-alive\n\n".getBytes(StandardCharsets.UTF_8);
  private static final Logger log = LoggerFactory.getLogger(EventStreams.class);

  private final EventLog events;
  private final ApiCredentials credentials;
  private final JsonMapper json;
  private final Clock clock;
  private final Duration keepAlive;
  private final Map<String, Integer> openStreams = new ConcurrentHashMap<>();
  private volatile boolean running;

  EventStreams(
      EventLog events,
      ApiCredentials credentials,
      JsonMapper json,
      Clock clock,
      @Value("${docgen.events.keep-alive:15s}") Duration keepAlive) {
    this.events = events;
    this.credentials = credentials;
    this.json = json;
    this.clock = clock;
    this.keepAlive = keepAlive;
  }

  /**
   * Streams events to {@code response} until the client leaves, its session ends or the server
   * stops.
   *
   * @param taskId only this task's events, or all when null; the caller has checked that it exists
   * @throws ApiException {@code RATE_LIMITED} when the client already holds the maximum of streams
   */
  public void serve(
      ApiPrincipal principal, UUID taskId, String lastEventId, HttpServletResponse response) {
    String client = principal.key();
    if (!acquire(client)) {
      throw new ApiException(
          ErrorCode.RATE_LIMITED,
          "At most " + MAX_STREAMS_PER_CLIENT + " event streams at a time; close one first.");
    }
    try {
      response.setStatus(HttpServletResponse.SC_OK);
      response.setContentType(MediaType.TEXT_EVENT_STREAM_VALUE);
      response.setCharacterEncoding(StandardCharsets.UTF_8.name());
      OutputStream out = response.getOutputStream();
      long cursor = start(lastEventId, taskId, out);
      // Commits the headers now: the browser's EventSource reports "open" before any event.
      response.flushBuffer();
      follow(principal, taskId, cursor, out);
    } catch (IOException e) {
      // The client went away (tab closed, network gone): nothing left to answer.
      log.debug("Event stream closed by the client: {}", e.toString());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } finally {
      release(client);
    }
  }

  private long start(String lastEventId, UUID taskId, OutputStream out) throws IOException {
    long newest = events.newest();
    if (lastEventId == null) {
      return newest;
    }
    String trimmed = lastEventId.strip();
    if (EVENT_ID.matcher(trimmed).matches()) {
      long last = Long.parseLong(trimmed);
      if (last <= newest && !missedPruned(last, newest)) {
        return last;
      }
    }
    write(out, EventView.reset(newest, taskId, clock.instant(), json.createObjectNode()));
    return newest;
  }

  /**
   * Whether events after {@code last} were pruned. Ids have gaps (rolled-back transactions), so an
   * id just below the oldest kept may have been a gap: the client then reloads once for nothing,
   * which is safe.
   */
  private boolean missedPruned(long last, long newest) {
    OptionalLong oldest = events.oldest();
    return oldest.isPresent() ? last < oldest.getAsLong() - 1 : last < newest;
  }

  private void follow(ApiPrincipal principal, UUID taskId, long cursor, OutputStream out)
      throws IOException, InterruptedException {
    long lastWrite = System.nanoTime();
    while (running && credentials.isActive(principal)) {
      long upTo = events.newest();
      if (upTo > cursor) {
        List<EventRecord> batch = events.after(cursor, upTo, taskId, BATCH);
        for (EventRecord event : batch) {
          write(out, EventView.of(event, json.readTree(event.payload())));
        }
        // A full batch may stop short of upTo: continue right after its last event.
        cursor = batch.size() == BATCH ? batch.getLast().id() : upTo;
        if (!batch.isEmpty()) {
          out.flush();
          lastWrite = System.nanoTime();
        }
        continue;
      }
      long quiet = System.nanoTime() - lastWrite;
      Duration wait = keepAlive.minusNanos(quiet);
      if (wait.isNegative() || wait.isZero()) {
        // Keeps proxies from closing an idle connection, and finds out when the client has left:
        // writing to a closed connection fails.
        out.write(KEEP_ALIVE);
        out.flush();
        lastWrite = System.nanoTime();
        continue;
      }
      // A wake-up without a new event (server stopping, a logout) ends the wait only if it
      // concerns this stream: the loop condition then ends the stream.
      events.awaitNewer(cursor, wait, () -> !running || !credentials.isActive(principal));
    }
  }

  private void write(OutputStream out, EventView event) throws IOException {
    // One data line: the JSON writer escapes line breaks inside strings, so the payload cannot end
    // the message early or inject an SSE field.
    String message =
        "id: "
            + event.id()
            + "\nevent: "
            + event.type()
            + "\ndata: "
            + json.writeValueAsString(event)
            + "\n\n";
    out.write(message.getBytes(StandardCharsets.UTF_8));
  }

  private boolean acquire(String client) {
    boolean[] granted = {false};
    openStreams.compute(
        client,
        (key, open) -> {
          int count = open == null ? 0 : open;
          if (count >= MAX_STREAMS_PER_CLIENT) {
            return open;
          }
          granted[0] = true;
          return count + 1;
        });
    return granted[0];
  }

  private void release(String client) {
    openStreams.computeIfPresent(client, (key, open) -> open <= 1 ? null : open - 1);
  }

  /** Streams open now, for tests. */
  int openStreams() {
    return openStreams.values().stream().mapToInt(Integer::intValue).sum();
  }

  /** A logout ends that session's streams now, not at their next keep-alive. */
  @EventListener
  void on(SessionEnded ended) {
    events.wakeAll();
  }

  @Override
  public void start() {
    running = true;
  }

  /**
   * Ends every stream. Runs before the web server's graceful shutdown (a higher phase stops first),
   * which waits for open requests: without this, each stream would hold it up until the shutdown
   * timeout.
   */
  @Override
  public void stop() {
    running = false;
    events.wakeAll();
  }

  @Override
  public boolean isRunning() {
    return running;
  }

  @Override
  public int getPhase() {
    return DEFAULT_PHASE;
  }
}
