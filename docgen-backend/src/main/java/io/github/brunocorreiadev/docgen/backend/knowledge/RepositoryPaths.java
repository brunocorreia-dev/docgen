package io.github.brunocorreiadev.docgen.backend.knowledge;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Paths inside a repository, {@code /}-separated and relative to its root ({@code ""}). Only text:
 * nothing here touches the disk, so a manifest that names {@code ../../etc} finds nothing.
 */
final class RepositoryPaths {

  private RepositoryPaths() {}

  /** The directory of a file or directory, {@code ""} at the root. */
  static String parent(String path) {
    int slash = path.lastIndexOf('/');
    return slash < 0 ? "" : path.substring(0, slash);
  }

  static String name(String path) {
    return path.substring(path.lastIndexOf('/') + 1);
  }

  static String join(String directory, String name) {
    return directory.isEmpty() ? name : directory + "/" + name;
  }

  /**
   * {@code relative} seen from {@code directory}, without {@code .} and {@code ..}; null when it
   * leaves the repository.
   */
  static String resolve(String directory, String relative) {
    String path = relative.strip().replace('\\', '/');
    if (path.startsWith("/")) {
      return null;
    }
    Deque<String> segments = new ArrayDeque<>();
    if (!directory.isEmpty()) {
      segments.addAll(List.of(directory.split("/")));
    }
    for (String segment : path.split("/")) {
      if (segment.isEmpty() || segment.equals(".")) {
        continue;
      }
      if (!segment.equals("..")) {
        segments.addLast(segment);
      } else if (segments.pollLast() == null) {
        return null;
      }
    }
    return String.join("/", segments);
  }

  /**
   * Whether a path matches a workspace glob: {@code *} and {@code ?} inside a segment, {@code **}
   * for any number of segments. The pattern comes from the repository, so the match goes back only
   * to the last star, which keeps it proportional to pattern times path whatever the pattern is.
   */
  static boolean matches(String glob, String path) {
    String[] pattern = glob.split("/");
    String[] segments = path.isEmpty() ? new String[0] : path.split("/");
    int p = 0;
    int s = 0;
    int star = -1;
    int retry = 0;
    while (s < segments.length) {
      if (p < pattern.length && pattern[p].equals("**")) {
        star = p++;
        retry = s;
      } else if (p < pattern.length && segmentMatches(pattern[p], segments[s])) {
        p++;
        s++;
      } else if (star >= 0) {
        p = star + 1;
        s = ++retry;
      } else {
        return false;
      }
    }
    while (p < pattern.length && pattern[p].equals("**")) {
      p++;
    }
    return p == pattern.length;
  }

  private static boolean segmentMatches(String pattern, String text) {
    int p = 0;
    int t = 0;
    int star = -1;
    int retry = 0;
    while (t < text.length()) {
      if (p < pattern.length() && pattern.charAt(p) == '*') {
        star = p++;
        retry = t;
      } else if (p < pattern.length()
          && (pattern.charAt(p) == '?' || pattern.charAt(p) == text.charAt(t))) {
        p++;
        t++;
      } else if (star >= 0) {
        p = star + 1;
        t = ++retry;
      } else {
        return false;
      }
    }
    while (p < pattern.length() && pattern.charAt(p) == '*') {
      p++;
    }
    return p == pattern.length();
  }
}
