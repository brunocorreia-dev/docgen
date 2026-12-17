package io.github.brunocorreiadev.docgen.backend.persistence;

/** How the database key is protected where it rests, as the settings screen shows it. */
public enum KeyProtection {
  /** Windows DPAPI, bound to the user account (ADR 0008). */
  DPAPI("dpapi", true),
  /** A key in the macOS login Keychain wraps the database key (ADR 0009). */
  KEYCHAIN("keychain", true),
  /** A key in the Linux Secret Service wraps the database key (ADR 0009). */
  SECRET_SERVICE("secret-service", true),
  /** No system vault was usable: only the permissions of the key file protect it. */
  FILE("file", false);

  private final String id;
  private final boolean bySystem;

  KeyProtection(String id, boolean bySystem) {
    this.id = id;
    this.bySystem = bySystem;
  }

  /** The protector name written in the key file. */
  public String id() {
    return id;
  }

  /**
   * Whether a secret of the operating system is needed to open the key, so that a copy of the data
   * directory alone does not open the database.
   */
  public boolean bySystem() {
    return bySystem;
  }

  static KeyProtection of(String id) {
    for (KeyProtection protection : values()) {
      if (protection.id.equals(id)) {
        return protection;
      }
    }
    throw new IllegalArgumentException("Unknown key protector: " + id);
  }
}
