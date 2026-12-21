package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.memory.VaultConnected;

/**
 * The {@code VaultConnected} schema.
 *
 * @param exported notes moved from the database to the vault ({@code exportInternalNotes})
 * @param sync the scan that followed the connection
 */
public record VaultConnectedView(MemoryStatusView status, int exported, SyncReportView sync) {

  public static VaultConnectedView of(VaultConnected connected) {
    return new VaultConnectedView(
        MemoryStatusView.of(connected.status()),
        connected.exported(),
        SyncReportView.of(connected.sync()));
  }
}
