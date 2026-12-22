package io.github.brunocorreiadev.docgen.backend.analysis;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface AnalysisReportRepository extends JpaRepository<AnalysisReport, UUID> {

  List<AnalysisReport> findByProjectIdOrderByCreatedAtDesc(UUID projectId);

  Optional<AnalysisReport> findFirstByProjectIdOrderByCreatedAtDesc(UUID projectId);

  Optional<AnalysisReport> findFirstByOperationId(UUID operationId);
}
