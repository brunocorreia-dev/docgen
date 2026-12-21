package io.github.brunocorreiadev.docgen.backend.memory;

/**
 * The result of connecting a vault.
 *
 * @param exported notes moved from the database to the vault
 * @param sync the first scan of the vault
 */
public record VaultConnected(MemoryStatus status, int exported, SyncReport sync) {}
