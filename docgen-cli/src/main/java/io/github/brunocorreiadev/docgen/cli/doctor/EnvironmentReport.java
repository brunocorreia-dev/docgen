package io.github.brunocorreiadev.docgen.cli.doctor;

import java.util.List;

/**
 * The report of {@code docgen doctor}, and its JSON document. A value that could not be found out
 * is null here and has a check in the state {@link Check.State#UNKNOWN}.
 *
 * @param overall the worst state among the checks; UNKNOWN does not count
 * @param models the models Ollama has, or null when it was not asked
 * @param projects how many projects are registered, or null when the database was not read
 * @param nextAction the most urgent action, or null when nothing is needed
 */
public record EnvironmentReport(
    String generatedAt,
    Check.State overall,
    Versions versions,
    Machine machine,
    List<Check> checks,
    List<Capability> capabilities,
    List<Model> models,
    Long projects,
    String nextAction) {

  /**
   * @param commit commit the package was built from; null outside a package
   * @param builtAt when the package was built; null outside a package
   * @param engine version of the engine that answered, or null
   */
  public record Versions(
      String docgen,
      String commit,
      String builtAt,
      String engine,
      String engineContract,
      String apiContract,
      String java) {}

  public record Machine(
      String operatingSystem,
      String architecture,
      String processor,
      Integer physicalCores,
      Integer logicalProcessors,
      Long memoryBytes,
      Long availableMemoryBytes,
      Long freeDiskBytes,
      List<Graphics> graphics) {}

  /**
   * @param memoryBytes as the system reports it, or null when it does not
   */
  public record Graphics(String name, String vendor, Long memoryBytes) {}

  public record Model(String name, long sizeBytes, String parameterSize, String quantization) {}

  /** The check with this id. */
  public Check check(String id) {
    return checks.stream()
        .filter(check -> check.id().equals(id))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("No check named " + id));
  }
}
