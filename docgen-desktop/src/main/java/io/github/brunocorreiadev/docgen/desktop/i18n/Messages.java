package io.github.brunocorreiadev.docgen.desktop.i18n;

import java.text.MessageFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.ResourceBundle;

/**
 * User-visible texts. Every text shown by a view comes from the {@code i18n/messages} bundle
 * (D-18): Brazilian Portuguese by default, English available.
 */
public final class Messages {

  public static final String BUNDLE = "i18n.messages";
  public static final String LOCALE_PROPERTY = "docgen.locale";
  public static final Locale DEFAULT_LOCALE = Locale.forLanguageTag("pt-BR");
  public static final List<Locale> SUPPORTED_LOCALES = List.of(DEFAULT_LOCALE, Locale.ENGLISH);

  private final ResourceBundle bundle;
  private final Locale locale;

  private Messages(ResourceBundle bundle, Locale locale) {
    this.bundle = bundle;
    this.locale = locale;
  }

  public static Messages forLocale(Locale locale) {
    Locale supported = supportedOrDefault(locale);
    // The base bundle is pt-BR; NoFallbackControl stops a pt-BR request from picking up the
    // JVM's default locale (for example English on a CI runner).
    ResourceBundle bundle =
        ResourceBundle.getBundle(
            BUNDLE,
            supported,
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    return new Messages(bundle, supported);
  }

  /** Locale from {@value #LOCALE_PROPERTY} (a language tag such as {@code en}), else pt-BR. */
  public static Locale configuredLocale() {
    String tag = System.getProperty(LOCALE_PROPERTY);
    return tag == null || tag.isBlank() ? DEFAULT_LOCALE : Locale.forLanguageTag(tag.strip());
  }

  static Locale supportedOrDefault(Locale requested) {
    if (requested == null) {
      return DEFAULT_LOCALE;
    }
    for (Locale supported : SUPPORTED_LOCALES) {
      if (supported.getLanguage().equals(requested.getLanguage())) {
        return supported;
      }
    }
    return DEFAULT_LOCALE;
  }

  public Locale locale() {
    return locale;
  }

  public String get(String key) {
    return bundle.getString(Objects.requireNonNull(key, "key"));
  }

  public String format(String key, Object... arguments) {
    return new MessageFormat(get(key), locale).format(arguments);
  }
}
