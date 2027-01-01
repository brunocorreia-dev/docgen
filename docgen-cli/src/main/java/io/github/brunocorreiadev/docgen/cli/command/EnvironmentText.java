package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.cli.doctor.Capability.Availability;
import io.github.brunocorreiadev.docgen.cli.doctor.Check;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentDoctor;
import io.github.brunocorreiadev.docgen.cli.doctor.EnvironmentReport;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import io.github.brunocorreiadev.docgen.cli.output.Output.Style;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The environment report as text, for {@code docgen doctor} and {@code docgen init --guided}. */
final class EnvironmentText {

  private final Output output;

  EnvironmentText(Output output) {
    this.output = output;
  }

  /** What {@code docgen doctor} prints. */
  void print(EnvironmentReport report, boolean verbose) {
    checks(report);
    capabilities(report);
    if (verbose) {
      versions(report.versions());
      models(report);
    }
    output.line();
    overall(report);
    actions(EnvironmentDoctor.actions(report.checks()), verbose);
  }

  /**
   * One table for all the groups, so that the columns line up from the first to the last. What was
   * not checked for the same reason goes in one line: one cause would otherwise fill the screen.
   */
  void checks(EnvironmentReport report) {
    Map<String, List<String>> notChecked = new LinkedHashMap<>();
    for (Check check : report.checks()) {
      if (check.state() == Check.State.UNKNOWN) {
        notChecked.computeIfAbsent(check.detail(), why -> new ArrayList<>()).add(check.label());
      }
    }
    notChecked.values().removeIf(labels -> labels.size() == 1);
    output.table(
        List.of("CHECK", "STATE", "DETAIL"),
        report.checks().stream()
            .filter(check -> !notChecked.containsKey(check.detail()))
            .map(check -> List.of(check.label(), check.state().name(), check.detail()))
            .toList());
    notChecked.forEach((why, labels) -> {
      output.line();
      output.line(why);
      output.line("  " + String.join(", ", labels));
    });
  }

  void capabilities(EnvironmentReport report) {
    if (report.capabilities().stream().allMatch(can -> can.state() == Availability.UNKNOWN)) {
      return; // Nothing to say that the checks and the next action do not say already.
    }
    output.line();
    output.table(
        List.of("WHAT YOU CAN DO", "STATE", "NOTE"),
        report.capabilities().stream()
            .map(can ->
                List.of(can.label(), can.state().name(), can.reason() == null ? "" : can.reason()))
            .toList());
  }

  void versions(EnvironmentReport.Versions versions) {
    output.line();
    output.field("DocGen", versions.docgen());
    output.field("Build", versions.commit() == null ? "not a package" : versions.commit());
    if (versions.builtAt() != null) {
      output.field("Built at", versions.builtAt());
    }
    output.field("Engine", versions.engine() == null ? "not asked" : versions.engine());
    output.field(
        "Contracts", "engine " + versions.engineContract() + ", API " + versions.apiContract());
    output.field("Java", versions.java());
  }

  private void models(EnvironmentReport report) {
    if (report.models() == null || report.models().isEmpty()) {
      return;
    }
    output.line();
    output.table(
        List.of("MODEL", "SIZE", "PARAMETERS", "QUANTIZATION"),
        report.models().stream()
            .map(model ->
                List.of(
                    model.name(),
                    Formats.bytes(model.sizeBytes()),
                    orUnknown(model.parameterSize()),
                    orUnknown(model.quantization())))
            .toList());
  }

  private static String orUnknown(String value) {
    return value == null || value.isBlank() ? "unknown" : value;
  }

  void overall(EnvironmentReport report) {
    switch (report.overall()) {
      case ERROR -> output.line(Style.RED, "Result: ERROR. DocGen cannot work yet.");
      case WARNING ->
          output.line(
              Style.YELLOW,
              report.check("dataDirectory").state() == Check.State.WARNING
                  ? "Result: WARNING. DocGen was not set up here yet."
                  : "Result: WARNING. DocGen works, but a part of it does not.");
      default -> output.line(Style.GREEN, "Result: OK. No problem was found.");
    }
  }

  private void actions(List<String> actions, boolean all) {
    if (actions.isEmpty()) {
      return;
    }
    output.line("Next action: " + actions.getFirst());
    if (all) {
      actions.stream().skip(1).forEach(action -> output.line("Then:        " + action));
    } else if (actions.size() > 1) {
      output.line(
          Formats.count(actions.size() - 1, "more action")
              + ": run 'docgen doctor --verbose' to see "
              + (actions.size() == 2 ? "it." : "them."));
    }
  }
}
