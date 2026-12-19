package io.github.brunocorreiadev.docgen.backend.settings;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.metrics.MetricsService;
import io.github.brunocorreiadev.docgen.backend.settings.SettingDefinition.Scope;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads and writes global and per-project settings; an unset value reads as its default. */
@Service
public class SettingsService {

  private final AppSettingRepository appSettings;
  private final ProjectSettingRepository projectSettings;
  private final MetricsService metrics;

  SettingsService(
      AppSettingRepository appSettings,
      ProjectSettingRepository projectSettings,
      MetricsService metrics) {
    this.appSettings = appSettings;
    this.projectSettings = projectSettings;
    this.metrics = metrics;
  }

  @Transactional(readOnly = true)
  public String get(SettingDefinition setting) {
    requireScope(setting, Scope.APPLICATION);
    ThreadGuard.requireNotUiThread("read setting");
    return appSettings
        .findById(setting.key())
        .map(AppSetting::value)
        .orElse(setting.defaultValue());
  }

  @Transactional
  public void set(SettingDefinition setting, String value) {
    requireScope(setting, Scope.APPLICATION);
    requireValid(setting, value);
    ThreadGuard.requireNotUiThread("write setting");
    appSettings
        .findById(setting.key())
        .ifPresentOrElse(
            stored -> stored.changeValue(value),
            () -> appSettings.save(new AppSetting(setting.key(), value)));
    if (Settings.AI_MODEL.equals(setting) && !value.isBlank()) {
      metrics.recordMilestoneOnce(MetricsService.MILESTONE_MODEL_SELECTED);
    }
  }

  @Transactional(readOnly = true)
  public String get(UUID projectId, SettingDefinition setting) {
    requireScope(setting, Scope.PROJECT);
    ThreadGuard.requireNotUiThread("read setting");
    return projectSettings
        .findById(key(projectId, setting))
        .map(ProjectSetting::value)
        .orElse(setting.defaultValue());
  }

  /**
   * Stores a project setting.
   *
   * @throws IllegalArgumentException if the value is not accepted or the project does not exist
   */
  @Transactional
  public void set(UUID projectId, SettingDefinition setting, String value) {
    requireScope(setting, Scope.PROJECT);
    requireValid(setting, value);
    ThreadGuard.requireNotUiThread("write setting");
    ProjectSetting.Key key = key(projectId, setting);
    try {
      projectSettings
          .findById(key)
          .ifPresentOrElse(
              stored -> stored.changeValue(value),
              () -> projectSettings.saveAndFlush(new ProjectSetting(key, value)));
    } catch (DataIntegrityViolationException e) {
      throw new IllegalArgumentException("No project " + projectId, e);
    }
  }

  /** Forgets a stored project value, so the default applies again. */
  @Transactional
  public void reset(UUID projectId, SettingDefinition setting) {
    requireScope(setting, Scope.PROJECT);
    ThreadGuard.requireNotUiThread("write setting");
    projectSettings.deleteById(key(projectId, setting));
  }

  private static ProjectSetting.Key key(UUID projectId, SettingDefinition setting) {
    return new ProjectSetting.Key(Objects.requireNonNull(projectId, "projectId"), setting.key());
  }

  private static void requireScope(SettingDefinition setting, Scope scope) {
    if (Objects.requireNonNull(setting, "setting").scope() != scope) {
      throw new IllegalArgumentException(setting.key() + " is not a " + scope + " setting");
    }
  }

  private static void requireValid(SettingDefinition setting, String value) {
    if (!setting.isValid(value)) {
      throw new IllegalArgumentException("Value not accepted for " + setting.key());
    }
  }
}
