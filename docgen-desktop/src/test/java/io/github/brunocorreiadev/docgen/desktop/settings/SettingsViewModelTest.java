package io.github.brunocorreiadev.docgen.desktop.settings;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.settings.SettingDefinition;
import io.github.brunocorreiadev.docgen.desktop.support.ViewModelTestSupport;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class SettingsViewModelTest extends ViewModelTestSupport {

  private final Map<String, String> stored = new HashMap<>();
  private final SettingsViewModel vm =
      new SettingsViewModel(
          new SettingsViewModel.Backend() {
            @Override
            public synchronized String get(SettingDefinition setting) {
              return stored.getOrDefault(setting.key(), setting.defaultValue());
            }

            @Override
            public synchronized void set(SettingDefinition setting, String value) {
              stored.put(setting.key(), value);
            }
          },
          runner,
          messages);

  @Test
  void savesValidValuesAndSaysWhenARestartIsNeeded() throws Exception {
    vm.load().get(5, TimeUnit.SECONDS);
    assertThat(vm.languageProperty().get()).isEqualTo("pt-BR");
    assertThat(vm.contextWindowProperty().get()).isEqualTo("8192");

    vm.languageProperty().set("en");
    vm.modelProperty().set(" llama3.2:3b ");
    vm.contextWindowProperty().set("16384");
    vm.save().get(5, TimeUnit.SECONDS);

    assertThat(stored)
        .containsEntry("ui.language", "en")
        .containsEntry("ai.model", "llama3.2:3b")
        .containsEntry("ai.context-window", "16384");
    assertThat(vm.messageProperty().get()).contains("next DocGen start");
  }

  @Test
  void refusesEverythingWhenOneValueIsInvalid() throws Exception {
    vm.load().get(5, TimeUnit.SECONDS);
    vm.modelProperty().set("llama3.2:3b");
    vm.contextWindowProperty().set("12");

    vm.save().get(5, TimeUnit.SECONDS);

    assertThat(stored).isEmpty();
    assertThat(vm.messageProperty().get()).startsWith("The context window must be");
  }
}
