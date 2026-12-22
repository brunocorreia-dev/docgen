package io.github.brunocorreiadev.docgen.api.system;

import io.github.brunocorreiadev.docgen.api.model.VersionInfo;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Properties;

/** The versions this server reports. */
public final class ApiVersion {

  /**
   * Version of {@code docs/api/openapi.yaml} the controllers implement. The contract test checks
   * that it equals the file's {@code info.version}, so the two cannot drift apart.
   */
  public static final String CONTRACT = "0.5.0-draft";

  private static final String RESOURCE = "/docgen-api-version.properties";

  private static final VersionInfo INFO =
      new VersionInfo(application(), CONTRACT, String.valueOf(EngineContract.SUPPORTED_MAJOR));

  private ApiVersion() {}

  public static VersionInfo info() {
    return INFO;
  }

  /** The build's version, filtered into the resource by Maven; {@code unknown} without it. */
  static String application() {
    Properties properties = new Properties();
    try (InputStream in = ApiVersion.class.getResourceAsStream(RESOURCE)) {
      if (in == null) {
        return "unknown";
      }
      properties.load(in);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read " + RESOURCE, e);
    }
    return properties.getProperty("version", "unknown");
  }
}
