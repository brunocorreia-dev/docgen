package io.github.brunocorreiadev.docgen.backend.persistence;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** A system vault in memory, which can be made unusable as a locked or missing one is. */
final class FakeVault implements SecretVault {

  private final Map<String, byte[]> items = new HashMap<>();
  private boolean unusable;

  @Override
  public String id() {
    return KeyProtection.SECRET_SERVICE.id();
  }

  @Override
  public synchronized void add(String account, byte[] secret) {
    requireUsable();
    if (items.containsKey(account)) {
      throw new VaultException("The vault already holds an item for " + account);
    }
    items.put(account, secret.clone());
  }

  @Override
  public synchronized Optional<byte[]> find(String account) {
    requireUsable();
    return Optional.ofNullable(items.get(account)).map(byte[]::clone);
  }

  @Override
  public synchronized void delete(String account) {
    requireUsable();
    items.remove(account);
  }

  synchronized void makeUnusable(boolean unusable) {
    this.unusable = unusable;
  }

  synchronized Map<String, byte[]> items() {
    return Map.copyOf(items);
  }

  synchronized void clear() {
    items.clear();
  }

  private void requireUsable() {
    if (unusable) {
      throw new VaultException("The vault is locked");
    }
  }
}
