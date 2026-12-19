package io.github.brunocorreiadev.docgen.desktop.app;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring configuration of the desktop application: scans the backend and desktop packages.
 *
 * <p>The two packages are named one by one, not through their common parent: the installed app also
 * carries the CLI (docgen-cli.jar, D-43), and jpackage puts every jar of the app on the class path
 * of every launcher. Scanning the parent would load the CLI's Spring configuration into the desktop
 * application.
 */
@SpringBootApplication(
    scanBasePackages = {
      "io.github.brunocorreiadev.docgen.backend",
      "io.github.brunocorreiadev.docgen.desktop"
    })
public class DesktopConfiguration {}
