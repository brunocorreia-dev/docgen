package io.github.brunocorreiadev.docgen.api.server;

import io.github.brunocorreiadev.docgen.api.security.ApiCredentials;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.stereotype.Component;

/**
 * Publishes the {@link ServerDiscovery} file while the server runs (ADR 0013, item 2).
 *
 * <p>The file appears on {@link ApplicationReadyEvent}, not when the port opens: by then the
 * interrupted tasks are recovered and every runner has finished, so a CLI that finds the file sees
 * a server in its steady state. It goes away first thing on {@link ContextClosedEvent}, before the
 * web server stops, so new CLI commands stop choosing a server that is shutting down.
 *
 * <p>A server that cannot write the file fails to start: without it neither the CLI nor {@code
 * docgen ui} can find the server, and the data directory would stay locked by a process nobody can
 * reach.
 */
@Component
class DiscoveryPublisher implements ApplicationListener<ApplicationEvent> {

  private static final Logger log = LoggerFactory.getLogger(DiscoveryPublisher.class);

  private final DataDirectory dataDirectory;
  private final ApiCredentials credentials;
  private final Clock clock;
  private final String address;
  private boolean published;

  DiscoveryPublisher(
      DataDirectory dataDirectory,
      ApiCredentials credentials,
      Clock clock,
      @Value("${server.address:}") String address) {
    this.dataDirectory = dataDirectory;
    this.credentials = credentials;
    this.clock = clock;
    this.address = address;
  }

  @Override
  public void onApplicationEvent(ApplicationEvent event) {
    if (event instanceof ApplicationReadyEvent ready
        && ready.getApplicationContext() instanceof WebServerApplicationContext web
        && web.getWebServer() != null) {
      publish(web.getWebServer().getPort());
    } else if (event instanceof ContextClosedEvent) {
      withdraw();
    }
  }

  private synchronized void publish(int port) {
    Optional<String> host = clientHost(address);
    if (host.isEmpty()) {
      // LoopbackAddressCheck already warned about the address; the CLI connects only to loopback.
      log.warn(
          "No discovery file: the server listens on {}, which the CLI does not connect to.",
          address);
      return;
    }
    ServerDiscovery discovery =
        new ServerDiscovery(
            ServerDiscovery.FORMAT,
            ProcessHandle.current().pid(),
            host.get(),
            port,
            credentials.serverToken(),
            ApiVersion.info().application(),
            ApiVersion.CONTRACT,
            clock.instant().truncatedTo(ChronoUnit.MILLIS).toString());
    Path file = ServerDiscovery.file(dataDirectory);
    try {
      discovery.write(file);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not write the discovery file " + file, e);
    }
    published = true;
    log.info("Server ready at {}; discovery file {}", discovery.baseUrl(), file);
  }

  private synchronized void withdraw() {
    if (!published) {
      return;
    }
    published = false;
    Path file = ServerDiscovery.file(dataDirectory);
    try {
      if (!ServerDiscovery.deleteIfOwnedBy(file, credentials.serverToken())) {
        log.warn("The discovery file {} no longer describes this server; left as is", file);
      }
    } catch (IOException e) {
      // The next process that takes the lock finds a dead PID and removes the file (ADR 0013).
      log.warn("Could not remove the discovery file {}: {}", file, e.getMessage());
    }
  }

  /**
   * The address a local client should call: the configured loopback literal, or {@code 127.0.0.1}
   * when the server listens on every interface. Empty for a specific non-loopback address, which a
   * loopback connection cannot reach.
   */
  static Optional<String> clientHost(String address) {
    if (address == null || address.isBlank()) {
      return Optional.of("127.0.0.1");
    }
    try {
      InetAddress resolved = InetAddress.getByName(address.strip());
      if (resolved.isAnyLocalAddress()) {
        return Optional.of("127.0.0.1");
      }
      if (!resolved.isLoopbackAddress()) {
        return Optional.empty();
      }
      return Optional.of(resolved instanceof Inet6Address ? "::1" : resolved.getHostAddress());
    } catch (UnknownHostException e) {
      return Optional.empty();
    }
  }
}
