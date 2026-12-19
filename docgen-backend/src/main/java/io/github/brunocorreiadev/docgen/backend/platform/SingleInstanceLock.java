package io.github.brunocorreiadev.docgen.backend.platform;

import io.github.brunocorreiadev.docgen.backend.concurrency.ThreadGuard;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Optional;

/**
 * Exclusive lock that keeps a second DocGen instance from using the same data directory.
 *
 * <p>The embedded H2 database in file mode does not support two processes (ADR 0003). The lock is
 * held by the operating system and is released automatically if the process dies. The lock file
 * itself is never deleted, to avoid races between instances.
 */
public final class SingleInstanceLock implements AutoCloseable {

  private final FileChannel channel;
  private final FileLock lock;

  private SingleInstanceLock(FileChannel channel, FileLock lock) {
    this.channel = channel;
    this.lock = lock;
  }

  /**
   * Tries to acquire the lock without waiting.
   *
   * @return the lock, or empty if another instance (or another holder in this JVM) has it
   */
  public static Optional<SingleInstanceLock> tryAcquire(Path lockFile) throws IOException {
    ThreadGuard.requireNotUiThread("acquire instance lock");
    FileChannel channel =
        FileChannel.open(
            lockFile,
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE,
            // A planted link must not make DocGen open (and create) a file elsewhere.
            LinkOption.NOFOLLOW_LINKS);
    try {
      FileLock lock = channel.tryLock();
      if (lock == null) {
        channel.close();
        return Optional.empty();
      }
      return Optional.of(new SingleInstanceLock(channel, lock));
    } catch (OverlappingFileLockException alreadyHeldInThisJvm) {
      channel.close();
      return Optional.empty();
    } catch (IOException | RuntimeException e) {
      channel.close();
      throw e;
    }
  }

  public boolean isHeld() {
    return lock.isValid();
  }

  @Override
  public void close() throws IOException {
    try {
      if (lock.isValid()) {
        lock.release();
      }
    } finally {
      channel.close();
    }
  }
}
