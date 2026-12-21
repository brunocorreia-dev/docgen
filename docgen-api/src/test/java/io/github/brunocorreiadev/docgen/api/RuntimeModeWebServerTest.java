package io.github.brunocorreiadev.docgen.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.bootstrap.DocGenBootstrap;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RunningApplication;
import io.github.brunocorreiadev.docgen.backend.bootstrap.RuntimeMode;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.util.ClassUtils;

/**
 * Only the server mode opens a port, even with Spring Web and Tomcat on the class path (ADR 0012).
 *
 * <p>docgen-cli carries this module for {@code docgen serve}, so these tests run with the same
 * class path a CLI command has.
 */
class RuntimeModeWebServerTest {

  private static final String WEB_TYPE_PROPERTY = "spring.main.web-application-type";

  @TempDir Path temp;

  @AfterEach
  void clearOverrides() {
    System.clearProperty(WEB_TYPE_PROPERTY);
    System.clearProperty("server.port");
  }

  @Test
  void springWebAndTomcatAreOnTheClassPath() {
    // Precondition of the tests below: without these classes they would prove nothing.
    assertThat(ClassUtils.isPresent("org.apache.catalina.startup.Tomcat", null)).isTrue();
    assertThat(ClassUtils.isPresent("org.springframework.web.servlet.DispatcherServlet", null))
        .isTrue();
    // SSE only (D-34): Tomcat's WebSocket support is excluded from the build.
    assertThat(ClassUtils.isPresent("org.apache.tomcat.websocket.WsSession", null)).isFalse();
  }

  @ParameterizedTest
  @EnumSource(
      value = RuntimeMode.class,
      names = {"CLI", "DESKTOP"})
  void modesWithoutTheApiNeverStartAWebServer(RuntimeMode mode) throws IOException {
    // The environment asks for a servlet application; the mode must win (DocGenBootstrap pin).
    System.setProperty(WEB_TYPE_PROPERTY, "servlet");

    try (RunningApplication app = start(mode)) {
      assertThat(app.context()).isNotInstanceOf(WebServerApplicationContext.class);
      assertThat(app.context().getEnvironment().getProperty(WEB_TYPE_PROPERTY)).isEqualTo("none");
    }
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void cliModeOpensNoListeningSocket() throws IOException {
    System.setProperty(WEB_TYPE_PROPERTY, "servlet");
    Map<String, String> before = ListeningSockets.ofThisProcess();

    try (RunningApplication app = start(RuntimeMode.CLI)) {
      assertThat(app.isRunning()).isTrue();
      assertThat(ListeningSockets.openedSince(before)).isEmpty();
    }
  }

  @Test
  void serverModeListensOnLoopbackOnly() throws IOException {
    System.setProperty("server.port", "0");
    // /proc exists on Linux only; elsewhere the connection check below still runs.
    boolean linux = OS.LINUX.isCurrentOs();
    Map<String, String> before = linux ? ListeningSockets.ofThisProcess() : Map.of();

    try (RunningApplication app = start(RuntimeMode.SERVER)) {
      assertThat(app.context()).isInstanceOf(WebServerApplicationContext.class);
      int port = ((WebServerApplicationContext) app.context()).getWebServer().getPort();
      assertThat(port).isPositive();
      assertThat(app.context().getEnvironment().getProperty("server.address"))
          .isEqualTo("127.0.0.1");
      assertThat(
              app.context()
                  .getEnvironment()
                  .getProperty("spring.threads.virtual.enabled", Boolean.class))
          .isTrue();

      try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
        assertThat(socket.isConnected()).isTrue();
      }
      if (linux) {
        // One new listening socket, on 127.0.0.1 (as IPv4 or IPv4-mapped IPv6), never on every
        // interface.
        assertThat(ListeningSockets.openedSince(before).values())
            .singleElement()
            .isIn(ListeningSockets.ipv4Loopback(port));
      }
    }
  }

  @Test
  void serverModeDefaultsToTheContractPort() throws IOException {
    // The contract's server variable says 7311 (docs/api/openapi.yaml); binding it here could clash
    // with a developer's running server, so only the property is read.
    try (RunningApplication app = start(RuntimeMode.SERVER, "--server.port=0")) {
      assertThat(RuntimeMode.DEFAULT_PORT).isEqualTo(7311);
      assertThat(
              app.context()
                  .getEnvironment()
                  .getPropertySources()
                  .get("defaultProperties")
                  .getProperty("server.port"))
          .isEqualTo("7311");
    }
  }

  private RunningApplication start(RuntimeMode mode, String... args) throws IOException {
    DataDirectory dataDirectory = DataDirectory.ensureCreated(temp.resolve("data"));
    return DocGenBootstrap.start(ApiApplication.class, dataDirectory, mode, args);
  }
}
