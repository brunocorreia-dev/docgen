package io.github.brunocorreiadev.docgen.api.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ServerDiscoveryTest {

  private static final String TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-abcde";

  @TempDir Path data;

  private static ServerDiscovery discovery(String host, String token) {
    return new ServerDiscovery(
        ServerDiscovery.FORMAT,
        4242,
        host,
        7311,
        token,
        "0.1.0",
        "0.2.0-draft",
        "2026-12-21T10:00:00.123Z");
  }

  private Path file() {
    return data.resolve("runtime").resolve(ServerDiscovery.FILE_NAME);
  }

  @Test
  void whatIsWrittenReadsBackWhole() throws IOException {
    ServerDiscovery written = discovery("127.0.0.1", TOKEN);

    written.write(file());

    assertThat(ServerDiscovery.read(file())).contains(written);
    assertThat(written.baseUrl()).isEqualTo("http://127.0.0.1:7311");
    assertThat(discovery("::1", TOKEN).baseUrl()).isEqualTo("http://[::1]:7311");
    assertThat(file().resolveSibling(ServerDiscovery.FILE_NAME + ".partial")).doesNotExist();
  }

  @Test
  void theFileAndItsDirectoryArePrivateToTheUser() throws IOException {
    assumeTrue(Files.getFileStore(data).supportsFileAttributeView("posix"), "POSIX only");

    discovery("127.0.0.1", TOKEN).write(file());

    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file().getParent())))
        .isEqualTo("rwx------");
    assertThat(PosixFilePermissions.toString(Files.getPosixFilePermissions(file())))
        .isEqualTo("rw-------");
  }

  @Test
  void aNewServerReplacesAStaleFile() throws IOException {
    discovery("127.0.0.1", TOKEN).write(file());
    ServerDiscovery next = discovery("127.0.0.1", TOKEN.replace('A', 'B'));

    next.write(file());

    assertThat(ServerDiscovery.read(file())).contains(next);
  }

  @Test
  void theTokenNeverAppearsInLogs() {
    assertThat(discovery("127.0.0.1", TOKEN).toString())
        .doesNotContain(TOKEN)
        .contains("pid=4242", "http://127.0.0.1:7311");
  }

  @Test
  void aMissingFileReadsAsNoServer() throws IOException {
    assertThat(ServerDiscovery.read(file())).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "not json",
        "[]",
        "null",
        // Another layout.
        "{\"format\":2,\"pid\":1,\"host\":\"127.0.0.1\",\"port\":7311,\"token\":\"%T\","
            + "\"version\":\"0.1.0\",\"contract\":\"0.2.0\",\"startedAt\":\"2026-12-21T10:00:00Z\"}",
        // A host outside loopback would send the token elsewhere.
        "{\"format\":1,\"pid\":1,\"host\":\"192.168.0.10\",\"port\":7311,\"token\":\"%T\","
            + "\"version\":\"0.1.0\",\"contract\":\"0.2.0\",\"startedAt\":\"2026-12-21T10:00:00Z\"}",
        "{\"format\":1,\"pid\":1,\"host\":\"localhost\",\"port\":7311,\"token\":\"%T\","
            + "\"version\":\"0.1.0\",\"contract\":\"0.2.0\",\"startedAt\":\"2026-12-21T10:00:00Z\"}",
        // A token that would split the Authorization header.
        "{\"format\":1,\"pid\":1,\"host\":\"127.0.0.1\",\"port\":7311,"
            + "\"token\":\"%T\\r\\nX-Injected: 1\",\"version\":\"0.1.0\",\"contract\":\"0.2.0\","
            + "\"startedAt\":\"2026-12-21T10:00:00Z\"}",
        "{\"format\":1,\"pid\":0,\"host\":\"127.0.0.1\",\"port\":7311,\"token\":\"%T\","
            + "\"version\":\"0.1.0\",\"contract\":\"0.2.0\",\"startedAt\":\"2026-12-21T10:00:00Z\"}",
        "{\"format\":1,\"pid\":1,\"host\":\"127.0.0.1\",\"port\":70000,\"token\":\"%T\","
            + "\"version\":\"0.1.0\",\"contract\":\"0.2.0\",\"startedAt\":\"2026-12-21T10:00:00Z\"}",
        "{\"format\":1,\"pid\":1,\"host\":\"127.0.0.1\",\"port\":7311,\"token\":\"%T\","
            + "\"version\":\"0.1.0\",\"contract\":\"0.2.0\",\"startedAt\":\"yesterday\"}",
        "{\"format\":1,\"pid\":1,\"host\":\"127.0.0.1\",\"port\":7311,\"token\":\"%T\"}"
      })
  void aDamagedFileReadsAsNoServer(String content) throws IOException {
    Files.createDirectories(file().getParent());
    Files.writeString(file(), content.replace("%T", TOKEN), StandardCharsets.UTF_8);

    assertThat(ServerDiscovery.read(file())).isEmpty();
  }

  @Test
  void unknownFieldsFromANewerBuildAreIgnored() throws IOException {
    Files.createDirectories(file().getParent());
    Files.writeString(
        file(),
        "{\"format\":1,\"pid\":7,\"host\":\"127.0.0.1\",\"port\":7311,\"token\":\""
            + TOKEN
            + "\",\"version\":\"0.1.0\",\"contract\":\"0.2.0-draft\","
            + "\"startedAt\":\"2026-12-21T10:00:00Z\",\"extra\":true}");

    assertThat(ServerDiscovery.read(file()))
        .hasValueSatisfying(d -> assertThat(d.pid()).isEqualTo(7));
  }

  @Test
  void anOversizedFileReadsAsNoServer() throws IOException {
    Files.createDirectories(file().getParent());
    Files.writeString(file(), " ".repeat(ServerDiscovery.MAX_BYTES + 1));

    assertThat(ServerDiscovery.read(file())).isEmpty();
  }

  @Test
  void aSymbolicLinkIsNotFollowed() throws IOException {
    Path elsewhere = data.resolve("elsewhere.json");
    discovery("127.0.0.1", TOKEN).write(elsewhere);
    Files.createDirectories(file().getParent());
    try {
      Files.createSymbolicLink(file(), elsewhere);
    } catch (UnsupportedOperationException | IOException e) {
      assumeTrue(false, "symbolic links not available: " + e.getMessage());
    }

    assertThat(ServerDiscovery.read(file())).isEmpty();
  }

  @Test
  void onlyTheServerThatWroteTheFileRemovesIt() throws IOException {
    discovery("127.0.0.1", TOKEN).write(file());

    assertThat(ServerDiscovery.deleteIfOwnedBy(file(), TOKEN.replace('A', 'B'))).isFalse();
    assertThat(file()).exists();
    assertThat(ServerDiscovery.deleteIfOwnedBy(file(), TOKEN)).isTrue();
    assertThat(file()).doesNotExist();
    assertThat(ServerDiscovery.deleteIfOwnedBy(file(), TOKEN)).isFalse();
  }

  @Test
  void theHolderOfTheLockRemovesAFileLeftByAServerThatDied() throws IOException {
    DataDirectory directory = DataDirectory.ensureCreated(data);
    discovery("127.0.0.1", TOKEN).write(ServerDiscovery.file(directory));

    assertThat(ServerDiscovery.deleteStale(directory)).isTrue();
    assertThat(ServerDiscovery.file(directory)).doesNotExist();
    assertThat(ServerDiscovery.deleteStale(directory)).isFalse();
  }
}
