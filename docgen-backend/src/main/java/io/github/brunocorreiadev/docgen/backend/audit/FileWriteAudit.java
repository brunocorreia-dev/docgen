package io.github.brunocorreiadev.docgen.backend.audit;

import io.github.brunocorreiadev.docgen.backend.files.FileWritten;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Records every file DocGen writes outside its data folder (target architecture §11, "Auditoria de
 * operações"). Each record commits on its own: the caller's transaction may still roll back, but
 * the file is already on disk.
 */
@Component
class FileWriteAudit {

  private static final Logger LOG = LoggerFactory.getLogger(FileWriteAudit.class);

  private final AuditService audit;

  FileWriteAudit(AuditService audit) {
    this.audit = audit;
  }

  @EventListener
  void on(FileWritten written) {
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("path", written.path());
    detail.put("sha256", written.sha256());
    detail.put("bytes", written.bytes());
    String action =
        switch (written.kind()) {
          case REPOSITORY -> "FILE_WRITTEN";
          case EXPORT -> "FILE_EXPORTED";
          case VAULT -> "MEMORY_FILE_WRITTEN";
        };
    // A repository write or an export follows the user's confirmation (D-36); the Executor's
    // writes in B7 will name their task and the AGENT actor. A vault note is written by the memory
    // on behalf of whoever changed the note, which the memory's own record names (USER or AGENT):
    // this record only says that the file was written.
    Actor actor = written.kind() == FileWritten.Kind.VAULT ? Actor.SYSTEM : Actor.USER;
    try {
      audit.recordCompleted(actor, action, written.projectId(), null, detail);
    } catch (RuntimeException e) {
      // The file is written whatever happens here. Failing the caller would invite a second,
      // duplicate write, so the missing record is reported in the log instead.
      LOG.error("Could not record {} of {} in the audit trail", action, written.path(), e);
    }
  }
}
