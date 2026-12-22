package io.github.brunocorreiadev.docgen.backend.commands;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * A small program for the command tests to run, the same on every system: the first argument says
 * what it does.
 */
public final class CommandFixture {

  private CommandFixture() {}

  /** The command line that runs this class with {@code arguments}. */
  public static List<String> line(String... arguments) {
    boolean windows = System.getProperty("os.name").startsWith("Windows");
    List<String> line = new ArrayList<>();
    line.add(
        Path.of(System.getProperty("java.home"), "bin", windows ? "java.exe" : "java").toString());
    line.addAll(List.of("-XX:TieredStopAtLevel=1", "-Xshare:auto", "-cp"));
    line.add(Path.of("target", "test-classes").toAbsolutePath().toString());
    line.add(CommandFixture.class.getName());
    line.addAll(List.of(arguments));
    return line;
  }

  public static void main(String[] args) throws Exception {
    switch (args[0]) {
      case "print" -> {
        for (int i = 1; i < args.length; i++) {
          System.out.println(args[i]);
        }
        System.out.println("in " + Path.of("").toAbsolutePath());
      }
      case "env" -> System.getenv().keySet().stream().sorted().forEach(System.out::println);
      case "exit" -> {
        System.err.println("to the error output");
        System.exit(Integer.parseInt(args[1]));
      }
      case "flood" -> {
        for (int i = 0; i < 20_000; i++) {
          System.out.println("line " + i);
        }
      }
      case "ask" -> System.out.println("read " + System.in.read());
      case "exists" -> System.exit(Files.exists(Path.of(args[1])) ? 0 : 1);
      case "sleep" -> Thread.sleep(60_000);
      case "write" -> Files.writeString(Path.of(args[1]), args[2]);
      // Starts a child that sleeps, leaves its process id in a file, and sleeps too.
      case "family" -> {
        Process child = new ProcessBuilder(line("sleep")).start();
        Files.writeString(Path.of(args[1]), Long.toString(child.pid()));
        Thread.sleep(60_000);
      }
      // Leaves a child behind that holds the output open.
      case "orphan" -> {
        new ProcessBuilder(line("sleep")).inheritIO().start();
        System.out.println("done");
      }
      default -> throw new IOException("unknown: " + args[0]);
    }
  }
}
