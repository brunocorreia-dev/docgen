package io.github.brunocorreiadev.docgen.backend.analysis;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface AnalysisReportRepository extends JpaRepository<AnalysisReport, UUID> {

  List<AnalysisReport> findByProjectIdOrderByCreatedAtDesc(UUID projectId);
}
