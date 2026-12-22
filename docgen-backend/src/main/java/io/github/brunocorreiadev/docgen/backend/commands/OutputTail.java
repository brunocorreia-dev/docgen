package io.github.brunocorreiadev.docgen.backend.commands;

import java.nio.charset.StandardCharsets;

/**
 * Keeps the last bytes of an output of any size in a fixed amount of memory. The end is what says
 * why a build failed.
 */
final class OutputTail {

  private final byte[] ring;
  private long total;

  OutputTail(int capacity) {
    ring = new byte[capacity];
  }

  synchronized void add(byte[] bytes, int length) {
    int from = Math.max(0, length - ring.length);
    total += from;
    for (int i = from; i < length; i++) {
      ring[(int) (total % ring.length)] = bytes[i];
      total++;
    }
  }

  synchronized boolean cut() {
    return total > ring.length;
  }

  /** The text kept. After a cut it starts at a whole line: half of one could hide a secret. */
  synchronized String text() {
    int size = (int) Math.min(total, ring.length);
    byte[] bytes = new byte[size];
    long start = total - size;
    for (int i = 0; i < size; i++) {
      bytes[i] = ring[(int) ((start + i) % ring.length)];
    }
    String text = new String(bytes, StandardCharsets.UTF_8);
    if (!cut()) {
      return text;
    }
    int line = text.indexOf('\n');
    return line < 0 ? "" : text.substring(line + 1);
  }
}
