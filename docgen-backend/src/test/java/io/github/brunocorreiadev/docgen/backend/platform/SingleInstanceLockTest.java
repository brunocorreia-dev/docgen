package io.github.brunocorreiadev.docgen.backend.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

class SingleInstanceLockTest {

  @TempDir Path temp;

  @Test
  void secondAcquireInSameJvmFailsUntilFirstIsReleased() throws IOException {
    Path lockFile = temp.resolve("docgen.lock");

    try (SingleInstanceLock first = SingleInstanceLock.tryAcquire(lockFile).orElseThrow()) {
      assertThat(first.isHeld()).isTrue();
      assertThat(SingleInstanceLock.tryAcquire(lockFile)).isEmpty();
    }

    Optional<SingleInstanceLock> again = SingleInstanceLock.tryAcquire(lockFile);
    assertThat(again).isPresent();
    again.get().close();
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void refusesALockFileThatIsASymbolicLink() throws IOException {
    Path victim = temp.resolve("elsewhere.txt");
    Path link = Files.createSymbolicLink(temp.resolve("docgen.lock"), victim);

    assertThatThrownBy(() -> SingleInstanceLock.tryAcquire(link)).isInstanceOf(IOException.class);
    assertThat(victim).as("the link target must not be created").doesNotExist();
  }

  @Test
  void lockHeldByAnotherProcessBlocksThisOneUntilThatProcessReleasesIt() throws Exception {
    Path lockFile = temp.resolve("docgen.lock");
    Process holder = startHolderProcess(lockFile);
    try {
      BufferedReader output =
          new BufferedReader(
              new InputStreamReader(holder.getInputStream(), StandardCharsets.UTF_8));
      assertThat(output.readLine()).isEqualTo(LockHolderMain.READY);

      assertThat(SingleInstanceLock.tryAcquire(lockFile)).isEmpty();

      holder.getOutputStream().close(); // EOF tells the holder to release and exit
      assertThat(holder.waitFor(30, TimeUnit.SECONDS)).isTrue();
      assertThat(holder.exitValue()).isZero();

      try (SingleInstanceLock lock = SingleInstanceLock.tryAcquire(lockFile).orElseThrow()) {
        assertThat(lock.isHeld()).isTrue();
      }
    } finally {
      holder.destroyForcibly();
    }
  }

  private static Process startHolderProcess(Path lockFile) throws IOException {
    Path java = Path.of(System.getProperty("java.home"), "bin", "java");
    return new ProcessBuilder(
            List.of(
                java.toString(),
                "-cp",
                System.getProperty("java.class.path"),
                LockHolderMain.class.getName(),
                lockFile.toString()))
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  /** Child process: holds the lock until its stdin is closed. */
  public static final class LockHolderMain {
    static final String READY = "LOCKED";

    public static void main(String[] args) throws IOException {
      try (SingleInstanceLock lock =
          SingleInstanceLock.tryAcquire(Path.of(args[0])).orElseThrow()) {
        System.out.println(READY);
        System.out.flush();
        while (System.in.read() != -1) {
          // wait for EOF
        }
      }
    }
  }
}
