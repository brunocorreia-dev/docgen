package io.github.brunocorreiadev.docgen.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LoopbackAddressCheckTest {

  @ParameterizedTest
  @ValueSource(strings = {"127.0.0.1", "127.0.0.2", "::1", "localhost"})
  void loopbackAddressesAreQuiet(String address) {
    assertThat(LoopbackAddressCheck.isLoopback(address)).isTrue();
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"0.0.0.0", "::", "192.0.2.10", "no-such-host.invalid"})
  void otherAddressesWarn(String address) {
    // An empty server.address means all interfaces.
    assertThat(LoopbackAddressCheck.isLoopback(address)).isFalse();
  }
}
