package io.github.brunocorreiadev.docgen.backend.memory;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface MemoryNoteRepository extends JpaRepository<MemoryNote, UUID> {

  long countByState(NoteState state);

  long countByStateAndStore(NoteState state, NoteStore store);

  List<MemoryNote> findByStoreAndState(NoteStore store, NoteState state);

  List<MemoryNote> findBySourceId(UUID sourceId);

  boolean existsBySourceIdAndPath(UUID sourceId, String path);

  long countByStore(NoteStore store);

  List<MemoryNote> findByRevisionOf(UUID revisionOf);

  List<MemoryNote> findByTitleKeyAndProjectId(String titleKey, UUID projectId);

  List<MemoryNote> findByTaskIdAndOrigin(UUID taskId, NoteOrigin origin);

  List<MemoryNote> findByTaskIdAndOriginAndCategory(
      UUID taskId, NoteOrigin origin, MemoryCategory category);

  /** Notes with the natural key of D-45 (category, project, folded title). */
  List<MemoryNote> findByTitleKeyAndCategory(String titleKey, MemoryCategory category);
}
