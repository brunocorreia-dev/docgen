package io.github.brunocorreiadev.docgen.cli;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;
import picocli.CommandLine.IVersionProvider;

/**
 * {@code docgen --version}: read from a resource filtered at build time, so it answers without
 * starting Spring or opening the database.
 */
public final class VersionProvider implements IVersionProvider {

  static final String RESOURCE = "/docgen-cli-version.properties";

  /** The application version, such as {@code 0.1.0}. */
  public static String applicationVersion() {
    Properties properties = new Properties();
    try (InputStream in = VersionProvider.class.getResourceAsStream(RESOURCE)) {
      if (in == null) {
        return "unknown";
      }
      properties.load(in);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + RESOURCE, e);
    }
    return properties.getProperty("version", "unknown");
  }

  @Override
  public String[] getVersion() {
    return new String[] {
      "docgen " + applicationVersion(),
      "engine contract: v" + EngineContract.SUPPORTED_MAJOR,
      "java: "
          + System.getProperty("java.version")
          + " ("
          + System.getProperty("java.vendor")
          + "), os: "
          + System.getProperty("os.name")
          + " "
          + System.getProperty("os.arch")
    };
  }
}
