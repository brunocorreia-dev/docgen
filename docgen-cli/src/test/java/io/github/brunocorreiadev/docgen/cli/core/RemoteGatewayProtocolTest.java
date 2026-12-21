package io.github.brunocorreiadev.docgen.cli.core;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.ExitCodes;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * What {@link RemoteGateway} does with answers a real server never gives: small fake servers keep
 * the token where it belongs and show that a server the CLI cannot understand is reported, not
 * guessed at.
 */
class RemoteGatewayProtocolTest {

  private static final String TOKEN = RemoteGatewayTest.TOKEN;

  private final List<HttpServer> servers = new java.util.ArrayList<>();

  @AfterEach
  void stopServers() {
    servers.forEach(s -> s.stop(0));
  }

  private HttpServer fake(HttpHandler handler) throws IOException {
    HttpServer server =
        HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.createContext("/", handler);
    server.start();
    servers.add(server);
    return server;
  }

  private RemoteGateway gatewayTo(HttpServer server) {
    return new RemoteGateway(RemoteGatewayTest.discovery(server.getAddress().getPort()), "1.2.3");
  }

  @Test
  void sendsTheTokenAndNamesItself() throws Exception {
    Map<String, String> seen = new ConcurrentHashMap<>();
    HttpServer server =
        fake(exchange -> {
          seen.put("auth", exchange.getRequestHeaders().getFirst("Authorization"));
          seen.put("agent", exchange.getRequestHeaders().getFirst("User-Agent"));
          seen.put("query", exchange.getRequestURI().getRawQuery());
          RemoteGatewayTest.respond(exchange, 200, "{\"items\":[],\"nextCursor\":null}");
        });

    try (RemoteGateway gateway = gatewayTo(server)) {
      gateway.tasks(
          new Gateway.TaskFilter(
              null, Set.of(TaskState.PLANNING, TaskState.CREATED), false, true, 5, "a b+c"));
    }

    assertThat(seen.get("auth")).isEqualTo("Bearer " + TOKEN);
    assertThat(seen.get("agent")).isEqualTo("docgen-cli/1.2.3");
    // Encoded, and the states in a stable order.
    assertThat(seen.get("query"))
        .isEqualTo("limit=5&sort=createdAt&order=desc&cursor=a+b%2Bc&state=CREATED&state=PLANNING");
  }

  @Test
  void doesNotFollowARedirectWithTheToken() throws Exception {
    AtomicInteger elsewhere = new AtomicInteger();
    HttpServer other =
        fake(exchange -> {
          elsewhere.incrementAndGet();
          RemoteGatewayTest.respond(exchange, 200, "{}");
        });
    HttpServer server =
        fake(exchange -> {
          exchange
              .getResponseHeaders()
              .add("Location", "http://127.0.0.1:" + other.getAddress().getPort() + "/");
          RemoteGatewayTest.respond(exchange, 302, "");
        });

    try (RemoteGateway gateway = gatewayTo(server)) {
      RemoteGatewayTest.assertRefused(gateway::status, ExitCodes.FAILURE, "INTERNAL_ERROR")
          .satisfies(e -> assertThat(e.getMessage()).contains("answered HTTP 302"));
    }
    assertThat(elsewhere).hasValue(0);
  }

  @Test
  void anAnswerThatIsNotAProblemIsReportedByItsStatus() throws Exception {
    HttpServer server =
        fake(exchange -> RemoteGatewayTest.respond(exchange, 502, "<html>Bad gateway</html>"));

    try (RemoteGateway gateway = gatewayTo(server)) {
      RemoteGatewayTest.assertRefused(gateway::status, ExitCodes.FAILURE, "INTERNAL_ERROR")
          .satisfies(e -> assertThat(e.getMessage()).contains("answered HTTP 502"));
    }
  }

  @Test
  void aSuccessThatIsNotTheExpectedDocumentIsAFailure() throws Exception {
    HttpServer server = fake(exchange -> RemoteGatewayTest.respond(exchange, 200, "not json"));

    try (RemoteGateway gateway = gatewayTo(server)) {
      RemoteGatewayTest.assertRefused(gateway::status, ExitCodes.FAILURE, "INTERNAL_ERROR")
          .satisfies(e -> assertThat(e.getMessage()).contains("cannot read"));
    }
  }

  @Test
  void aCodeThisCliDoesNotKnowKeepsItsNameAndFails() throws Exception {
    HttpServer server =
        fake(exchange ->
            RemoteGatewayTest.respond(
                exchange,
                409,
                "{\"status\":409,\"code\":\"SOMETHING_NEW\",\"detail\":\"New refusal.\"}"));

    try (RemoteGateway gateway = gatewayTo(server)) {
      RemoteGatewayTest.assertRefused(gateway::status, ExitCodes.FAILURE, "SOMETHING_NEW")
          .satisfies(e -> assertThat(e.getMessage()).isEqualTo("New refusal."));
    }
  }

  @Test
  void waitsOnceWhenRateLimited() throws Exception {
    AtomicInteger calls = new AtomicInteger();
    HttpServer server =
        fake(exchange -> {
          if (calls.incrementAndGet() == 1) {
            exchange.getResponseHeaders().add("Retry-After", "1");
            RemoteGatewayTest.respond(exchange, 429, "{\"status\":429,\"code\":\"RATE_LIMITED\"}");
          } else {
            RemoteGatewayTest.respond(exchange, 200, "{\"items\":[],\"nextCursor\":null}");
          }
        });

    try (RemoteGateway gateway = gatewayTo(server)) {
      assertThat(gateway.projects()).isEmpty();
    }
    assertThat(calls).hasValue(2);
  }

  @Test
  void aSecondRateLimitIsReported() throws Exception {
    HttpServer server =
        fake(exchange -> {
          exchange.getResponseHeaders().add("Retry-After", "1");
          RemoteGatewayTest.respond(exchange, 429, "{\"status\":429,\"code\":\"RATE_LIMITED\"}");
        });

    try (RemoteGateway gateway = gatewayTo(server)) {
      // This Problem has neither detail nor title: the user still gets a sentence.
      RemoteGatewayTest.assertRefused(gateway::projects, ExitCodes.UNAVAILABLE, "RATE_LIMITED")
          .satisfies(e -> assertThat(e.getMessage()).contains("HTTP 429"))
          .satisfies(e -> assertThat(e.hint()).contains("Wait a few seconds"));
    }
  }

  @Test
  void aServerThatIsGoneIsUnavailable() throws Exception {
    int port;
    try (ServerSocket probe = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      port = probe.getLocalPort();
    }

    try (RemoteGateway gateway = new RemoteGateway(RemoteGatewayTest.discovery(port), "test")) {
      RemoteGatewayTest.assertRefused(
              gateway::status, ExitCodes.UNAVAILABLE, "DEPENDENCY_UNAVAILABLE")
          .satisfies(
              e -> assertThat(e.getMessage()).contains("127.0.0.1:" + port).doesNotContain(TOKEN));
    }
  }

  @Test
  void abortEndsTheRequestInFlight() throws Exception {
    CountDownLatch arrived = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    HttpServer server =
        fake(exchange -> {
          arrived.countDown();
          try {
            release.await(30, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
          RemoteGatewayTest.respond(exchange, 200, "{}");
        });

    try (RemoteGateway gateway = gatewayTo(server)) {
      CompletableFuture<Void> call = CompletableFuture.runAsync(gateway::status);
      assertThat(arrived.await(10, TimeUnit.SECONDS)).isTrue();
      Instant aborted = Instant.now();
      gateway.abort();

      assertThat(call)
          .failsWithin(Duration.ofSeconds(10))
          .withThrowableOfType(java.util.concurrent.ExecutionException.class)
          .withCauseInstanceOf(CliException.class);
      assertThat(Duration.between(aborted, Instant.now())).isLessThan(Duration.ofSeconds(5));
    } finally {
      release.countDown();
    }
  }
}
