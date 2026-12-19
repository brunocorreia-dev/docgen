package io.github.brunocorreiadev.docgen.backend.system;

import java.time.Instant;
import java.util.List;

/**
 * Health of the Core and its dependencies at one moment (B2-T8). Shaped like the {@code
 * SystemStatus} schema of the local API.
 *
 * @param overall {@code DOWN} when the database or the key vault is down (the Core cannot work),
 *     {@code DEGRADED} when another component is down or degraded, {@code UP} otherwise; a {@code
 *     DISABLED} component (not configured) does not lower it
 * @param projects registered projects
 * @param activeTasks engineering tasks not yet finished; always 0 until tasks exist (phase B3)
 */
public record SystemStatus(
    Overall overall,
    List<ComponentStatus> components,
    long projects,
    long activeTasks,
    Instant checkedAt) {

  public SystemStatus {
    components = List.copyOf(components);
  }

  public enum Overall {
    UP,
    DEGRADED,
    DOWN
  }

  /** The status of one component, by name. */
  public ComponentStatus component(ComponentStatus.Component component) {
    return components.stream()
        .filter(status -> status.component() == component)
        .findFirst()
        .orElseThrow();
  }
}
