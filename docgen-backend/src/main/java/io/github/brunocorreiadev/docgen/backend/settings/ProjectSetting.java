package io.github.brunocorreiadev.docgen.backend.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.UUID;

@Entity
@Table(name = "project_setting")
class ProjectSetting {

  @Embeddable
  record Key(
      @Column(name = "project_id") UUID projectId,
      @Column(name = "setting_key", length = 100) String settingKey)
      implements Serializable {}

  @EmbeddedId private Key id;

  @Column(name = "setting_value", nullable = false, length = SettingDefinition.MAX_VALUE_LENGTH)
  private String value;

  protected ProjectSetting() {}

  ProjectSetting(Key id, String value) {
    this.id = id;
    this.value = value;
  }

  String value() {
    return value;
  }

  void changeValue(String newValue) {
    this.value = newValue;
  }
}
