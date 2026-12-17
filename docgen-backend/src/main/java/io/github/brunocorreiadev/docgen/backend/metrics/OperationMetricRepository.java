package io.github.brunocorreiadev.docgen.backend.metrics;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface OperationMetricRepository extends JpaRepository<OperationMetric, UUID> {}
