/**
 * The {@code docgen} commands. Each one parses its arguments, calls application services of the
 * Core through {@link io.github.brunocorreiadev.docgen.cli.CliContext#core()} and prints the
 * result; none holds business rules (D-28), so the local API can offer the same operations by
 * calling the same services.
 */
package io.github.brunocorreiadev.docgen.cli.command;
