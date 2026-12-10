package io.github.brunocorreiadev.docgen.backend.engine;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Engine settings ({@code docgen.engine.*}).
 *
 * @param command development command, e.g. {@code /path/.venv/bin/python,-m,docgen_ai}; wins over
 *     {@code directory}
 * @param directory folder of the packaged engine ({@code docgen-engine} or {@code
 *     docgen-engine.exe} inside it)
 * @param autostart start the engine in the background once the application is up
 * @param handshakeTimeout limit for the ready line and the first health check
 * @param connectTimeout TCP connect limit for every request
 * @param requestTimeout limit until the response headers of a request arrive
 * @param streamInactivityTimeout limit between two lines of an NDJSON stream
 * @param shutdownGrace time the engine gets to exit after the shutdown request
 * @param maxRestarts restarts after unexpected exits before giving up
 * @param restartBackoff wait before the first restart; doubled for each further one
 */
@ConfigurationProperties("docgen.engine")
public record EngineProperties(
    @DefaultValue List<String> command,
    Path directory,
    @DefaultValue("true") boolean autostart,
    @DefaultValue("30s") Duration handshakeTimeout,
    @DefaultValue("2s") Duration connectTimeout,
    @DefaultValue("10s") Duration requestTimeout,
    @DefaultValue("60s") Duration streamInactivityTimeout,
    @DefaultValue("5s") Duration shutdownGrace,
    @DefaultValue("3") int maxRestarts,
    @DefaultValue("1s") Duration restartBackoff) {

  public EngineProperties {
    command = command == null ? List.of() : List.copyOf(command);
  }
}
