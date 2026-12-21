package io.github.brunocorreiadev.docgen.api.server;

import static io.github.brunocorreiadev.docgen.api.TestServer.ok;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.api.RawHttp;
import io.github.brunocorreiadev.docgen.api.TestServer;
import io.github.brunocorreiadev.docgen.api.system.ApiVersion;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The discovery file of a real server: what a CLI finds while it runs, and after it stops. */
class DiscoveryPublisherTest {

  @TempDir Path data;

  @Test
  void aRunningServerCanBeReachedThroughItsFileAndRemovesItOnClose() throws IOException {
    Path file = data.resolve("runtime").resolve("server.json");
    ServerDiscovery discovery;
    try (TestServer server = TestServer.start(data)) {
      discovery = ServerDiscovery.read(file).orElseThrow();

      assertThat(discovery.pid()).isEqualTo(ProcessHandle.current().pid());
      assertThat(discovery.host()).isEqualTo("127.0.0.1");
      assertThat(discovery.port()).isEqualTo(server.port());
      assertThat(discovery.token()).isEqualTo(server.token());
      assertThat(discovery.contract()).isEqualTo(ApiVersion.CONTRACT);
      assertThat(Instant.parse(discovery.startedAt())).isBeforeOrEqualTo(Instant.now());

      // What the CLI does with it: the token from the file opens the API.
      RawHttp.Response version =
          RawHttp.to(discovery.port())
              .header("Authorization", "Bearer " + discovery.token())
              .request("GET", "/api/v1/system/version")
              .send();
      assertThat(ok(version, 200).get("apiContract").asString()).isEqualTo(discovery.contract());
    }

    assertThat(file).doesNotExist();
  }

  @Test
  void aServerLeavesAFileThatIsNoLongerItsOwn() throws IOException {
    Path file = data.resolve("runtime").resolve("server.json");
    ServerDiscovery stranger;
    try (TestServer server = TestServer.start(data)) {
      ServerDiscovery own = ServerDiscovery.read(file).orElseThrow();
      stranger =
          new ServerDiscovery(
              own.format(),
              own.pid() + 1,
              own.host(),
              own.port() == 65535 ? 1 : own.port() + 1,
              own.token().replace(own.token().charAt(0), own.token().charAt(0) == 'A' ? 'B' : 'A'),
              own.version(),
              own.contract(),
              own.startedAt());
      stranger.write(file);
    }

    assertThat(ServerDiscovery.read(file)).contains(stranger);
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "none, 127.0.0.1",
        "'', 127.0.0.1",
        "127.0.0.1, 127.0.0.1",
        "127.0.0.2, 127.0.0.2",
        "localhost, 127.0.0.1",
        "::1, ::1",
        "0:0:0:0:0:0:0:1, ::1",
        "0.0.0.0, 127.0.0.1",
        "::, 127.0.0.1"
      })
  void clientsCallTheLoopbackAddressTheServerListensOn(String address, String host) {
    assertThat(DiscoveryPublisher.clientHost(address)).contains(host);
  }

  @Test
  void aServerOnAnotherAddressPublishesNoFile() {
    assertThat(DiscoveryPublisher.clientHost("192.0.2.10")).isEmpty();
  }
}
