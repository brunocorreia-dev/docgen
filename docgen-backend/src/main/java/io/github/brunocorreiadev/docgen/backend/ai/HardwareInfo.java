package io.github.brunocorreiadev.docgen.backend.ai;

import java.util.List;
import java.util.OptionalLong;

/**
 * What the operating system reports about this machine (D-15). Values the system does not report
 * stay empty: the interface says "could not detect" instead of guessing.
 *
 * @param freeDiskBytes free space where DocGen keeps its data, as a hint for model downloads
 */
public record HardwareInfo(
    String processor,
    int physicalCores,
    int logicalCores,
    long totalMemoryBytes,
    long availableMemoryBytes,
    List<Gpu> gpus,
    OptionalLong freeDiskBytes) {

  public HardwareInfo {
    gpus = List.copyOf(gpus);
  }

  /**
   * A graphics adapter.
   *
   * @param vramBytes memory as reported by the system, best effort: integrated and unified-memory
   *     GPUs often report none or a shared amount
   */
  public record Gpu(String name, String vendor, OptionalLong vramBytes) {}
}
