package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The restricted frontmatter reader and writer (D-45 item 3). */
class FrontmatterTest {

  private static final UUID ID = UUID.fromString("0b6e1c52-58f4-4d3f-9a43-0f4ab9a2b7f1");
  private static final UUID PROJECT = UUID.fromString("5a0d4b6e-2f5c-4b1e-8e0a-1c9d6f3e2a10");
  private static final UUID TASK = UUID.fromString("7c1e2d3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f");
  private static final Instant CREATED = Instant.parse("2026-12-01T10:15:30Z");
  private static final Instant UPDATED = Instant.parse("2026-12-02T08:00:00.123456Z");

  private static NoteDocument document(NoteOrigin origin, UUID task, String title, String body) {
    return new NoteDocument(
        ID,
        new NoteContent(MemoryCategory.DECISION, PROJECT, title, body),
        "billing",
        origin,
        task,
        CREATED,
        UPDATED);
  }

  @Test
  void aRenderedNoteReadsBackAsTheSameManagedNote() {
    String body = "Stateless tokens.\n\n## Why\n- no session store";
    String text =
        Frontmatter.render(
            document(NoteOrigin.TASK, TASK, "Use \"JWT\" \\ now", body),
            NoteText.bodyHash(body),
            List.of());

    Frontmatter parsed = Frontmatter.parse(text);
    Frontmatter.Managed managed = parsed.managed();

    assertThat(text).startsWith("---\ndocgen_id: " + ID + "\n").contains("\n---\n" + body);
    assertThat(parsed.body()).isEqualTo(body);
    assertThat(managed)
        .isEqualTo(
            new Frontmatter.Managed(
                ID,
                "Use \"JWT\" \\ now",
                MemoryCategory.DECISION,
                PROJECT,
                NoteOrigin.TASK,
                TASK,
                CREATED,
                UPDATED,
                NoteText.bodyHash(body)));
  }

  @Test
  void theUsersPropertiesSurviveARewriteAndDocGensOwnKeysAreReplaced() {
    String original =
        "---\n"
            + "tags:\n"
            + "  - auth\n"
            + "  - security\n"
            + "docgen_id: "
            + ID
            + "\n"
            + "title: Old title\n"
            + "aliases: [JWT]\n"
            + "docgen_hash:\n"
            + "  - not a scalar any more\n"
            + "cssclasses: wide\n"
            + "\n"
            + "---\n"
            + "body";

    List<String> preserved = Frontmatter.parse(original).preservedLines();
    String rewritten =
        Frontmatter.render(
            document(NoteOrigin.USER, null, "New", "body"), "a".repeat(64), preserved);

    assertThat(preserved)
        .containsExactly("tags:", "  - auth", "  - security", "aliases: [JWT]", "cssclasses: wide");
    assertThat(rewritten)
        .contains("title: \"New\"\n")
        .doesNotContain("Old title")
        .doesNotContain("not a scalar")
        .contains("docgen_managed: true\ntags:\n  - auth\n  - security\naliases: [JWT]\n");
    assertThat(Frontmatter.parse(rewritten).managed().title()).isEqualTo("New");
  }

  @Test
  void aFileWithoutACompleteValidFrontmatterIsTheUsersNote() {
    String valid =
        Frontmatter.render(
            document(NoteOrigin.USER, null, "T", "b"), NoteText.bodyHash("b"), List.of());

    assertThat(Frontmatter.parse("# Just a note\ntext").managed()).isNull();
    assertThat(Frontmatter.parse("# Just a note\ntext").body()).isEqualTo("# Just a note\ntext");
    assertThat(Frontmatter.parse("---\ntitle: open block\nbody").managed()).isNull();
    assertThat(Frontmatter.parse("---\ntitle: open block\nbody").body())
        .isEqualTo("---\ntitle: open block\nbody");
    assertThat(
            Frontmatter.parse(valid.replace("docgen_managed: true", "docgen_managed: false"))
                .managed())
        .isNull();
    assertThat(Frontmatter.parse(valid.replace("category: DECISION", "category: WISH")).managed())
        .isNull();
    assertThat(
            Frontmatter.parse(valid.replace(ID.toString(), ID.toString().toUpperCase()))
                .managed()
                .id())
        .as("an id in capitals is the same id")
        .isEqualTo(ID);
    assertThat(Frontmatter.parse(valid.replace(ID.toString(), "1-2-3-4-5")).managed())
        .as("the short forms UUID.fromString accepts are not an id")
        .isNull();
    assertThat(Frontmatter.parse(valid.replaceAll("docgen_hash: .*", "docgen_hash: abc")).managed())
        .isNull();
  }

  @Test
  void lineBreaksAByteOrderMarkCommentsAndQuotesAreRead() {
    String text =
        "\uFEFF---\r\n"
            + "docgen_id: '"
            + ID
            + "'\r\n"
            + "title: 'It''s fine' \r\n"
            + "category: PREFERENCE # global\r\n"
            + "source: user\r\n"
            + "created: "
            + CREATED
            + "\r\n"
            + "updated: \""
            + UPDATED
            + "\"\r\n"
            + "docgen_hash: "
            + NoteText.bodyHash("x")
            + "\r\n"
            + "docgen_managed: true\r\n"
            + "...\r\n"
            + "x";

    Frontmatter parsed = Frontmatter.parse(text);

    assertThat(parsed.body()).isEqualTo("x");
    assertThat(parsed.managed().title()).isEqualTo("It's fine");
    assertThat(parsed.managed().category()).isEqualTo(MemoryCategory.PREFERENCE);
    assertThat(parsed.managed().projectId()).isNull();
  }

  @Test
  void aTitleWithControlCharactersIsMadeSafeToShow() {
    String valid =
        Frontmatter.render(
            document(NoteOrigin.AGENT, null, "Plain", "b"), NoteText.bodyHash("b"), List.of());

    Frontmatter parsed =
        Frontmatter.parse(valid.replace("title: \"Plain\"", "title: \"A\u202Eb\tc\""));

    assertThat(parsed.managed().title()).isEqualTo("A b c");
    assertThat(parsed.managed().origin()).isEqualTo(NoteOrigin.AGENT);
  }

  @Test
  void aTaskNoteWhoseTaskWasRemovedStaysManaged() {
    String text =
        Frontmatter.render(
            document(NoteOrigin.TASK, null, "T", "b"), NoteText.bodyHash("b"), List.of());

    assertThat(text).contains("source: task\n");
    assertThat(Frontmatter.parse(text).managed().origin()).isEqualTo(NoteOrigin.TASK);
    assertThat(Frontmatter.parse(text).managed().taskId()).isNull();
  }

  @Test
  void aFinalLineBreakAddedByAnEditorIsNotAnEdit() {
    assertThat(NoteText.bodyHash("text\n\n")).isEqualTo(NoteText.bodyHash("text"));
    assertThat(NoteText.bodyHash("text\r\n")).isEqualTo(NoteText.bodyHash("text"));
    assertThat(NoteText.bodyHash("text\n ")).isNotEqualTo(NoteText.bodyHash("text"));
    assertThat(NoteText.bodyHash("text.")).isNotEqualTo(NoteText.bodyHash("text"));
  }
}
