package io.github.brunocorreiadev.docgen.api.system;

import io.github.brunocorreiadev.docgen.api.model.StatusView;
import io.github.brunocorreiadev.docgen.api.model.VersionInfo;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatusService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** System resources of the contract (tag {@code System}). */
@RestController
@RequestMapping("/api/v1/system")
class SystemController {

  private final SystemStatusService status;

  SystemController(SystemStatusService status) {
    this.status = status;
  }

  /**
   * Liveness without authentication, so launchers and the GUI can wait for the server. It reveals
   * nothing else: no version, no component state (those need a principal).
   */
  @GetMapping("/health")
  Health health() {
    return Health.UP;
  }

  @GetMapping("/version")
  VersionInfo version() {
    return ApiVersion.info();
  }

  /**
   * The same report as {@code docgen status}. It checks each component (database, key vault,
   * engine, model provider, memory) on every call, so the GUI polls it, it does not stream it.
   */
  @GetMapping("/status")
  StatusView status() {
    return StatusView.of(status.status());
  }
}
