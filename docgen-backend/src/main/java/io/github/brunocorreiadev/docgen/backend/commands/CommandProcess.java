package io.github.brunocorreiadev.docgen.backend.commands;

import io.github.brunocorreiadev.docgen.backend.commands.CommandResult.Outcome;
import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.logging.SensitiveDataMasker;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskText;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One run of a declared command (ADR 0015). Besides the engine manager, this is the only class that
 * starts a process ({@code NoProcessExecutionTest}), and it takes the line only as a list: no shell
 * splits or expands it.
 *
 * <p>This is not a sandbox. The command runs with the user's privileges, as if typed in a terminal;
 * what protects the user is that they declared it and approved it.
 */
public final class CommandProcess {

  static final int MAX_OUTPUT_BYTES = 64 * 1024;

  /** Given to the process and its children to end by themselves before they are killed. */
  private static final Duration GRACE = Duration.ofSeconds(3);

  private static final Logger log = LoggerFactory.getLogger(CommandProcess.class);

  private final Path directory;
  private final List<String> line;
  private final Duration timeout;

  // Guarded by this: a stop may arrive before the process starts, or at any time after.
  private Process process;
  private boolean stopped;

  /**
   * @param directory the project's repository, where the command runs
   */
  public CommandProcess(Path directory, List<String> line, Duration timeout) {
    this.directory = directory;
    this.line = List.copyOf(line);
    this.timeout = timeout;
  }

  /** Runs the command and waits for its end, its timeout or {@link #stop}. */
  public CommandResult run() {
    long started = System.nanoTime();
    OutputTail tail = new OutputTail(MAX_OUTPUT_BYTES);
    Process running;
    try {
      synchronized (this) {
        if (stopped) {
          return result(Outcome.STOPPED, null, tail, started);
        }
        running = start();
        process = running;
      }
    } catch (IOException e) {
      log.info("Command could not be started: {}", e.getMessage());
      return new CommandResult(
          Outcome.NOT_STARTED,
          null,
          clean("Could not start " + line.getFirst() + ": " + e.getMessage()),
          false,
          since(started));
    }
    Thread reader = read(running, tail);
    boolean ended = await(running, timeout);
    if (!ended) {
      end(running);
    }
    finish(running, reader);
    boolean wasStopped;
    synchronized (this) {
      wasStopped = stopped;
    }
    if (wasStopped) {
      return result(Outcome.STOPPED, null, tail, started);
    }
    return ended
        ? result(Outcome.EXITED, running.exitValue(), tail, started)
        : result(Outcome.TIMED_OUT, null, tail, started);
  }

  /** Ends the command and everything it started. Returns at once; {@link #run} returns after. */
  public void stop() {
    Process running;
    synchronized (this) {
      stopped = true;
      running = process;
    }
    if (running != null && running.isAlive()) {
      Thread.ofPlatform().daemon().name("command-stop").start(() -> end(running));
    }
  }

  private Process start() throws IOException {
    List<String> command = new ArrayList<>(line);
    command.set(0, program());
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.directory(directory.toFile());
    builder.redirectErrorStream(true);
    builder.environment().keySet().removeIf(name -> !CommandEnvironment.isAllowed(name));
    Process started = builder.start();
    // Nobody will answer a question the command asks: end of input makes it give up.
    started.getOutputStream().close();
    return started;
  }

  /**
   * A program with a folder in its name, such as {@code ./mvnw}, is one of the project: made
   * absolute, because Windows would look for it from DocGen's own folder. A bare name is found in
   * the {@code PATH}. Windows also runs {@code bin/java} when only {@code java.exe} is there, so
   * the check does not refuse it.
   */
  private String program() throws IOException {
    String program = line.getFirst();
    if (program.indexOf('/') < 0 && program.indexOf('\\') < 0) {
      return program;
    }
    Path file = directory.resolve(program).normalize();
    if (!Files.isRegularFile(file) && OperatingSystem.current() == OperatingSystem.WINDOWS) {
      file = file.resolveSibling(file.getFileName() + ".exe");
    }
    if (!Files.isRegularFile(file)) {
      throw new IOException("no such file");
    }
    return file.toString();
  }

  private static Thread read(Process running, OutputTail tail) {
    return Thread.ofPlatform()
        .daemon()
        .name("command-output")
        .start(() -> {
          try (InputStream out = running.getInputStream()) {
            byte[] buffer = new byte[8192];
            int length;
            while ((length = out.read(buffer)) >= 0) {
              tail.add(buffer, length);
            }
          } catch (IOException e) {
            // The process is gone, or its output was closed below.
          }
        });
  }

  private static boolean await(Process running, Duration limit) {
    try {
      return running.waitFor(limit.toMillis(), TimeUnit.MILLISECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /** Waits for the last output. A child left in the background may hold it open for ever. */
  private static void finish(Process running, Thread reader) {
    try {
      if (!reader.join(GRACE)) {
        running.getInputStream().close();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (IOException e) {
      log.debug("Could not close the output of a command", e);
    }
  }

  /** Asks the whole tree to end, then kills what is left after the grace period. */
  private static void end(Process running) {
    // Listed first: once the parent is gone, its children no longer lead back to it.
    List<ProcessHandle> tree =
        Stream.concat(running.descendants(), Stream.of(running.toHandle())).toList();
    tree.forEach(ProcessHandle::destroy);
    long deadline = System.nanoTime() + GRACE.toNanos();
    for (ProcessHandle handle : tree) {
      long left = Math.max(0, deadline - System.nanoTime());
      try {
        handle.onExit().get(left, TimeUnit.NANOSECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
        // Killed below.
      }
    }
    Stream.concat(running.descendants(), tree.stream())
        .filter(ProcessHandle::isAlive)
        .forEach(ProcessHandle::destroyForcibly);
  }

  private static CommandResult result(
      Outcome outcome, Integer exitCode, OutputTail tail, long started) {
    return new CommandResult(outcome, exitCode, clean(tail.text()), tail.cut(), since(started));
  }

  /** The output goes to the database, the screen and the model: no secrets, no escape codes. */
  private static String clean(String output) {
    String masked = SensitiveDataMasker.mask(SecretRedactor.redact(output).text());
    return TaskText.clean(
        masked.replaceAll("\u001B\\[[0-9;?]*[ -/]*[@-~]", ""), 2 * MAX_OUTPUT_BYTES);
  }

  private static Duration since(long started) {
    return Duration.ofNanos(System.nanoTime() - started);
  }
}
