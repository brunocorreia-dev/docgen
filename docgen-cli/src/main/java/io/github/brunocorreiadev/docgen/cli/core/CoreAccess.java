package io.github.brunocorreiadev.docgen.cli.core;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;

/**
 * The Core as commands see it: a source of application services.
 *
 * <p>Commands never start Spring themselves; they ask {@link
 * io.github.brunocorreiadev.docgen.cli.CliContext#core()}, which opens the Core on first use. That
 * keeps {@code --help} and {@code --version} instant and lets unit tests hand commands fake
 * services. In phase B4 a second implementation talks to a running server over HTTP (ADR 0013).
 */
public interface CoreAccess extends AutoCloseable {

  /** The application service of the given type, such as {@code ProjectService}. */
  <T> T service(Class<T> type);

  /** The data directory this Core uses. */
  DataDirectory dataDirectory();

  /** Stops the Core and releases the instance lock. Safe to call twice. */
  @Override
  void close();
}
