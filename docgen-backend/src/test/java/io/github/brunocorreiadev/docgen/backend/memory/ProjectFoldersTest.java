package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProjectFoldersTest {

  @Test
  void aSlugIsAsciiLowerCaseWordsJoinedByHyphens() {
    assertThat(ProjectFolders.slug("Integração Contábil")).isEqualTo("integracao-contabil");
    assertThat(ProjectFolders.slug("  DocGen v2.0 (beta) ")).isEqualTo("docgen-v2-0-beta");
    assertThat(ProjectFolders.slug("../../etc")).isEqualTo("etc");
  }

  @Test
  void aNameWithoutLettersOrDigitsStillGetsAFolder() {
    assertThat(ProjectFolders.slug("???")).isEqualTo("project");
    assertThat(ProjectFolders.slug("日本語")).isEqualTo("project");
  }

  @Test
  void aLongNameIsCutWithoutATrailingHyphen() {
    String slug = ProjectFolders.slug("a".repeat(59) + " bcd");

    assertThat(slug).isEqualTo("a".repeat(59)).hasSizeLessThanOrEqualTo(60);
  }

  @Test
  void aNameWindowsReservesForADeviceGetsASuffix() {
    assertThat(ProjectFolders.slug("CON")).isEqualTo("con-project");
    assertThat(ProjectFolders.slug("com1")).isEqualTo("com1-project");
    assertThat(ProjectFolders.slug("console")).isEqualTo("console");
  }
}
