package io.github.brunocorreiadev.docgen.cli;

import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.Shell32Util;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinNT.HANDLE;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.win32.StdCallLibrary;
import java.util.List;
import java.util.Optional;

/** The command lines of processes on Windows, which Java does not give there. */
final class WindowsProcesses {

  /** {@code ProcessCommandLineInformation}, since Windows 8.1. */
  private static final int COMMAND_LINE = 60;

  /** A command line has at most 32,767 characters; the structure before them has 16 bytes. */
  private static final int MOST_BYTES = 2 * 32_768 + 16;

  /** The function that Task Manager uses; Windows offers no other to read a command line. */
  private interface NtDll extends StdCallLibrary {
    NtDll INSTANCE = Native.load("ntdll", NtDll.class);

    int NtQueryInformationProcess(
        HANDLE process, int information, Pointer buffer, int size, IntByReference needed);
  }

  /** Empty when the process is gone or belongs to somebody else. */
  Optional<String> commandLine(long pid) {
    HANDLE process =
        Kernel32.INSTANCE.OpenProcess(
            WinNT.PROCESS_QUERY_LIMITED_INFORMATION, false, Math.toIntExact(pid));
    if (process == null) {
      return Optional.empty();
    }
    try (Memory buffer = new Memory(MOST_BYTES)) {
      int status =
          NtDll.INSTANCE.NtQueryInformationProcess(
              process, COMMAND_LINE, buffer, MOST_BYTES, new IntByReference());
      if (status != 0) {
        return Optional.empty();
      }
      // A UNICODE_STRING: its length in bytes, and the address of its characters.
      int bytes = Short.toUnsignedInt(buffer.getShort(0));
      Pointer characters = buffer.getPointer(Native.POINTER_SIZE);
      return characters == null || bytes == 0
          ? Optional.empty()
          : Optional.of(new String(characters.getCharArray(0, bytes / Character.BYTES)));
    } finally {
      Kernel32.INSTANCE.CloseHandle(process);
    }
  }

  /** Splits a command line as the launcher does; the first part is the program. */
  List<String> split(String commandLine) {
    return List.of(Shell32Util.CommandLineToArgv(commandLine));
  }
}
