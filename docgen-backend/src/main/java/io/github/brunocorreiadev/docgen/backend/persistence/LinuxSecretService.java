package io.github.brunocorreiadev.docgen.backend.persistence;

import com.sun.jna.Library;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.ptr.PointerByReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Optional;

/**
 * The Secret Service of the Linux desktop (GNOME Keyring and others), through the system's
 * libsecret (ADR 0009). Loaded with JNA: no process is started and no Java dependency is added.
 *
 * <p>The Secret Service does not tell applications apart: any program of the user, in the same
 * session, can read the item. It protects against a copy of the data directory, which is the threat
 * (T-26); malware running as the user is outside the threat model.
 */
final class LinuxSecretService implements SecretVault {

  /** Schema of DocGen items: the account names the item, the schema name the application. */
  private static final String SCHEMA_NAME = SERVICE + ".DatabaseKey";

  private static final String ACCOUNT_ATTRIBUTE = "account";

  private static final String NAME = "The Secret Service";

  /** The functions of libsecret and GLib that DocGen calls. */
  interface LibSecret extends Library {
    int secret_password_store_sync(
        Schema schema,
        String collection,
        String label,
        String password,
        Pointer cancellable,
        PointerByReference error,
        Object... attributes);

    Pointer secret_password_lookup_sync(
        Schema schema, Pointer cancellable, PointerByReference error, Object... attributes);

    int secret_password_clear_sync(
        Schema schema, Pointer cancellable, PointerByReference error, Object... attributes);

    /** Wipes and frees a secret returned by libsecret. */
    void secret_password_free(Pointer password);

    /** From GLib, which libsecret loads. */
    void g_error_free(Pointer error);
  }

  /** {@code SecretSchema} of libsecret: a name, flags and up to 32 attributes. */
  @Structure.FieldOrder({
    "name",
    "flags",
    "attributes",
    "reserved",
    "reserved1",
    "reserved2",
    "reserved3",
    "reserved4",
    "reserved5",
    "reserved6",
    "reserved7"
  })
  public static final class Schema extends Structure {
    public String name;
    public int flags;
    public Attribute[] attributes = new Attribute[32];
    public int reserved;
    public Pointer reserved1;
    public Pointer reserved2;
    public Pointer reserved3;
    public Pointer reserved4;
    public Pointer reserved5;
    public Pointer reserved6;
    public Pointer reserved7;

    public Schema() {
      for (int i = 0; i < attributes.length; i++) {
        attributes[i] = new Attribute();
      }
      name = SCHEMA_NAME;
      // SECRET_SCHEMA_NONE: libsecret checks the schema name of the items it finds.
      flags = 0;
      attributes[0].name = ACCOUNT_ATTRIBUTE;
      // SECRET_SCHEMA_ATTRIBUTE_STRING
      attributes[0].type = 0;
      write();
    }
  }

  /** {@code SecretSchemaAttribute}; a null name ends the list. */
  @Structure.FieldOrder({"name", "type"})
  public static final class Attribute extends Structure {
    public String name;
    public int type;
  }

  /** {@code GError}: what went wrong, in the user's language, always in UTF-8. */
  @Structure.FieldOrder({"domain", "code", "message"})
  public static final class GError extends Structure {
    public int domain;
    public int code;
    public Pointer message;

    public GError(Pointer pointer) {
      super(pointer);
      read();
    }
  }

  /**
   * One for the whole process, never let go. JNA unloads a library that nothing refers to any more,
   * and libsecret does not survive that: GLib is never unloaded and keeps the types of the first
   * copy, so the next call, with a second copy, would wait for its own types for ever.
   */
  private static Loaded loaded;

  @Override
  public String id() {
    return KeyProtection.SECRET_SERVICE.id();
  }

  @Override
  public void add(String account, byte[] secret) {
    VaultException.guard(
        NAME,
        () -> {
          store(library(), account, secret);
          return null;
        });
  }

  @Override
  public Optional<byte[]> find(String account) {
    return VaultException.guard(NAME, () -> find(library(), account));
  }

  @Override
  public void delete(String account) {
    VaultException.guard(
        NAME,
        () -> {
          Loaded lib = library();
          PointerByReference error = new PointerByReference();
          lib.secret.secret_password_clear_sync(
              lib.schema, null, error, ACCOUNT_ATTRIBUTE, account, null);
          check(lib, error, "remove an item from");
          return null;
        });
  }

  private static void store(Loaded lib, String account, byte[] secret) {
    if (find(lib, account).isPresent()) {
      // libsecret would silently replace it: an item is never overwritten.
      throw new VaultException("The Secret Service already holds an item for " + account);
    }
    PointerByReference error = new PointerByReference();
    String encoded = Base64.getEncoder().encodeToString(secret);
    int stored =
        lib.secret.secret_password_store_sync(
            lib.schema, null, LABEL, encoded, null, error, ACCOUNT_ATTRIBUTE, account, null);
    check(lib, error, "store the database key in");
    if (stored == 0) {
      throw new VaultException("The Secret Service did not store the database key");
    }
  }

  private static Optional<byte[]> find(Loaded lib, String account) {
    PointerByReference error = new PointerByReference();
    Pointer secret =
        lib.secret.secret_password_lookup_sync(
            lib.schema, null, error, ACCOUNT_ATTRIBUTE, account, null);
    check(lib, error, "read the database key from");
    if (secret == null) {
      return Optional.empty();
    }
    try {
      String encoded = secret.getString(0, StandardCharsets.US_ASCII.name());
      return Optional.of(Base64.getDecoder().decode(encoded));
    } catch (IllegalArgumentException e) {
      throw new VaultException("The Secret Service item " + account + " is damaged", e);
    } finally {
      lib.secret.secret_password_free(secret);
    }
  }

  private static void check(Loaded lib, PointerByReference error, String action) {
    Pointer pointer = error.getValue();
    if (pointer == null) {
      return;
    }
    String message;
    try {
      Pointer text = new GError(pointer).message;
      message = text == null ? "no reason given" : text.getString(0, StandardCharsets.UTF_8.name());
    } finally {
      lib.secret.g_error_free(pointer);
    }
    throw new VaultException("Could not " + action + " the Secret Service: " + message);
  }

  private static synchronized Loaded library() {
    if (loaded == null) {
      requireSessionBus();
      try {
        loaded = new Loaded(Loaded.loadSecret(), new Schema());
      } catch (UnsatisfiedLinkError e) {
        throw new VaultException("libsecret is not installed (package libsecret-1-0)", e);
      }
    }
    return loaded;
  }

  /**
   * Without a session bus, GLib would try to start one ({@code dbus-launch}): a process DocGen did
   * not ask for. A desktop session always has one; a console or SSH session usually not.
   */
  private static void requireSessionBus() {
    String address = System.getenv("DBUS_SESSION_BUS_ADDRESS");
    if (address != null && !address.isBlank()) {
      return;
    }
    String runtime = System.getenv("XDG_RUNTIME_DIR");
    if (runtime != null && !runtime.isBlank() && Files.exists(Path.of(runtime, "bus"))) {
      return;
    }
    throw new VaultException("There is no desktop session bus, so no Secret Service");
  }

  /** The loaded library and the schema, kept alive as long as the library is used. */
  private record Loaded(LibSecret secret, Schema schema) {

    static LibSecret loadSecret() {
      // The versioned name: the unversioned libsecret-1.so is only in the -dev package.
      return com.sun.jna.Native.load("libsecret-1.so.0", LibSecret.class);
    }
  }
}
