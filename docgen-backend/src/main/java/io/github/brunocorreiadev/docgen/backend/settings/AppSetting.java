package io.github.brunocorreiadev.docgen.backend.settings;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "app_setting")
class AppSetting {

  @Id
  @Column(name = "setting_key", length = 100)
  private String key;

  @Column(name = "setting_value", nullable = false, length = SettingDefinition.MAX_VALUE_LENGTH)
  private String value;

  protected AppSetting() {}

  AppSetting(String key, String value) {
    this.key = key;
    this.value = value;
  }

  String value() {
    return value;
  }

  void changeValue(String newValue) {
    this.value = newValue;
  }
}
