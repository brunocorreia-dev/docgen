package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.util.Optional;

/**
 * A secret store of the operating system: the macOS Keychain or the Linux Secret Service (ADR
 * 0009). It keeps the key that wraps the database key, so a copy of the data directory alone does
 * not open the database.
 *
 * <p>Items are named by an account under the service {@link #SERVICE}. Every call may show a prompt
 * of the system (unlock the keyring, allow access) and may then wait for the user.
 */
interface SecretVault {

  /** Service name of every DocGen item, as the Keychain and the keyring show it. */
  String SERVICE = "io.github.brunocorreiadev.docgen";

  /** Label shown to the user next to the item. */
  String LABEL = "DocGen database key";

  /** Name written in the key file as its protector. */
  String id();

  /**
   * Stores a new item.
   *
   * @throws VaultException when the vault cannot be used or an item with that account exists
   */
  void add(String account, byte[] secret);

  /**
   * @return the secret of the item, or empty when there is no such item
   * @throws VaultException when the vault cannot be used
   */
  Optional<byte[]> find(String account);

  /**
   * Removes the item; nothing happens when there is none.
   *
   * @throws VaultException when the vault cannot be used
   */
  void delete(String account);

  /** The vault of this system, or empty on Windows, whose key is sealed with DPAPI (ADR 0008). */
  static Optional<SecretVault> forSystem(OperatingSystem system) {
    return switch (system) {
      case MACOS -> Optional.of(new MacKeychain());
      case LINUX -> Optional.of(new LinuxSecretService());
      case WINDOWS -> Optional.empty();
    };
  }
}
