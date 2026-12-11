package io.github.brunocorreiadev.docgen.desktop.ui;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;

/** Numbers, sizes and dates as the user's language writes them. */
public final class Formats {

  private static final String[] UNITS = {"B", "KB", "MB", "GB", "TB"};

  private Formats() {}

  /** Size in decimal units, one decimal place: "4.1 GB" or "4,1 GB". */
  public static String bytes(long bytes, Locale locale) {
    double value = bytes;
    int unit = 0;
    while (value >= 1000 && unit < UNITS.length - 1) {
      value /= 1000;
      unit++;
    }
    NumberFormat number = NumberFormat.getNumberInstance(locale);
    number.setMaximumFractionDigits(unit == 0 ? 0 : 1);
    number.setMinimumFractionDigits(unit == 0 ? 0 : 1);
    return number.format(value) + " " + UNITS[unit];
  }

  public static String number(double value, int decimals, Locale locale) {
    NumberFormat number = NumberFormat.getNumberInstance(locale);
    number.setMaximumFractionDigits(decimals);
    number.setMinimumFractionDigits(0);
    return number.format(value);
  }

  public static String dateTime(Instant instant, Locale locale) {
    if (instant == null) {
      return "";
    }
    return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.SHORT, FormatStyle.MEDIUM)
        .withLocale(locale)
        .withZone(ZoneId.systemDefault())
        .format(instant);
  }
}
