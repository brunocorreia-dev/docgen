package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;

/** File names of the notes DocGen writes in the vault. */
class NoteFilesTest {

  @Test
  void theTitleIsTheFileNameWithoutWhatFileSystemsAndLinksRefuse() {
    assertThat(NoteFiles.name("Autenticação JWT")).isEqualTo("Autenticação JWT");
    assertThat(NoteFiles.name("a/b\\c:d*e?f\"g<h>i|j#k^l[m]n"))
        .isEqualTo("a b c d e f g h i j k l m n");
    assertThat(NoteFiles.name("Ends with dots...")).isEqualTo("Ends with dots");
    assertThat(NoteFiles.name("tab\there\u202E")).isEqualTo("tab here");
    assertThat(NoteFiles.name("x".repeat(300))).hasSize(NoteFiles.MAX_NAME_LENGTH);
  }

  @Test
  void aNameThatWouldBeEmptyHiddenOrAWindowsDeviceIsChanged() {
    assertThat(NoteFiles.name("///")).isEqualTo("Note");
    assertThat(NoteFiles.name(".hidden")).isEqualTo("Note hidden");
    assertThat(NoteFiles.name("CON")).isEqualTo("CON note");
    assertThat(NoteFiles.name("nul")).isEqualTo("nul note");
  }

  @Test
  void aTakenPathGetsANumber() {
    Set<String> taken = Set.of("DocGen/Global/Tabs.md", "DocGen/Global/Tabs (2).md");

    assertThat(NoteFiles.newPath("Global", "Tabs", taken::contains))
        .isEqualTo("DocGen/Global/Tabs (3).md");
    assertThat(NoteFiles.newPath("Projects/billing/Decisions", "Use JWT", taken::contains))
        .isEqualTo("DocGen/Projects/billing/Decisions/Use JWT.md");
  }

  @Test
  void theTitleOfTheUsersNoteIsItsFileName() {
    assertThat(NoteFiles.titleOf("Journal/2026/Daily note.md")).isEqualTo("Daily note");
    assertThat(NoteFiles.titleOf("DocGen/README.MD")).isEqualTo("README");
    assertThat(NoteFiles.titleOf("DocGen/.md")).isEqualTo("Untitled");
  }
}
