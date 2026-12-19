package io.github.brunocorreiadev.docgen.api.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LoopbackOriginsTest {

  private static final int PORT = 7311;

  @ParameterizedTest
  @ValueSource(strings = {"127.0.0.1:7311", "localhost:7311", "LOCALHOST:7311", "[::1]:7311"})
  void loopbackHostsOnTheServerPortAreAllowed(String host) {
    assertThat(LoopbackOrigins.isAllowedHost(host, PORT)).isTrue();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "127.0.0.1",
        "127.0.0.1:",
        "127.0.0.1:7312",
        "127.0.0.1:07311",
        ":7311",
        "127.0.0.2:7311",
        "localhost.:7311",
        "0.0.0.0:7311",
        "[::]:7311",
        "attacker.example:7311",
        // DNS rebinding: a name the attacker controls that resolves to 127.0.0.1.
        "127.0.0.1.nip.io:7311",
        "localhost.attacker.example:7311",
        "127.0.0.1:7311@attacker.example:7311",
        "user@127.0.0.1:7311"
      })
  void anyOtherHostIsRefused(String host) {
    assertThat(LoopbackOrigins.isAllowedHost(host, PORT)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"http://127.0.0.1:7311", "http://localhost:7311", "HTTP://[::1]:7311"})
  void loopbackOriginsOnTheServerPortAreAllowed(String origin) {
    assertThat(LoopbackOrigins.isAllowedOrigin(origin, PORT)).isTrue();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(
      strings = {
        "null",
        "https://127.0.0.1:7311",
        "http://127.0.0.1:5173",
        "http://127.0.0.1:7311/",
        "http://attacker.example",
        "file://",
        "127.0.0.1:7311"
      })
  void anyOtherOriginIsRefused(String origin) {
    assertThat(LoopbackOrigins.isAllowedOrigin(origin, PORT)).isFalse();
  }
}
