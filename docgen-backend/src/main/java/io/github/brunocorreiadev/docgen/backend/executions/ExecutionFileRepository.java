package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface ExecutionFileRepository extends JpaRepository<ExecutionFile, UUID> {

  List<ExecutionFile> findByOperationIdOrderByPositionAsc(UUID operationId);

  /** The files of several operations without their texts, which can be large. */
  @Query(
      """
      select f.operationId as operationId, f.action as action, f.path as path,
             f.afterSha256 as afterSha256, f.added as added, f.removed as removed
      from ExecutionFile f
      where f.operationId in :operations
      order by f.operationId, f.position
      """)
  List<Row> summaries(Collection<UUID> operations);

  /** A file without its texts. */
  interface Row {

    UUID getOperationId();

    ChangeAction getAction();

    String getPath();

    String getAfterSha256();

    int getAdded();

    int getRemoved();
  }
}
