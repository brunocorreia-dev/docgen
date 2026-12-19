package io.github.brunocorreiadev.docgen.api;

import java.net.InetAddress;
import java.net.UnknownHostException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.server.context.WebServerInitializedEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.stereotype.Component;

/**
 * Warns when the API listens on anything but a loopback address (ADR 0012, item 2).
 *
 * <p>{@code 127.0.0.1} is the default. Another address is allowed only by explicit configuration
 * ({@code server.address}), and then the log says so: the port becomes reachable from the network.
 * Requests from there still fail the {@code Host} check and need the token (D-31), but the attack
 * surface is no longer local only.
 */
@Component
class LoopbackAddressCheck implements ApplicationListener<WebServerInitializedEvent> {

  private static final Logger log = LoggerFactory.getLogger(LoopbackAddressCheck.class);

  private final String address;

  LoopbackAddressCheck(@Value("${server.address:}") String address) {
    this.address = address;
  }

  @Override
  public void onApplicationEvent(WebServerInitializedEvent event) {
    if (!isLoopback(address)) {
      log.warn(
          "The API listens on {} (server.address), not on a loopback address: other machines can"
              + " reach port {}. Keep the default 127.0.0.1 unless this is intended.",
          address.isBlank() ? "all interfaces" : address,
          event.getWebServer().getPort());
    }
  }

  static boolean isLoopback(String address) {
    if (address == null || address.isBlank()) {
      return false;
    }
    try {
      // A literal address resolves without DNS; a name such as "localhost" uses the hosts file.
      return InetAddress.getByName(address).isLoopbackAddress();
    } catch (UnknownHostException e) {
      return false;
    }
  }
}
