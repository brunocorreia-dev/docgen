package io.github.brunocorreiadev.docgen.backend.ai;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.OptionalLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import oshi.SystemInfo;
import oshi.hardware.CentralProcessor;
import oshi.hardware.GlobalMemory;
import oshi.hardware.HardwareAbstractionLayer;

/** Reads the machine's processor, memory, GPUs and free disk with OSHI (D-15). */
@Service
public class HardwareService {

  private static final Logger log = LoggerFactory.getLogger(HardwareService.class);

  private final DataDirectory dataDirectory;

  HardwareService(DataDirectory dataDirectory) {
    this.dataDirectory = dataDirectory;
  }

  /** Asks the system again; some reads take a moment, so never on the UI thread. */
  public HardwareInfo read() {
    return read(dataDirectory.root());
  }

  /**
   * The same reading without a started Core, for a diagnosis that must also work when the Core does
   * not start.
   *
   * @param folder an existing folder; the free space reported is that of its disk
   */
  public static HardwareInfo read(Path folder) {
    ThreadGuard.requireNotUiThread("read hardware");
    HardwareAbstractionLayer hardware = new SystemInfo().getHardware();
    CentralProcessor processor = hardware.getProcessor();
    GlobalMemory memory = hardware.getMemory();
    List<HardwareInfo.Gpu> gpus = List.of();
    try {
      gpus =
          hardware.getGraphicsCards().stream()
              .map(card ->
                  new HardwareInfo.Gpu(
                      card.getName(),
                      card.getVendor(),
                      card.getVRam() > 0 ? OptionalLong.of(card.getVRam()) : OptionalLong.empty()))
              .toList();
    } catch (RuntimeException e) {
      log.info("Graphics cards could not be read: {}", e.getClass().getSimpleName());
    }
    return new HardwareInfo(
        processor.getProcessorIdentifier().getName().strip(),
        processor.getPhysicalProcessorCount(),
        processor.getLogicalProcessorCount(),
        memory.getTotal(),
        memory.getAvailable(),
        gpus,
        freeDisk(folder));
  }

  private static OptionalLong freeDisk(Path folder) {
    try {
      return OptionalLong.of(Files.getFileStore(folder).getUsableSpace());
    } catch (IOException | RuntimeException e) {
      return OptionalLong.empty();
    }
  }
}
