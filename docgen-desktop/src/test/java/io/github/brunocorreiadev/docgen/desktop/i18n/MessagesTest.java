package io.github.brunocorreiadev.docgen.desktop.i18n;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.Lane;
import io.github.brunocorreiadev.docgen.backend.ai.ModelFit;
import io.github.brunocorreiadev.docgen.backend.ai.ModelService;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisService;
import io.github.brunocorreiadev.docgen.backend.chat.ChatService;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentKind;
import io.github.brunocorreiadev.docgen.backend.documents.DocumentService;
import io.github.brunocorreiadev.docgen.backend.documents.VersionSource;
import io.github.brunocorreiadev.docgen.backend.engine.EngineDiagnostics;
import io.github.brunocorreiadev.docgen.backend.files.ExclusionReason;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.backend.operations.OperationState;
import io.github.brunocorreiadev.docgen.backend.workspace.RepositoryStatus;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import io.github.brunocorreiadev.docgen.desktop.shell.NavigationSection;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
  void noTextHasALoneApostrophe() throws IOException {
    // MessageFormat reads a single quote as the start of a quoted part and drops it; a text
    // needs two to show one.
    for (String resource : List.of("/i18n/messages.properties", "/i18n/messages_en.properties")) {
      Properties properties = load(resource);
      for (String key : properties.stringPropertyNames()) {
        assertThat(properties.getProperty(key).replace("''", ""))
            .as(resource + " " + key)
            .doesNotContain("'");
      }
    }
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
  void everyValueShownByTheInterfaceHasATextInEveryLocale() {
    Map<String, List<String>> prefixes = new LinkedHashMap<>();
    prefixes.put("projects.status.", names(RepositoryStatus.values()));
    prefixes.put("ai.fit.", names(ModelFit.values()));
    prefixes.put("ai.fit.short.", names(ModelFit.values()));
    prefixes.put("ai.lane.", names(Lane.values()));
    prefixes.put("history.state.", names(OperationState.values()));
    prefixes.put("exclusion.", names(ExclusionReason.values()));
    prefixes.put("documents.kind.", names(DocumentKind.values()));
    prefixes.put("documents.source.", names(VersionSource.values()));
    prefixes.put("error.path.", names(RepositoryPathException.Problem.values()));
    prefixes.put("error.workspace.", names(WorkspaceException.Reason.values()));
    prefixes.put("error.write.", names(WriteRefusedException.Problem.values()));
    prefixes.put(
        "operation.type.",
        List.of(
            AnalysisService.OPERATION_TYPE,
            DocumentService.OPERATION_TYPE,
            ChatService.OPERATION_TYPE,
            ModelService.PULL,
            ModelService.DELETE,
            ModelService.INFERENCE_TEST,
            EngineDiagnostics.OPERATION_TYPE));
    prefixes.put("settings.language.", List.of("pt-BR", "en"));
    for (Locale locale : Messages.SUPPORTED_LOCALES) {
      Messages messages = Messages.forLocale(locale);
      prefixes.forEach((prefix, values) -> {
        for (String value : values) {
          assertThat(messages.get(prefix + value))
              .as("%s%s in %s", prefix, value, locale)
              .isNotBlank();
        }
      });
    }
  }

  private static List<String> names(Enum<?>[] values) {
    return java.util.Arrays.stream(values).map(Enum::name).toList();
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
