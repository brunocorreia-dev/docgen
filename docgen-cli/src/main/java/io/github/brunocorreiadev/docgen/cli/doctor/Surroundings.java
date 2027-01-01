package io.github.brunocorreiadev.docgen.cli.doctor;

import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.ai.HardwareService;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.nio.file.Path;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * The machine as the diagnosis sees it. Parameters, so that each system's rules can be tested on
 * any of them.
 *
 * @param systemName name and version of the operating system, as Java reports them
 * @param architecture processor architecture, as Java names it: {@code amd64}, {@code aarch64}
 * @param properties the system properties of this Java process, by name
 * @param hardware reads the machine; the folder says whose disk to measure
 */
public record Surroundings(
    OperatingSystem system,
    String systemName,
    String architecture,
    UnaryOperator<String> properties,
    Function<Path, HardwareInfo> hardware) {

  public static Surroundings current() {
    return new Surroundings(
        OperatingSystem.current(),
        System.getProperty("os.name") + " " + System.getProperty("os.version"),
        System.getProperty("os.arch"),
        System::getProperty,
        HardwareService::read);
  }
}
