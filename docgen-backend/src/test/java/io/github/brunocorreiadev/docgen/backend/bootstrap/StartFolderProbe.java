package io.github.brunocorreiadev.docgen.backend.bootstrap;

import io.github.brunocorreiadev.docgen.backend.TestBackendApplication;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.springframework.core.env.Environment;

/** A separate JVM that starts the Core and prints the settings a test asks for, one per line. */
public final class StartFolderProbe {

  private StartFolderProbe() {}

  /** The data directory, then the names of the properties to print. */
  public static void main(String[] args) throws IOException {
    DataDirectory dataDirectory = DataDirectory.ensureCreated(Path.of(args[0]));
    try (RunningApplication app =
        DocGenBootstrap.start(TestBackendApplication.class, dataDirectory, RuntimeMode.CLI)) {
      Environment environment = app.context().getEnvironment();
      for (String name : List.of(args).subList(1, args.length)) {
        System.out.println(name + "=" + environment.getProperty(name));
      }
    }
  }
}
