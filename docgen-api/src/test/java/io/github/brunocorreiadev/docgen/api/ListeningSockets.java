package io.github.brunocorreiadev.docgen.api;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Listening TCP sockets of this JVM, read from Linux's {@code /proc} (tests only).
 *
 * <p>Asserting on the kernel's view, not on Spring's beans, proves what a port scan would see.
 */
final class ListeningSockets {

  private ListeningSockets() {}

  /**
   * Socket inode → local address as the kernel prints it: {@code 0100007F:1C8F} is 127.0.0.1:7311
   * (IPv4 bytes in host order, port in hex).
   */
  static Map<String, String> ofThisProcess() throws IOException {
    Set<String> ownSockets = new HashSet<>();
    try (Stream<Path> fds = Files.list(Path.of("/proc/self/fd"))) {
      for (Path fd : fds.toList()) {
        try {
          String target = Files.readSymbolicLink(fd).toString();
          if (target.startsWith("socket:[")) {
            ownSockets.add(target.substring(8, target.length() - 1));
          }
        } catch (IOException fdClosedMeanwhile) {
          // ignore
        }
      }
    }
    Map<String, String> listening = new HashMap<>();
    for (String table : List.of("/proc/net/tcp", "/proc/net/tcp6")) {
      Path path = Path.of(table);
      if (!Files.exists(path)) {
        continue;
      }
      List<String> lines = Files.readAllLines(path);
      for (String line : lines.subList(1, lines.size())) {
        String[] cols = line.trim().split("\\s+");
        // Column 3 is the state (0A = LISTEN), column 9 the inode, column 1 the local address.
        if (cols.length > 9 && "0A".equals(cols[3]) && ownSockets.contains(cols[9])) {
          listening.put(cols[9], cols[1]);
        }
      }
    }
    return listening;
  }

  /** Sockets that are listening now and were not in {@code before}. */
  static Map<String, String> openedSince(Map<String, String> before) throws IOException {
    Map<String, String> now = new HashMap<>(ofThisProcess());
    now.keySet().removeAll(before.keySet());
    return now;
  }
}
