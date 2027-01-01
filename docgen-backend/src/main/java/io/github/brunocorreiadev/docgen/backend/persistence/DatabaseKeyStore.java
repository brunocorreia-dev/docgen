package io.github.brunocorreiadev.docgen.backend.persistence;

import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The key that encrypts the database (ADR 0008): 256 random bits, created on first start and kept
 * in {@code keys/database.key}, sealed by a {@link KeyProtector}.
 *
 * <ul>
 *   <li>Windows: DPAPI.
 *   <li>macOS and Linux: a key-encryption key in the system vault (ADR 0009). Where no vault can be
 *       used, the key is kept as is in a file only its owner can read, and {@link
 *       DatabaseEncryption} moves it to the vault once one can be used.
 * </ul>
 *
 * <p>The user never types it, so encryption costs nothing in ease of use. An existing key file is
 * never overwritten, not even by two starts racing: a damaged or foreign one stops the start with
 * {@link DatabaseKeyException}. The one exception is {@link #replaceWithNext()}, which replaces a
 * key kept in a file by one sealed by the vault, once the database has been re-encrypted with it.
 */
public final class DatabaseKeyStore {

  public static final String FILE_NAME = "database.key";

  /** The key that replaces a {@code file} key while the database is re-encrypted (ADR 0009). */
  static final String NEXT_FILE_NAME = "database.key.next";

  static final String HEADER = "docgen-database-key-v1";
  static final int KEY_BYTES = 32;

  /**
   * System property that keeps DocGen away from the system vault when set to {@code none}. Tests
   * set it, so a build never writes to the developer's keychain or keyring.
   */
  public static final String VAULT_PROPERTY = "docgen.key-vault";

  private static final Logger log = LoggerFactory.getLogger(DatabaseKeyStore.class);
  private static final String PROTECTOR_PREFIX = "protector=";
  private static final String ITEM_PREFIX = "item=";
  private static final Pattern ITEM =
      Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private static final Set<PosixFilePermission> OWNER_DIRECTORY =
      PosixFilePermissions.fromString("rwx------");
  private static final Set<PosixFilePermission> OWNER_FILE =
      PosixFilePermissions.fromString("rw-------");

  private final Path keysDirectory;
  private final OperatingSystem system;
  private final Optional<SecretVault> vault;
  private final SecureRandom random = new SecureRandom();

  /**
   * @param vault the system vault, or empty where there is none (Windows) or it is turned off
   */
  DatabaseKeyStore(Path keysDirectory, OperatingSystem system, Optional<SecretVault> vault) {
    this.keysDirectory = Objects.requireNonNull(keysDirectory, "keysDirectory");
    this.system = Objects.requireNonNull(system, "system");
    this.vault = Objects.requireNonNull(vault, "vault");
  }

  public static DatabaseKeyStore forPlatform(DataDirectory dataDirectory) {
    OperatingSystem system = OperatingSystem.current();
    Optional<SecretVault> vault =
        vaultTurnedOff() ? Optional.empty() : SecretVault.forSystem(system);
    return new DatabaseKeyStore(dataDirectory.keysDirectory(), system, vault);
  }

  static boolean vaultTurnedOff() {
    return "none".equals(System.getProperty(VAULT_PROPERTY));
  }

  /**
   * A key read or created, with how it is protected.
   *
   * @param hex the key as 64 lowercase hex characters
   */
  public record StoredKey(String hex, KeyProtection protection) {

    public StoredKey {
      Objects.requireNonNull(hex, "hex");
      Objects.requireNonNull(protection, "protection");
    }

    /** Never shows the key. */
    @Override
    public String toString() {
      return "StoredKey[protection=" + protection + "]";
    }
  }

  /** Whether a key file is there, readable or not. */
  public boolean exists() {
    return Files.exists(keyFile(), LinkOption.NOFOLLOW_LINKS);
  }

  /** The key, if there is one. Unlike {@link #loadOrCreate}, it never creates one. */
  public synchronized Optional<StoredKey> load() {
    Path file = keyFile();
    try {
      return Files.exists(file, LinkOption.NOFOLLOW_LINKS)
          ? Optional.of(read(file))
          : Optional.empty();
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read the database key", e);
    }
  }

  /**
   * Gives a new data directory of the same user this key, sealed as it is here, so that both open
   * the same copies of the database.
   *
   * @throws DatabaseKeyException when the new one does not open the key, or has one already
   */
  synchronized void giveTo(DatabaseKeyStore other) throws IOException {
    if (other.exists()) {
      throw new DatabaseKeyException("There is already a database key in " + other.keysDirectory);
    }
    StoredKey key = read(keyFile());
    createPrivateDirectory(other.keysDirectory);
    createPrivateFile(other.keyFile());
    Files.write(other.keyFile(), Files.readAllBytes(keyFile()));
    if (!other.read(other.keyFile()).hex().equals(key.hex())) {
      throw new DatabaseKeyException("The database key could not be stored and read back");
    }
  }

  /** The key; created and stored if there is none yet. */
  public synchronized StoredKey loadOrCreate() {
    Path file = keyFile();
    try {
      if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
        return read(file);
      }
      return create(file);
    } catch (IOException e) {
      throw new UncheckedIOException("Could not read or create the database key", e);
    }
  }

  /** Whether {@code key} is kept in a file while this system has a vault to move it to. */
  public boolean canMoveToVault(StoredKey key) {
    return key.protection() == KeyProtection.FILE && vault.isPresent();
  }

  /** Whether a next key is waiting, from a re-encryption that did not finish. */
  public boolean hasNext() {
    return Files.exists(nextFile(), LinkOption.NOFOLLOW_LINKS);
  }

  /**
   * Creates a new key sealed by the system vault in {@link #NEXT_FILE_NAME}; the current key file
   * is not touched.
   *
   * @throws VaultException when the vault cannot be used now; nothing is left behind
   */
  public synchronized StoredKey createNext() throws IOException {
    if (vault.isEmpty()) {
      throw new VaultException("No system vault is in use");
    }
    createPrivateDirectory(keysDirectory);
    Path next = nextFile();
    byte[] key = new byte[KEY_BYTES];
    random.nextBytes(key);
    try {
      Sealed sealed = seal(key, false);
      try {
        write(sealed, next);
      } catch (IOException | RuntimeException e) {
        sealed.discard();
        throw e;
      }
      StoredKey stored = read(next);
      if (!stored.hex().equals(HexFormat.of().formatHex(key))) {
        throw new DatabaseKeyException("The next database key could not be stored and read back");
      }
      return stored;
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  /**
   * The next key, when there is one.
   *
   * @throws DatabaseKeyException when it cannot be opened
   */
  public synchronized Optional<StoredKey> readNext() throws IOException {
    Path next = nextFile();
    if (!Files.exists(next, LinkOption.NOFOLLOW_LINKS)) {
      return Optional.empty();
    }
    return Optional.of(read(next));
  }

  /**
   * Removes the next key and its vault item, once the database is known to open with the current
   * key. Opening the next key is not needed, so a lost or damaged one is removed too.
   */
  public synchronized void discardNext() throws IOException {
    Path next = nextFile();
    if (!Files.exists(next, LinkOption.NOFOLLOW_LINKS)) {
      return;
    }
    try {
      Parsed parsed = parse(next);
      if (protectorFor(parsed) instanceof KeyProtector.Vaulted vaulted
          && !vaulted.item().equals(currentItem())) {
        forget(vaulted);
      }
    } catch (DatabaseKeyException | IOException e) {
      log.warn(
          "The unused next database key could not be read; only its file is removed: {}",
          e.getMessage());
    }
    Files.delete(next);
  }

  /**
   * Makes the next key the key, once the database opens with it. This is the only replacement of
   * the key file: a key kept in a file by one sealed by the vault, never the other way round.
   */
  public synchronized void replaceWithNext() throws IOException {
    Path file = keyFile();
    Path next = nextFile();
    String nextProtector = parse(next).protectorId();
    if (vault.isEmpty() || !nextProtector.equals(vault.get().id())) {
      throw new DatabaseKeyException("The next database key is not sealed by the system vault");
    }
    if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)
        && !parse(file).protectorId().equals(KeyProtector.OwnerOnlyFile.ID)) {
      throw new DatabaseKeyException("Only a key kept in a file is ever replaced");
    }
    try {
      Files.move(next, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (AtomicMoveNotSupportedException e) {
      Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  private Path keyFile() {
    return keysDirectory.resolve(FILE_NAME);
  }

  private Path nextFile() {
    return keysDirectory.resolve(NEXT_FILE_NAME);
  }

  private StoredKey read(Path file) throws IOException {
    Parsed parsed = parse(file);
    KeyProtector protector = protectorFor(parsed);
    byte[] key = protector.unprotect(parsed.sealed(), parsed.header());
    try {
      if (key.length != KEY_BYTES) {
        throw new DatabaseKeyException("The database key file is damaged: " + file);
      }
      return new StoredKey(HexFormat.of().formatHex(key), KeyProtection.of(protector.id()));
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  /** The lines of a key file, before its key is opened. */
  private record Parsed(String protectorId, String item, byte[] header, byte[] sealed) {}

  private static Parsed parse(Path file) throws IOException {
    if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
      throw new DatabaseKeyException("The database key file is not a regular file: " + file);
    }
    List<String> lines = Files.readAllLines(file, StandardCharsets.US_ASCII);
    if (lines.size() < 3
        || !HEADER.equals(lines.get(0))
        || !lines.get(1).startsWith(PROTECTOR_PREFIX)) {
      throw damaged(file);
    }
    String protectorId = lines.get(1).substring(PROTECTOR_PREFIX.length());
    String item = null;
    int keyLine = 2;
    if (lines.get(2).startsWith(ITEM_PREFIX)) {
      item = lines.get(2).substring(ITEM_PREFIX.length());
      keyLine = 3;
      if (lines.size() < 4 || !ITEM.matcher(item).matches()) {
        throw damaged(file);
      }
    }
    StringBuilder header = new StringBuilder();
    for (int i = 0; i < keyLine; i++) {
      header.append(lines.get(i)).append('\n');
    }
    try {
      byte[] sealed = Base64.getDecoder().decode(lines.get(keyLine).trim());
      return new Parsed(
          protectorId, item, header.toString().getBytes(StandardCharsets.US_ASCII), sealed);
    } catch (IllegalArgumentException e) {
      throw new DatabaseKeyException("The database key file is damaged: " + file, e);
    }
  }

  private static DatabaseKeyException damaged(Path file) {
    return new DatabaseKeyException("The database key file is damaged: " + file);
  }

  /** The protector named by a key file, if this system uses it. */
  private KeyProtector protectorFor(Parsed parsed) {
    String id = parsed.protectorId();
    boolean windows = system == OperatingSystem.WINDOWS;
    if (parsed.item() == null) {
      if (windows && id.equals(KeyProtection.DPAPI.id())) {
        return new KeyProtector.Dpapi();
      }
      if (!windows && id.equals(KeyProtector.OwnerOnlyFile.ID)) {
        return new KeyProtector.OwnerOnlyFile();
      }
    } else if (id.equals(systemVaultId())) {
      if (vault.isEmpty()) {
        throw new DatabaseKeyException(
            "The database key is kept in the system vault ("
                + id
                + "), which this start was told not to use ("
                + VAULT_PROPERTY
                + "=none). Nothing was changed or deleted.");
      }
      return new KeyProtector.Vaulted(vault.get(), parsed.item());
    }
    throw new DatabaseKeyException(
        "The database key was sealed with '"
            + id
            + "', which DocGen does not use on this system: the data directory comes from another"
            + " system or account. Nothing was changed or deleted.");
  }

  private String systemVaultId() {
    return switch (system) {
      case MACOS -> KeyProtection.KEYCHAIN.id();
      case LINUX -> KeyProtection.SECRET_SERVICE.id();
      case WINDOWS -> "";
    };
  }

  /** The vault item named by the key file, if any; a missing or damaged file names none. */
  private String currentItem() {
    try {
      return Objects.requireNonNullElse(parse(keyFile()).item(), "");
    } catch (DatabaseKeyException | IOException e) {
      return "";
    }
  }

  /** Stores a new key in {@code file}, unless a key is already there: then that one is read. */
  StoredKey create(Path file) throws IOException {
    createPrivateDirectory(keysDirectory);
    byte[] key = new byte[KEY_BYTES];
    random.nextBytes(key);
    try {
      Sealed sealed = seal(key, true);
      try {
        write(sealed, file);
      } catch (FileAlreadyExistsException e) {
        sealed.discard();
        return read(file);
      } catch (IOException | RuntimeException e) {
        sealed.discard();
        throw e;
      }
      StoredKey stored = read(file);
      if (!stored.hex().equals(HexFormat.of().formatHex(key))) {
        throw new DatabaseKeyException("The database key could not be stored and read back");
      }
      return stored;
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  /** A key file's content and the protector that sealed it. */
  private record Sealed(KeyProtector protector, String content) {

    /** Removes the vault item of a key that was not stored. */
    void discard() {
      if (protector instanceof KeyProtector.Vaulted vaulted) {
        forget(vaulted);
      }
    }
  }

  /**
   * Seals {@code key}: DPAPI on Windows; elsewhere the vault, and, if allowed, a file when the
   * vault cannot be used.
   *
   * @throws VaultException when the vault cannot be used and a file is not allowed
   */
  private Sealed seal(byte[] key, boolean fileWithoutVault) {
    if (system == OperatingSystem.WINDOWS) {
      return seal(new KeyProtector.Dpapi(), null, key);
    }
    if (vault.isPresent()) {
      KeyProtector.Vaulted vaulted =
          new KeyProtector.Vaulted(vault.get(), UUID.randomUUID().toString());
      try {
        return seal(vaulted, vaulted.item(), key);
      } catch (VaultException e) {
        forget(vaulted);
        if (!fileWithoutVault) {
          throw e;
        }
        log.warn(
            "The system vault ({}) cannot keep the database key: {}. The key is kept in a file"
                + " that only this user can read, and will move to the vault once it can be used"
                + " (ADR 0009).",
            vaulted.id(),
            e.getMessage());
      }
    } else if (!fileWithoutVault) {
      throw new VaultException("No system vault is in use");
    }
    return seal(new KeyProtector.OwnerOnlyFile(), null, key);
  }

  private static Sealed seal(KeyProtector protector, String item, byte[] key) {
    String header =
        HEADER
            + "\n"
            + PROTECTOR_PREFIX
            + protector.id()
            + "\n"
            + (item == null ? "" : ITEM_PREFIX + item + "\n");
    byte[] sealed = protector.protect(key, header.getBytes(StandardCharsets.US_ASCII));
    return new Sealed(protector, header + Base64.getEncoder().encodeToString(sealed) + "\n");
  }

  /** Removes a vault item that no key file uses; a failure only leaves an unused item behind. */
  private static void forget(KeyProtector.Vaulted vaulted) {
    try {
      vaulted.vault().delete(vaulted.account());
    } catch (VaultException e) {
      log.warn("Could not remove the unused vault item {}: {}", vaulted.account(), e.getMessage());
    }
  }

  /** Writes {@code sealed} to {@code file} whole, never replacing a file that is there. */
  private static void write(Sealed sealed, Path file) throws IOException {
    Path partial = file.resolveSibling(file.getFileName() + ".partial");
    Files.deleteIfExists(partial);
    createPrivateFile(partial);
    try {
      Files.writeString(partial, sealed.content(), StandardCharsets.US_ASCII);
      publish(partial, file);
    } finally {
      Files.deleteIfExists(partial);
    }
  }

  /**
   * Puts the complete key file in place without ever replacing one that is there. A move cannot
   * promise that: an atomic move replaces the target on every system (rename on POSIX, MoveFileEx
   * on Windows). A hard link is created whole or not at all and fails when the name is taken; where
   * links are not supported, a plain move refuses an existing target too.
   */
  private static void publish(Path partial, Path file) throws IOException {
    try {
      Files.createLink(file, partial);
    } catch (FileAlreadyExistsException e) {
      throw e;
    } catch (UnsupportedOperationException | FileSystemException e) {
      // No hard links on this file system (FAT, some network shares).
      Files.move(partial, file);
    }
  }

  private static boolean posix(Path path) throws IOException {
    return Files.getFileStore(path).supportsFileAttributeView("posix");
  }

  private static void createPrivateDirectory(Path directory) throws IOException {
    if (Files.isSymbolicLink(directory)) {
      throw new IOException("The keys directory must not be a symbolic link: " + directory);
    }
    Files.createDirectories(directory);
    if (posix(directory)) {
      Files.setPosixFilePermissions(directory, OWNER_DIRECTORY);
    }
  }

  static void createPrivateFile(Path file) throws IOException {
    if (posix(file.getParent())) {
      FileAttribute<Set<PosixFilePermission>> ownerOnly =
          PosixFilePermissions.asFileAttribute(OWNER_FILE);
      Files.createFile(file, ownerOnly);
    } else {
      Files.createFile(file);
    }
  }
}
