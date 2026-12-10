package io.github.brunocorreiadev.docgen.backend.settings;

import org.springframework.data.jpa.repository.JpaRepository;

interface ProjectSettingRepository extends JpaRepository<ProjectSetting, ProjectSetting.Key> {}
