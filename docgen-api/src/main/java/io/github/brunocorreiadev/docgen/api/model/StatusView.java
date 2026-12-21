package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.system.ComponentStatus;
import io.github.brunocorreiadev.docgen.backend.system.SystemStatus;
import java.util.List;

/** The {@code SystemStatus} schema. */
public record StatusView(
    String overall, List<Component> components, long projects, long activeTasks, String checkedAt) {

  /** The {@code ComponentStatus} schema; {@code name} is the API id, such as {@code keyVault}. */
  public record Component(String name, String state, String detail) {

    static Component of(ComponentStatus status) {
      return new Component(status.component().id(), status.state().name(), status.detail());
    }
  }

  public static StatusView of(SystemStatus status) {
    return new StatusView(
        status.overall().name(),
        status.components().stream().map(Component::of).toList(),
        status.projects(),
        status.activeTasks(),
        status.checkedAt().toString());
  }
}
