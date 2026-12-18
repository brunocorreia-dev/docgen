package io.github.brunocorreiadev.docgen.backend.documents;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface DocumentVersionRepository extends JpaRepository<DocumentVersion, UUID> {

  Optional<DocumentVersion> findFirstByDocumentIdOrderByNumberDesc(UUID documentId);

  /** The versions without their content: only its length is read, in the database. */
  @Query(
      """
      select new io.github.brunocorreiadev.docgen.backend.documents.DocumentVersionInfo(
          v.id, v.documentId, v.number, v.source, v.sha256, cast(length(v.content) as Integer),
          v.operationId, v.model, v.promptVersion, v.createdAt, v.appliedAt)
      from DocumentVersion v
      where v.documentId = :documentId
      order by v.number desc
      """)
  List<DocumentVersionInfo> findInfoByDocumentId(UUID documentId);

  /** Whether a version has exactly this content, by its hash, without reading any content. */
  boolean existsByDocumentIdAndSha256(UUID documentId, String sha256);

  /** Number of the newest version, without reading any content. */
  @Query("select max(v.number) from DocumentVersion v where v.documentId = :documentId")
  Optional<Integer> findLatestNumber(UUID documentId);

  /** Number of the newest version of each document of a project that has versions. */
  @Query(
      """
      select v.documentId as documentId, max(v.number) as latest
      from DocumentVersion v
      where v.documentId in (select d.id from Document d where d.projectId = :projectId)
      group by v.documentId
      """)
  List<LatestNumber> findLatestNumbers(UUID projectId);

  interface LatestNumber {
    UUID getDocumentId();

    int getLatest();
  }
}
