package io.github.brunocorreiadev.docgen.backend.tasks;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Task settings ({@code docgen.tasks.*}).
 *
 * @param maxCorrections corrections (back to {@code EXECUTING} after validation or review) a task
 *     may go through; the next one fails it with {@code ITERATION_LIMIT}
 */
@ConfigurationProperties("docgen.tasks")
public record TaskProperties(@DefaultValue("3") int maxCorrections) {

  public TaskProperties {
    if (maxCorrections < 0 || maxCorrections > 20) {
      throw new IllegalArgumentException("docgen.tasks.max-corrections must be between 0 and 20");
    }
  }
}
