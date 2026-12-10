package io.github.brunocorreiadev.docgen.desktop.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.desktop.shell.NavigationSection;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Properties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class MessagesTest {

  @AfterEach
  void clearProperty() {
    System.clearProperty(Messages.LOCALE_PROPERTY);
  }

  @Test
  void bothBundlesHaveTheSameKeys() throws IOException {
    assertThat(load("/i18n/messages_en.properties").stringPropertyNames())
        .containsExactlyInAnyOrderElementsOf(
            load("/i18n/messages.properties").stringPropertyNames());
  }

  @Test
  void everyNavigationSectionHasALabelInEveryLocale() {
    for (Locale locale : Messages.SUPPORTED_LOCALES) {
      Messages messages = Messages.forLocale(locale);
      for (NavigationSection section : NavigationSection.values()) {
        assertThat(messages.get(section.labelKey())).as("%s in %s", section, locale).isNotBlank();
      }
    }
  }

  @Test
  void defaultsToPortugueseEvenWhenTheJvmLocaleIsEnglish() {
    Locale previous = Locale.getDefault();
    Locale.setDefault(Locale.ENGLISH);
    try {
      Messages messages = Messages.forLocale(Messages.configuredLocale());
      assertThat(messages.locale()).isEqualTo(Messages.DEFAULT_LOCALE);
      assertThat(messages.get("nav.settings")).isEqualTo("Configurações");
    } finally {
      Locale.setDefault(previous);
    }
  }

  @Test
  void switchesLanguageThroughConfiguration() {
    System.setProperty(Messages.LOCALE_PROPERTY, "en");

    Messages messages = Messages.forLocale(Messages.configuredLocale());

    assertThat(messages.locale()).isEqualTo(Locale.ENGLISH);
    assertThat(messages.get("nav.settings")).isEqualTo("Settings");
  }

  @Test
  void unsupportedLanguageFallsBackToPortuguese() {
    assertThat(Messages.forLocale(Locale.JAPANESE).locale()).isEqualTo(Messages.DEFAULT_LOCALE);
    assertThat(Messages.forLocale(Locale.US).locale()).isEqualTo(Locale.ENGLISH);
  }

  @Test
  void formatsArguments() {
    assertThat(Messages.forLocale(Locale.ENGLISH).format("status.version", "1.2.3"))
        .isEqualTo("Version 1.2.3");
  }

  private static Properties load(String resource) throws IOException {
    Properties properties = new Properties();
    try (InputStream in = MessagesTest.class.getResourceAsStream(resource)) {
      assertThat(in).as(resource).isNotNull();
      properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
    }
    return properties;
  }
}
