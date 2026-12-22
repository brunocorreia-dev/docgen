package io.github.brunocorreiadev.docgen.backend.executions;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ExecutionCommandRepository extends JpaRepository<ExecutionCommand, UUID> {}
