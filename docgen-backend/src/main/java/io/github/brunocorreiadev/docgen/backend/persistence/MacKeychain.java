package io.github.brunocorreiadev.docgen.backend.persistence;

import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import com.sun.jna.platform.mac.CoreFoundation;
import com.sun.jna.platform.mac.CoreFoundation.CFDataRef;
import com.sun.jna.platform.mac.CoreFoundation.CFDictionaryRef;
import com.sun.jna.platform.mac.CoreFoundation.CFIndex;
import com.sun.jna.platform.mac.CoreFoundation.CFMutableDictionaryRef;
import com.sun.jna.platform.mac.CoreFoundation.CFStringRef;
import com.sun.jna.platform.mac.CoreFoundation.CFTypeRef;
import com.sun.jna.ptr.PointerByReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The login Keychain of macOS, through the {@code SecItem} functions of Security.framework (ADR
 * 0009). Loaded with JNA over the CoreFoundation mapping of jna-platform: no process is started and
 * no Java dependency is added.
 *
 * <p>Items are generic passwords in the login keychain, marked as not synchronisable. macOS lets
 * the program that created an item read it without asking; another program, or DocGen after an
 * update while its installers are not signed (D-22), gets a prompt from the system.
 */
final class MacKeychain implements SecretVault {

  private static final int ERR_SEC_SUCCESS = 0;
  private static final int ERR_SEC_ITEM_NOT_FOUND = -25300;
  private static final int ERR_SEC_DUPLICATE_ITEM = -25299;

  /** The functions of Security.framework that DocGen calls. */
  interface Security extends Library {
    int SecItemAdd(CFDictionaryRef attributes, PointerByReference result);

    int SecItemCopyMatching(CFDictionaryRef query, PointerByReference result);

    int SecItemDelete(CFDictionaryRef query);

    CFStringRef SecCopyErrorMessageString(int status, Pointer reserved);
  }

  private Loaded loaded;

  @Override
  public String id() {
    return KeyProtection.KEYCHAIN.id();
  }

  private static final String NAME = "The macOS Keychain";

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
          remove(library(), account);
          return null;
        });
  }

  private static void store(Loaded lib, String account, byte[] secret) {
    try (Query query = lib.item(account)) {
      query.put(lib.label, CFStringRef.createCFString(LABEL));
      query.set(lib.synchronizable, lib.booleanFalse);
      query.put(lib.valueData, data(secret));
      int status = lib.security.SecItemAdd(query.dictionary, null);
      if (status == ERR_SEC_DUPLICATE_ITEM) {
        throw new VaultException("The Keychain already holds an item for " + account);
      }
      check(lib, status, "store the database key in");
    }
  }

  private static Optional<byte[]> find(Loaded lib, String account) {
    try (Query query = lib.item(account)) {
      query.set(lib.returnData, lib.booleanTrue);
      query.set(lib.matchLimit, lib.matchLimitOne);
      PointerByReference result = new PointerByReference();
      int status = lib.security.SecItemCopyMatching(query.dictionary, result);
      if (status == ERR_SEC_ITEM_NOT_FOUND) {
        return Optional.empty();
      }
      check(lib, status, "read the database key from");
      CFDataRef data = new CFDataRef(result.getValue());
      try {
        return Optional.of(data.getBytePtr().getByteArray(0, data.getLength()));
      } finally {
        data.release();
      }
    }
  }

  private static void remove(Loaded lib, String account) {
    try (Query query = lib.item(account)) {
      int status = lib.security.SecItemDelete(query.dictionary);
      if (status != ERR_SEC_ITEM_NOT_FOUND) {
        check(lib, status, "remove an item from");
      }
    }
  }

  private static CFDataRef data(byte[] bytes) {
    try (Memory memory = new Memory(bytes.length)) {
      memory.write(0, bytes, 0, bytes.length);
      try {
        // CFDataCreate copies the bytes.
        return CoreFoundation.INSTANCE.CFDataCreate(null, memory, new CFIndex(bytes.length));
      } finally {
        memory.clear();
      }
    }
  }

  private static void check(Loaded lib, int status, String action) {
    if (status == ERR_SEC_SUCCESS) {
      return;
    }
    String reason = "OSStatus " + status;
    CFStringRef message = lib.security.SecCopyErrorMessageString(status, null);
    if (message != null) {
      try {
        reason = message.stringValue() + " (" + reason + ")";
      } finally {
        message.release();
      }
    }
    throw new VaultException("Could not " + action + " the macOS Keychain: " + reason);
  }

  private synchronized Loaded library() {
    if (loaded == null) {
      try {
        loaded = new Loaded();
      } catch (UnsatisfiedLinkError e) {
        throw new VaultException("Security.framework could not be loaded", e);
      }
    }
    return loaded;
  }

  /** Security.framework and the constants it exports, read once. */
  private static final class Loaded {
    final Security security;
    final CFTypeRef itemClass;
    final CFTypeRef genericPassword;
    final CFTypeRef service;
    final CFTypeRef account;
    final CFTypeRef label;
    final CFTypeRef synchronizable;
    final CFTypeRef valueData;
    final CFTypeRef returnData;
    final CFTypeRef matchLimit;
    final CFTypeRef matchLimitOne;
    final CFTypeRef booleanTrue;
    final CFTypeRef booleanFalse;
    final Pointer keyCallBacks;
    final Pointer valueCallBacks;

    Loaded() {
      NativeLibrary framework = NativeLibrary.getInstance("Security");
      security = com.sun.jna.Native.load("Security", Security.class);
      itemClass = constant(framework, "kSecClass");
      genericPassword = constant(framework, "kSecClassGenericPassword");
      service = constant(framework, "kSecAttrService");
      account = constant(framework, "kSecAttrAccount");
      label = constant(framework, "kSecAttrLabel");
      synchronizable = constant(framework, "kSecAttrSynchronizable");
      valueData = constant(framework, "kSecValueData");
      returnData = constant(framework, "kSecReturnData");
      matchLimit = constant(framework, "kSecMatchLimit");
      matchLimitOne = constant(framework, "kSecMatchLimitOne");
      NativeLibrary coreFoundation = NativeLibrary.getInstance("CoreFoundation");
      booleanTrue = constant(coreFoundation, "kCFBooleanTrue");
      booleanFalse = constant(coreFoundation, "kCFBooleanFalse");
      keyCallBacks = coreFoundation.getGlobalVariableAddress("kCFTypeDictionaryKeyCallBacks");
      valueCallBacks = coreFoundation.getGlobalVariableAddress("kCFTypeDictionaryValueCallBacks");
    }

    /** A query naming DocGen's generic password for {@code name}. */
    Query item(String name) {
      Query query = new Query(this);
      query.set(itemClass, genericPassword);
      query.put(service, CFStringRef.createCFString(SERVICE));
      query.put(account, CFStringRef.createCFString(name));
      return query;
    }

    private static CFTypeRef constant(NativeLibrary library, String name) {
      return new CFTypeRef(library.getGlobalVariableAddress(name).getPointer(0));
    }
  }

  /** A dictionary that retains its keys and values; values created for it are released with it. */
  private static final class Query implements AutoCloseable {
    final CFMutableDictionaryRef dictionary;
    private final List<CFTypeRef> owned = new ArrayList<>();

    Query(Loaded lib) {
      dictionary =
          CoreFoundation.INSTANCE.CFDictionaryCreateMutable(
              null, new CFIndex(0), lib.keyCallBacks, lib.valueCallBacks);
    }

    /** Sets a constant value. */
    void set(CFTypeRef key, CFTypeRef value) {
      CoreFoundation.INSTANCE.CFDictionarySetValue(dictionary, key, value);
    }

    /** Sets a value created for this query; it is released with the query. */
    void put(CFTypeRef key, CFTypeRef value) {
      owned.add(value);
      set(key, value);
    }

    @Override
    public void close() {
      dictionary.release();
      for (CFTypeRef value : owned) {
        value.release();
      }
    }
  }
}
