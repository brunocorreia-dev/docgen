package io.github.brunocorreiadev.docgen.backend.commands;

import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

interface ProjectCommandPolicyRepository extends JpaRepository<ProjectCommandPolicy, UUID> {}
