package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentDoctor;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport;
import io.github.brunocorreiadev.docgen.cli.output.Markdown;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** The environment report as a document, for {@code docgen doctor --export <file>.md}. */
final class EnvironmentMarkdown {

  private EnvironmentMarkdown() {}

  static Markdown of(EnvironmentReport report) {
    Markdown document =
        new Markdown()
            .heading(1, "DocGen diagnosis")
            .paragraph(
                "Result: " + report.overall() + ". Generated at " + report.generatedAt() + ".")
            .paragraph(DoctorCommand.LEFT_OUT)
            .heading(2, "Checks")
            .table(
                List.of("Check", "State", "Detail"),
                report.checks().stream()
                    .map(check -> List.of(check.label(), check.state().name(), check.detail()))
                    .toList())
            .heading(2, "What works")
            .table(
                List.of("Feature", "State", "Note"),
                report.capabilities().stream()
                    .map(can ->
                        List.of(
                            can.label(),
                            can.state().name(),
                            Objects.requireNonNullElse(can.reason(), "")))
                    .toList());
    List<String> actions = EnvironmentDoctor.actions(report.checks());
    if (!actions.isEmpty()) {
      document.heading(2, "What to do").bullets(actions);
    }
    document
        .heading(2, "Versions")
        .table(List.of("Component", "Version"), versions(report.versions()));
    document.heading(2, "Machine").table(List.of("Item", "Value"), machine(report.machine()));
    if (report.models() != null && !report.models().isEmpty()) {
      document
          .heading(2, "Models in Ollama")
          .table(
              List.of("Model", "Size", "Parameters", "Quantization"),
              report.models().stream()
                  .map(model ->
                      List.of(
                          model.name(),
                          Formats.bytes(model.sizeBytes()),
                          known(model.parameterSize()),
                          known(model.quantization())))
                  .toList());
    }
    return document;
  }

  private static List<List<String>> versions(EnvironmentReport.Versions versions) {
    return List.of(
        List.of("DocGen", versions.docgen()),
        List.of("Build", known(versions.commit())),
        List.of("Built at", known(versions.builtAt())),
        List.of("Engine", known(versions.engine())),
        List.of("Engine contract", versions.engineContract()),
        List.of("API contract", versions.apiContract()),
        List.of("Java", versions.java()));
  }

  private static List<List<String>> machine(EnvironmentReport.Machine machine) {
    List<List<String>> rows = new ArrayList<>();
    rows.add(List.of("Operating system", machine.operatingSystem()));
    rows.add(List.of("Architecture", machine.architecture()));
    rows.add(List.of("Processor", known(machine.processor())));
    rows.add(List.of("Physical cores", known(machine.physicalCores())));
    rows.add(List.of("Logical processors", known(machine.logicalProcessors())));
    rows.add(List.of("Memory", bytes(machine.memoryBytes())));
    rows.add(List.of("Memory available", bytes(machine.availableMemoryBytes())));
    rows.add(List.of("Free disk space", bytes(machine.freeDiskBytes())));
    rows.add(
        List.of(
            "Graphics",
            machine.graphics() == null || machine.graphics().isEmpty()
                ? "unknown"
                : machine.graphics().stream()
                    .map(card -> card.name() + " (" + bytes(card.memoryBytes()) + ")")
                    .collect(Collectors.joining("; "))));
    return rows;
  }

  private static String bytes(Long bytes) {
    return bytes == null ? "unknown" : Formats.bytes(bytes);
  }

  private static String known(Object value) {
    return value == null || value.toString().isBlank() ? "unknown" : value.toString();
  }
}
