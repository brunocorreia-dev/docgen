package io.github.brunocorreiadev.docgen.cli.core;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring configuration of the CLI: the Core's services and nothing else.
 *
 * <p>Only the backend packages are scanned. The CLI classes are not Spring beans; they receive
 * services through {@link CoreAccess}, so the Core stays unaware of how it is driven.
 */
@SpringBootApplication(scanBasePackages = "io.github.brunocorreiadev.docgen.backend")
public class CliApplication {}
