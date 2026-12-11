package io.github.brunocorreiadev.docgen.backend.ai;

/**
 * Rough estimate of whether a model fits this machine, from its size on disk. Ollama needs about
 * the model's size plus room for the context; the margin here is a heuristic, shown as such.
 */
public enum ModelFit {
  /** Fits in the memory a GPU reports. */
  GPU,
  /** Fits in the memory available now. */
  MEMORY,
  /** Fits in total memory, but other programs would have to free some. */
  TIGHT,
  /** Larger than the machine's memory. */
  TOO_LARGE;

  /** Model size plus a fifth for the context and runtime, plus 512 MiB. */
  static long estimatedNeed(long modelSizeBytes) {
    return modelSizeBytes + modelSizeBytes / 5 + 512L * 1024 * 1024;
  }

  public static ModelFit of(long modelSizeBytes, HardwareInfo hardware) {
    long need = estimatedNeed(modelSizeBytes);
    boolean gpu =
        hardware.gpus().stream()
            .anyMatch(card -> card.vramBytes().isPresent() && card.vramBytes().getAsLong() >= need);
    if (gpu) {
      return GPU;
    }
    if (hardware.availableMemoryBytes() >= need) {
      return MEMORY;
    }
    if (hardware.totalMemoryBytes() >= need) {
      return TIGHT;
    }
    return TOO_LARGE;
  }
}
