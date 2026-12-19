package io.github.brunocorreiadev.docgen.api.system;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** System resources of the contract (tag {@code System}). */
@RestController
@RequestMapping("/api/v1/system")
class SystemController {

  /**
   * Liveness without authentication, so launchers and the GUI can wait for the server. It reveals
   * nothing else: no version, no component state (those need a principal).
   */
  @GetMapping("/health")
  Health health() {
    return Health.UP;
  }
}
