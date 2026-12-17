package io.github.brunocorreiadev.docgen.backend.metrics;

import io.github.brunocorreiadev.docgen.backend.ai.HardwareInfo;
import io.github.brunocorreiadev.docgen.backend.ai.OllamaStatus;
import io.github.brunocorreiadev.docgen.backend.platform.OperatingSystem;
import java.util.Locale;
import java.util.Objects;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Strictly anonymized diagnostic report built only on explicit user request (P2/P6/P7).
 *
 * <p>Hardware values are rounded to coarse buckets (whole GiB) and no paths, usernames, project
 * names, prompts or repository contents can appear in any field.
 */
public record DiagnosticExport(
    int schemaVersion, String appVersion, Environment environment, UsabilitySnapshot snapshot) {

  public static final int SCHEMA_VERSION = 1;
  private static final long GIB = 1024L * 1024L * 1024L;

  private static final JsonMapper JSON =
      JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

  public record Environment(
      String os,
      String arch,
      Integer physicalCores,
      Integer ramGib,
      Integer maxGpuVramGib,
      String ollamaState,
      String ollamaVersion) {}

  public static DiagnosticExport of(
      String appVersion, HardwareInfo hardware, OllamaStatus ollama, UsabilitySnapshot snapshot) {
    Objects.requireNonNull(snapshot, "snapshot");
    Environment env =
        new Environment(
            OperatingSystem.current().name().toLowerCase(Locale.ROOT),
            Objects.toString(System.getProperty("os.arch"), "unknown"),
            hardware == null ? null : hardware.physicalCores(),
            hardware == null ? null : toGib(hardware.totalMemoryBytes()),
            maxVramGib(hardware),
            ollama == null || ollama.state() == null ? "UNKNOWN" : ollama.state().name(),
            ollama == null ? null : ollama.version());
    return new DiagnosticExport(
        SCHEMA_VERSION,
        appVersion == null || appVersion.isBlank() ? "dev" : appVersion.strip(),
        env,
        snapshot);
  }

  public String toJson() {
    return JSON.writeValueAsString(this);
  }

  private static Integer toGib(long bytes) {
    return bytes <= 0 ? null : (int) Math.max(1L, Math.round((double) bytes / GIB));
  }

  private static Integer maxVramGib(HardwareInfo hardware) {
    if (hardware == null || hardware.gpus() == null) {
      return null;
    }
    long maxBytes = 0;
    for (HardwareInfo.Gpu gpu : hardware.gpus()) {
      if (gpu.vramBytes().isPresent()) {
        maxBytes = Math.max(maxBytes, gpu.vramBytes().getAsLong());
      }
    }
    return maxBytes > 0 ? toGib(maxBytes) : null;
  }
}
