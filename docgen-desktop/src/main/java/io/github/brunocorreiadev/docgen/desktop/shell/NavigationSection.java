package io.github.brunocorreiadev.docgen.desktop.shell;

/**
 * Top-level areas of the main window, in navigation order. Each maps to a product module of the
 * vision document; in Phase 02 every area is a placeholder.
 */
public enum NavigationSection {
  DASHBOARD,
  PROJECTS,
  ANALYSIS,
  REQUIREMENTS,
  DOCUMENTS,
  CHAT,
  AI,
  HISTORY,
  SETTINGS;

  /** Bundle key of the section's label, e.g. {@code nav.dashboard}. */
  public String labelKey() {
    return "nav." + name().toLowerCase(java.util.Locale.ROOT);
  }
}
