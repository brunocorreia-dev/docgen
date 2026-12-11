package io.github.brunocorreiadev.docgen.backend.ai;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Hardware read with OSHI (D-15) and the rough fit of a model. */
class HardwareTest {

  private static final long GIB = 1024L * 1024 * 1024;

  @TempDir Path temp;

  @Test
  void readsThisMachine() throws IOException {
    try (BackendContext backend = BackendContext.start(temp.resolve("data"))) {
      HardwareInfo hardware = backend.bean(HardwareService.class).read();

      assertThat(hardware.logicalCores()).isPositive();
      assertThat(hardware.totalMemoryBytes()).isPositive();
      assertThat(hardware.availableMemoryBytes()).isBetween(0L, hardware.totalMemoryBytes());
      assertThat(hardware.freeDiskBytes()).isPresent();
      assertThat(hardware.gpus()).allSatisfy(gpu -> assertThat(gpu.vramBytes()).isNotNull());
    }
  }

  private static HardwareInfo machine(long totalGib, long availableGib, OptionalLong vram) {
    return new HardwareInfo(
        "cpu",
        4,
        8,
        totalGib * GIB,
        availableGib * GIB,
        List.of(new HardwareInfo.Gpu("gpu", "vendor", vram)),
        OptionalLong.empty());
  }

  @Test
  void fitComparesTheEstimatedNeedWithGpuAndMemory() {
    long model = 4 * GIB; // needs about 5.3 GiB
    assertThat(ModelFit.of(model, machine(16, 12, OptionalLong.of(8 * GIB))))
        .isEqualTo(ModelFit.GPU);
    assertThat(ModelFit.of(model, machine(16, 12, OptionalLong.of(4 * GIB))))
        .isEqualTo(ModelFit.MEMORY);
    assertThat(ModelFit.of(model, machine(16, 12, OptionalLong.empty())))
        .isEqualTo(ModelFit.MEMORY);
    assertThat(ModelFit.of(model, machine(8, 3, OptionalLong.empty()))).isEqualTo(ModelFit.TIGHT);
    assertThat(ModelFit.of(model, machine(4, 3, OptionalLong.empty())))
        .isEqualTo(ModelFit.TOO_LARGE);
  }
}
