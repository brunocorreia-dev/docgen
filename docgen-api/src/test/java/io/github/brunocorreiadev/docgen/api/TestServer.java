package io.github.brunocorreiadev.docgen.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.api.security.ApiCredentials;
import io.github.brunocorreiadev.docgen.backend.bootstrap.DocGenBootstrap;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RunningApplication;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A real DocGen server on a free loopback port, for tests that call the API the way the CLI does:
 * over a socket, with the bearer token.
 */
public final class TestServer implements AutoCloseable {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final RunningApplication app;
  private final int port;
  private final String token;

  private TestServer(RunningApplication app) {
    this.app = app;
    this.port = ((WebServerApplicationContext) app.context()).getWebServer().getPort();
    this.token = app.context().getBean(ApiCredentials.class).serverToken();
  }

  public static TestServer start(Path dataDirectory, String... properties) throws IOException {
    String[] args = new String[properties.length + 1];
    args[0] = "--server.port=0";
    System.arraycopy(properties, 0, args, 1, properties.length);
    return new TestServer(
        DocGenBootstrap.start(
            ApiApplication.class,
            DataDirectory.ensureCreated(dataDirectory),
            RuntimeMode.SERVER,
            args));
  }

  public int port() {
    return port;
  }

  /** The bearer token of this run, for clients other than {@link RawHttp}. */
  public String token() {
    return token;
  }

  public <T> T bean(Class<T> type) {
    return app.context().getBean(type);
  }

  /** A request with the token, as the CLI sends it. */
  public RawHttp call(String method, String target) {
    return RawHttp.to(port).header("Authorization", "Bearer " + token).request(method, target);
  }

  public static JsonNode json(Response response) {
    return JSON.readTree(response.body());
  }

  /** The body of a successful JSON response, after checking its status and media type. */
  public static JsonNode ok(Response response, int status) {
    assertThat(response.status()).as(response.body()).isEqualTo(status);
    assertThat(response.header("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("application/json"));
    return json(response);
  }

  /** Checks the Problem Details shape every error shares and returns the body. */
  public static JsonNode problem(Response response, int status, String code) {
    assertThat(response.status()).as(response.body()).isEqualTo(status);
    assertThat(response.header("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
    JsonNode problem = json(response);
    assertThat(problem.get("status").asInt()).isEqualTo(status);
    assertThat(problem.get("code").asString()).isEqualTo(code);
    assertThat(problem.get("type").asString())
        .isEqualTo(
            "https://docgen.local/problems/" + code.toLowerCase(Locale.ROOT).replace('_', '-'));
    assertThat(problem.get("traceId").asString()).matches("[0-9a-f]{16}");
    return problem;
  }

  /** The {@code field} of the only field error of a 400 problem. */
  public static String invalidField(Response response) {
    JsonNode errors = problem(response, 400, "VALIDATION_FAILED").get("errors");
    assertThat(errors).as(response.body()).hasSize(1);
    return errors.get(0).get("field").asString();
  }

  @Override
  public void close() {
    app.close();
  }
}
