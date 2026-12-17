package io.github.brunocorreiadev.docgen.backend.persistence;

import com.sun.jna.platform.win32.Crypt32Util;
import com.sun.jna.platform.win32.WinCrypt;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Objects;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Protects the database key while it rests in the key file.
 *
 * <ul>
 *   <li>Windows: DPAPI, bound to the user account (ADR 0008).
 *   <li>macOS and Linux: a key kept in the system vault wraps the database key (ADR 0009).
 *   <li>Where no vault is usable: the key as is, in a file only its owner can read.
 * </ul>
 */
sealed interface KeyProtector
    permits KeyProtector.Dpapi, KeyProtector.OwnerOnlyFile, KeyProtector.Vaulted {

  /** Name written in the key file, so a file sealed by another protector is recognised. */
  String id();

  /**
   * @param header the lines of the key file before the sealed key; a protector that can, binds the
   *     sealed key to them, so an altered file is refused
   */
  byte[] protect(byte[] key, byte[] header);

  /**
   * @throws DatabaseKeyException when the sealed key cannot be opened
   */
  byte[] unprotect(byte[] sealed, byte[] header);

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
    public byte[] protect(byte[] key, byte[] header) {
      return Crypt32Util.cryptProtectData(
          key, ENTROPY, WinCrypt.CRYPTPROTECT_UI_FORBIDDEN, "DocGen database key", null);
    }

    @Override
    public byte[] unprotect(byte[] sealed, byte[] header) {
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

    static final String ID = "file";

    @Override
    public String id() {
      return ID;
    }

    @Override
    public byte[] protect(byte[] key, byte[] header) {
      return key.clone();
    }

    @Override
    public byte[] unprotect(byte[] sealed, byte[] header) {
      return sealed.clone();
    }
  }

  /**
   * The database key encrypted with AES-256-GCM by a key-encryption key that only the system vault
   * holds (ADR 0009). The key file and the vault item are both needed: neither opens the database
   * alone. The header of the file is authenticated, so an altered file is refused.
   *
   * @param item names the vault item; written in the key file
   */
  record Vaulted(SecretVault vault, String item) implements KeyProtector {

    private static final int KEK_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    public Vaulted {
      Objects.requireNonNull(vault, "vault");
      Objects.requireNonNull(item, "item");
    }

    /** Account of the vault item that holds the key-encryption key. */
    String account() {
      return "database-key/" + item;
    }

    @Override
    public String id() {
      return vault.id();
    }

    /**
     * Creates the key-encryption key in the vault, then seals the database key with it.
     *
     * @throws VaultException when the vault cannot take the item
     */
    @Override
    public byte[] protect(byte[] key, byte[] header) {
      byte[] kek = new byte[KEK_BYTES];
      RANDOM.nextBytes(kek);
      try {
        vault.add(account(), kek);
        byte[] stored =
            vault
                .find(account())
                .orElseThrow(() -> new VaultException("The vault lost the item just stored"));
        try {
          if (!Arrays.equals(stored, kek)) {
            throw new VaultException("The vault returned another value than the one stored");
          }
        } finally {
          Arrays.fill(stored, (byte) 0);
        }
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        byte[] sealed = cipher(Cipher.ENCRYPT_MODE, kek, nonce, header).doFinal(key);
        byte[] out = new byte[NONCE_BYTES + sealed.length];
        System.arraycopy(nonce, 0, out, 0, NONCE_BYTES);
        System.arraycopy(sealed, 0, out, NONCE_BYTES, sealed.length);
        return out;
      } catch (GeneralSecurityException e) {
        throw new IllegalStateException("AES-GCM is not available", e);
      } finally {
        Arrays.fill(kek, (byte) 0);
      }
    }

    @Override
    public byte[] unprotect(byte[] sealed, byte[] header) {
      byte[] kek;
      try {
        kek =
            vault
                .find(account())
                .orElseThrow(() ->
                    new DatabaseKeyException(
                        "The system vault ("
                            + vault.id()
                            + ") has no item "
                            + account()
                            + " for the database key, or it stayed locked. Without it the"
                            + " database cannot be opened: unlock the keychain or keyring"
                            + " and start DocGen again. Nothing was changed or deleted."));
      } catch (VaultException e) {
        throw new DatabaseKeyException(
            "The database key is kept in the system vault ("
                + vault.id()
                + "), which cannot be used now: "
                + e.getMessage()
                + ". Unlock it, or allow DocGen to use it, and start DocGen again. Nothing was"
                + " changed or deleted.",
            e);
      }
      try {
        if (kek.length != KEK_BYTES || sealed.length <= NONCE_BYTES) {
          throw new DatabaseKeyException("The database key file or its vault item is damaged");
        }
        byte[] nonce = Arrays.copyOf(sealed, NONCE_BYTES);
        return cipher(Cipher.DECRYPT_MODE, kek, nonce, header)
            .doFinal(sealed, NONCE_BYTES, sealed.length - NONCE_BYTES);
      } catch (AEADBadTagException e) {
        throw new DatabaseKeyException(
            "The database key file was altered, or its vault item belongs to another key file."
                + " Nothing was changed or deleted.",
            e);
      } catch (GeneralSecurityException e) {
        throw new IllegalStateException("AES-GCM is not available", e);
      } finally {
        Arrays.fill(kek, (byte) 0);
      }
    }

    private static Cipher cipher(int mode, byte[] kek, byte[] nonce, byte[] header)
        throws GeneralSecurityException {
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(mode, new SecretKeySpec(kek, "AES"), new GCMParameterSpec(TAG_BITS, nonce));
      cipher.updateAAD(header);
      return cipher;
    }
  }
}
