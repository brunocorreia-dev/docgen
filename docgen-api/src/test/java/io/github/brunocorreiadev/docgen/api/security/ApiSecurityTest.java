package io.github.brunocorreiadev.docgen.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.ApiApplication;
import io.github.brunocorreiadev.docgen.api.RawHttp;
import io.github.brunocorreiadev.docgen.api.RawHttp.Response;
import io.github.brunocorreiadev.docgen.backend.bootstrap.DocGenBootstrap;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RunningApplication;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The guards of the local API (D-31, ADR 0012) against a real server on a real socket.
 *
 * <p>Each test plays one client: the CLI with the bearer token, the GUI with its session cookie, or
 * a hostile web page or local process with neither.
 */
class ApiSecurityTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String NO_ROUTE = "/api/v1/no-such-route";

  @TempDir static Path temp;

  private static RunningApplication app;
  private static ApiCredentials credentials;
  private static int port;

  /** Every secret the server handed out, to look for in the log at the end. */
  private static final List<String> secrets = new ArrayList<>();

  @BeforeAll
  static void startServer() throws IOException {
    app =
        DocGenBootstrap.start(
            ApiApplication.class,
            DataDirectory.ensureCreated(temp.resolve("data")),
            RuntimeMode.SERVER,
            "--server.port=0");
    port = ((WebServerApplicationContext) app.context()).getWebServer().getPort();
    credentials = app.context().getBean(ApiCredentials.class);
    secrets.add(credentials.serverToken());
  }

  @AfterAll
  static void stopServer() throws IOException {
    try {
      // Rejections are logged, and none of the secrets this class used may be in the log.
      String log = Files.readString(app.dataDirectory().logFile(), StandardCharsets.UTF_8);
      assertThat(log).contains("Rejected");
      for (String secret : secrets) {
        assertThat(log).doesNotContain(secret);
      }
    } finally {
      app.close();
    }
  }

  // ---- Host ----

  @ParameterizedTest
  @ValueSource(
      strings = {"attacker.example:PORT", "127.0.0.1", "127.0.0.1:1", "0.0.0.0:PORT", "[::]:PORT"})
  void aWrongHostIsRefusedEvenWithTheToken(String host) throws IOException {
    Response response =
        withToken()
            .header("Host", host.replace("PORT", String.valueOf(port)))
            .request("GET", "/api/v1/system/health")
            .send();
    assertProblem(response, 403, "FORBIDDEN_ORIGIN");
  }

  @Test
  void aMissingHostIsRefusedByTomcatItself() throws IOException {
    // HTTP/1.1 requires Host, so the request never reaches the application.
    Response response =
        withToken().header("Host", null).request("GET", "/api/v1/system/health").send();
    assertThat(response.status()).isEqualTo(400);
  }

  @ParameterizedTest
  @ValueSource(strings = {"127.0.0.1", "localhost", "[::1]"})
  void eachLoopbackNameWithThePortIsAccepted(String name) throws IOException {
    Response response =
        http().header("Host", name + ":" + port).request("GET", "/api/v1/system/health").send();
    assertThat(response.status()).isEqualTo(200);
  }

  // ---- Authentication ----

  @Test
  void healthNeedsNoCredentialsAndCarriesTheSecurityHeaders() throws IOException {
    Response response = http().request("GET", "/api/v1/system/health").send();
    assertThat(response.status()).isEqualTo(200);
    assertThat(json(response).get("status").asString()).isEqualTo("UP");
    assertThat(response.header("X-Content-Type-Options")).hasValue("nosniff");
    assertThat(response.header("X-Frame-Options")).hasValue("DENY");
    assertThat(response.header("Referrer-Policy")).hasValue("no-referrer");
    assertThat(response.header("Cache-Control")).hasValue("no-store");
    assertThat(response.header("Access-Control-Allow-Origin")).isEmpty();
  }

  @Test
  void everyOtherRouteNeedsCredentialsEvenOneThatDoesNotExist() throws IOException {
    Response response = http().request("GET", NO_ROUTE).send();
    JsonNode problem = assertProblem(response, 401, "UNAUTHENTICATED");
    assertThat(problem.get("detail").asString()).isEqualTo("Send the token or the session cookie.");
    assertThat(response.header("WWW-Authenticate")).hasValue("Bearer realm=\"docgen\"");

    assertThat(http().request("POST", "/api/v1/system/health").send().status())
        .as("only GET of health is open")
        .isEqualTo(401);
    assertThat(http().request("GET", "/api/v1/session").send().status())
        .as("only POST of session is open")
        .isEqualTo(401);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/%61pi/v1/no-such-route",
        "//api/v1/no-such-route",
        "/api/v1/system/health/../../no-such-route",
        "/api/v1/system/health;x=1/../../no-such-route",
        "/./api/v1/no-such-route"
      })
  void anEncodedOrUnnormalizedPathCannotSkipAuthentication(String target) throws IOException {
    Response response = http().request("GET", target).send();
    // Tomcat may refuse the path itself (400); it must never reach a route without credentials.
    assertThat(response.status()).isIn(400, 401);
  }

  @Test
  void theTokenAuthenticates() throws IOException {
    Response response = withToken().request("GET", NO_ROUTE).send();
    JsonNode problem = assertProblem(response, 404, "NOT_FOUND");
    assertThat(problem.get("detail").asString()).isEqualTo("No such route.");
  }

  @Test
  void aWrongTokenIsRefusedAndNeverFallsBackToTheCookie() throws IOException {
    String session = openSession();
    Response response =
        http()
            .header("Authorization", "Bearer " + credentials.serverToken() + "x")
            .header("Cookie", ApiCredentials.SESSION_COOKIE + "=" + session)
            .request("GET", NO_ROUTE)
            .send();
    JsonNode problem = assertProblem(response, 401, "UNAUTHENTICATED");
    assertThat(problem.get("detail").asString())
        .isEqualTo("The token or session is not valid for this server.");

    Response basic =
        http()
            .header("Authorization", "Basic " + credentials.serverToken())
            .request("GET", NO_ROUTE)
            .send();
    assertThat(basic.status()).isEqualTo(401);
  }

  // ---- Launch code and session cookie ----

  @Test
  void aLaunchCodeBecomesASessionCookieOnce() throws IOException {
    String code = credentials.issueLaunchCode();
    Response opened = postSession(code);
    assertThat(opened.status()).isEqualTo(204);
    String setCookie = opened.header("Set-Cookie").orElseThrow();
    assertThat(setCookie)
        .startsWith(ApiCredentials.SESSION_COOKIE + "=")
        .contains("HttpOnly", "SameSite=Strict", "Path=/")
        // A session cookie: it dies with the browser and is never written to disk.
        .doesNotContain("Max-Age", "Expires");
    String session = cookieValue(setCookie);
    secrets.add(code);
    secrets.add(session);

    Response authenticated = withCookie(session).request("GET", NO_ROUTE).send();
    assertProblem(authenticated, 404, "NOT_FOUND");

    JsonNode reused = assertProblem(postSession(code), 401, "UNAUTHENTICATED");
    assertThat(reused.get("detail").asString()).contains("docgen ui");
  }

  @Test
  void endingTheSessionClearsTheCookieAndRevokesIt() throws IOException {
    String session = openSession();
    Response ended =
        withCookie(session)
            .header("Origin", "http://127.0.0.1:" + port)
            .request("DELETE", "/api/v1/session")
            .send();
    assertThat(ended.status()).isEqualTo(204);
    assertThat(ended.header("Set-Cookie").orElseThrow())
        .startsWith(ApiCredentials.SESSION_COOKIE + "=;")
        .contains("Max-Age=0");

    assertProblem(withCookie(session).request("GET", NO_ROUTE).send(), 401, "UNAUTHENTICATED");
  }

  @Test
  void anInvalidSessionRequestIsAValidationError() throws IOException {
    JsonNode tooShort = assertProblem(postSession("short"), 400, "VALIDATION_FAILED");
    assertThat(tooShort.get("errors").get(0).get("field").asString()).isEqualTo("code");

    assertProblem(
        sessionRequest().json("{\"code\":\"" + "a".repeat(22) + "\",\"extra\":1}").send(),
        400,
        "VALIDATION_FAILED");
    JsonNode malformed =
        assertProblem(sessionRequest().json("{\"code\":").send(), 400, "VALIDATION_FAILED");
    assertThat(malformed.get("detail").asString()).doesNotContain("tools.jackson");
    assertProblem(sessionRequest().json("{}").send(), 400, "VALIDATION_FAILED");

    Response plainText =
        sessionRequest()
            .header("Content-Type", "text/plain")
            .body("code".getBytes(StandardCharsets.UTF_8))
            .send();
    assertProblem(plainText, 415, "UNSUPPORTED_MEDIA_TYPE");
  }

  // ---- Origin and Fetch Metadata ----

  @Test
  void aForeignOriginIsRefusedOnEveryMethod() throws IOException {
    String code = credentials.issueLaunchCode();
    Response post =
        sessionRequest()
            .header("Origin", "http://attacker.example")
            .json("{\"code\":\"" + code + "\"}")
            .send();
    assertProblem(post, 403, "FORBIDDEN_ORIGIN");
    assertThat(postSession(code).status())
        .as("the refused request did not spend the code")
        .isEqualTo(204);

    Response get =
        withToken().header("Origin", "http://attacker.example").request("GET", NO_ROUTE).send();
    assertProblem(get, 403, "FORBIDDEN_ORIGIN");
    Response opaque = withToken().header("Origin", "null").request("GET", NO_ROUTE).send();
    assertProblem(opaque, 403, "FORBIDDEN_ORIGIN");
  }

  @Test
  void aCookieWriteWithoutOriginIsRefusedButATokenWriteIsNot() throws IOException {
    String session = openSession();
    Response cookieWrite = withCookie(session).request("DELETE", "/api/v1/session").send();
    assertProblem(cookieWrite, 403, "FORBIDDEN_ORIGIN");

    // The CLI is not a browser and sends no Origin.
    Response tokenWrite = withToken().request("DELETE", "/api/v1/session").send();
    assertThat(tokenWrite.status()).isEqualTo(204);
  }

  @ParameterizedTest
  @ValueSource(strings = {"cross-site", "same-site", "unknown"})
  void aCrossSiteFetchIsRefused(String site) throws IOException {
    Response response = withToken().header("Sec-Fetch-Site", site).request("GET", NO_ROUTE).send();
    assertProblem(response, 403, "FORBIDDEN_ORIGIN");
  }

  @ParameterizedTest
  @ValueSource(strings = {"same-origin", "none"})
  void aSameOriginFetchIsAccepted(String site) throws IOException {
    Response response = withToken().header("Sec-Fetch-Site", site).request("GET", NO_ROUTE).send();
    assertThat(response.status()).isEqualTo(404);
  }

  @Test
  void aCorsPreflightIsRefused() throws IOException {
    Response response =
        http()
            .header("Origin", "http://127.0.0.1:" + port)
            .header("Access-Control-Request-Method", "POST")
            .request("OPTIONS", "/api/v1/session")
            .send();
    assertProblem(response, 403, "FORBIDDEN_ORIGIN");
    assertThat(response.header("Access-Control-Allow-Origin")).isEmpty();
  }

  // ---- Limits ----

  @Test
  void aBodyOverOneMebibyteIsRefused() throws IOException {
    byte[] tooLarge = new byte[1024 * 1024 + 1];
    Arrays.fill(tooLarge, (byte) ' ');

    Response declared =
        sessionRequest().header("Content-Type", "application/json").body(tooLarge).send();
    assertProblem(declared, 413, "PAYLOAD_TOO_LARGE");
    assertThat(declared.header("Connection")).hasValue("close");

    Response streamed =
        sessionRequest().header("Content-Type", "application/json").body(tooLarge).chunked().send();
    assertProblem(streamed, 413, "PAYLOAD_TOO_LARGE");
  }

  @Test
  void aBodyOfExactlyOneMebibyteIsRead() throws IOException {
    String code = credentials.issueLaunchCode();
    String json = "{\"code\":\"" + code + "\"}";
    byte[] body = new byte[1024 * 1024];
    Arrays.fill(body, (byte) ' ');
    byte[] payload = json.getBytes(StandardCharsets.UTF_8);
    System.arraycopy(payload, 0, body, body.length - payload.length, payload.length);

    Response response =
        sessionRequest().header("Content-Type", "application/json").body(body).chunked().send();
    assertThat(response.status()).isEqualTo(204);
  }

  @Test
  void aBurstOverTheRateLimitGets429() throws IOException {
    String session = openSession();
    Response limited = null;
    for (int i = 0; i < 400 && limited == null; i++) {
      Response response = withCookie(session).request("GET", NO_ROUTE).send();
      if (response.status() == 429) {
        limited = response;
      }
    }
    assertThat(limited).as("a 429 within 400 back-to-back requests").isNotNull();
    assertProblem(limited, 429, "RATE_LIMITED");
    assertThat(limited.header("Retry-After")).hasValue("1");

    // Other clients keep their own budget.
    assertThat(withToken().request("GET", NO_ROUTE).send().status()).isEqualTo(404);
  }

  // ---- Errors ----

  @Test
  void theErrorPathAnswersInTheSameFormat() throws IOException {
    assertProblem(withToken().request("GET", "/error").send(), 404, "NOT_FOUND");
    Response wrongMethod = withToken().request("PUT", "/api/v1/system/health").send();
    assertProblem(wrongMethod, 405, "METHOD_NOT_ALLOWED");
    assertThat(wrongMethod.header("Allow"))
        .hasValueSatisfying(allow -> assertThat(allow).contains("GET"));
  }

  // ---- Helpers ----

  private static RawHttp http() {
    return RawHttp.to(port);
  }

  private static RawHttp withToken() {
    return http().header("Authorization", "Bearer " + credentials.serverToken());
  }

  private static RawHttp withCookie(String session) {
    return http().header("Cookie", ApiCredentials.SESSION_COOKIE + "=" + session);
  }

  /** {@code POST /session} the way the GUI sends it: same origin, JSON. */
  private static RawHttp sessionRequest() {
    return http().header("Origin", "http://127.0.0.1:" + port).request("POST", "/api/v1/session");
  }

  private static Response postSession(String code) throws IOException {
    return sessionRequest().json("{\"code\":\"" + code + "\"}").send();
  }

  private static String openSession() throws IOException {
    String code = credentials.issueLaunchCode();
    Response response = postSession(code);
    assertThat(response.status()).isEqualTo(204);
    String session = cookieValue(response.header("Set-Cookie").orElseThrow());
    secrets.add(code);
    secrets.add(session);
    return session;
  }

  private static String cookieValue(String setCookie) {
    return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
  }

  private static JsonNode json(Response response) {
    return JSON.readTree(response.body());
  }

  /** Checks the Problem Details shape every error shares and returns the body. */
  private static JsonNode assertProblem(Response response, int status, String code) {
    assertThat(response.status()).as(response.body()).isEqualTo(status);
    assertThat(response.header("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("application/problem+json"));
    JsonNode problem = json(response);
    assertThat(problem.get("status").asInt()).isEqualTo(status);
    assertThat(problem.get("code").asString()).isEqualTo(code);
    assertThat(problem.get("type").asString())
        .isEqualTo("https://docgen.local/problems/" + code.toLowerCase().replace('_', '-'));
    assertThat(problem.get("title").asString()).isNotBlank();
    assertThat(problem.get("traceId").asString()).matches("[0-9a-f]{16}");
    return problem;
  }
}
