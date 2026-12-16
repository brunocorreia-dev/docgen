package io.github.brunocorreiadev.docgen.backend.persistence;

import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;
import java.nio.charset.StandardCharsets;

/**
 * Protects the database key while it rests in the key file (ADR 0008).
 *
 * <p>On Windows the key is sealed with DPAPI, bound to the user account: a copy of the data
 * directory taken to another account or machine cannot open it. On macOS and Linux the key is, for
 * now, kept in a file only its owner can read (pending decision D-26: Keychain and libsecret).
 */
sealed interface KeyProtector permits KeyProtector.Dpapi, KeyProtector.OwnerOnlyFile {

  /** Name written in the key file, so a file sealed by another protector is recognised. */
  String id();

  byte[] protect(byte[] key);

  /**
   * @throws DatabaseKeyException when the sealed key cannot be opened by this account
   */
  byte[] unprotect(byte[] sealed);

  static KeyProtector forCurrentPlatform(boolean windows) {
    return windows ? new Dpapi() : new OwnerOnlyFile();
  }

  /** Windows Data Protection API, current-user scope, never showing a prompt. */
  record Dpapi() implements KeyProtector {

    /** Extra secret mixed in by DPAPI: other programs of the same user need it too. */
    private static final byte[] ENTROPY =
        "io.github.brunocorreiadev.docgen/database-key/v1".getBytes(StandardCharsets.US_ASCII);

    @Override
    public String id() {
      return "dpapi";
    }

    @Override
    public byte[] protect(byte[] key) {
      return Crypt32Util.cryptProtectData(
          key, ENTROPY, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "DocGen database key", null);
    }

    @Override
    public byte[] unprotect(byte[] sealed) {
      try {
        return Crypt32Util.cryptUnprotectData(
            sealed, ENTROPY, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, null);
      } catch (RuntimeException e) {
        throw new DatabaseKeyException(
            "The database key cannot be opened by this Windows account (DPAPI). The data directory"
                + " was probably copied from another account or machine, or the Windows profile"
                + " was recreated.",
            e);
      }
    }
  }

  /** The key as is; the file and its folder are readable only by their owner. */
  record OwnerOnlyFile() implements KeyProtector {

    @Override
    public String id() {
      return "file";
    }

    @Override
    public byte[] protect(byte[] key) {
      return key.clone();
    }

    @Override
    public byte[] unprotect(byte[] sealed) {
      return sealed.clone();
    }
  }
}
