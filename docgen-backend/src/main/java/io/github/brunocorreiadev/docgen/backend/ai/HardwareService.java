package io.github.brunocorreiadev.docgen.backend.ai;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import io.github.brunocorreiadev.docgen.backend.platform.DataDirectory;
import java.io.IOException;
import java.nio.file.Files;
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
        freeDisk());
  }

  private OptionalLong freeDisk() {
    try {
      return OptionalLong.of(Files.getFileStore(dataDirectory.root()).getUsableSpace());
    } catch (IOException | RuntimeException e) {
      return OptionalLong.empty();
    }
  }
}
