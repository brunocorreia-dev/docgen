package io.github.brunocorreiadev.docgen.cli;

import java.lang.reflect.Constructor;
import java.util.Objects;
import picocli.CommandLine;
import picocli.CommandLine.IFactory;

/**
 * Creates commands for Picocli and hands each the invocation's {@link CliContext} (D-28: Picocli
 * core with a small factory instead of the Spring starter).
 *
 * <p>A command class with a constructor taking {@code CliContext} gets the context; {@link
 * GlobalOptions} is always the context's single instance, so options typed anywhere on the command
 * line land in one place. Everything else falls back to Picocli's default factory.
 */
final class CliFactory implements IFactory {

  private final CliContext context;
  private final IFactory fallback = CommandLine.defaultFactory();

  CliFactory(CliContext context) {
    this.context = Objects.requireNonNull(context, "context");
  }

  @Override
  public <K> K create(Class<K> type) throws Exception {
    if (type == GlobalOptions.class) {
      return type.cast(context.options());
    }
    try {
      Constructor<K> constructor = type.getDeclaredConstructor(CliContext.class);
      constructor.setAccessible(true);
      return constructor.newInstance(context);
    } catch (NoSuchMethodException noContextConstructor) {
      return fallback.create(type);
    }
  }
}
