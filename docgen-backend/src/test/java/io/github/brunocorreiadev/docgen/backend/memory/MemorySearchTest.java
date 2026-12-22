package io.github.brunocorreiadev.docgen.backend.memory;

import static io.github.brunocorreiadev.docgen.backend.memory.MemoryServiceTest.refused;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * BM25 on a fixed set of notes in Portuguese and English (ADR 0016's validation): accents, title
 * weight, rarity, scope and proposals.
 */
class MemorySearchTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static MemoryService memory;
  private static JdbcTemplate jdbc;
  private static UUID billing;
  private static UUID shop;
  private static UUID jwtDecision;
  private static UUID sessionContext;
  private static UUID cachePrinciple;
  private static UUID shopDecision;
  private static UUID proposal;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    memory = backend.bean(MemoryService.class);
    jdbc = backend.bean(JdbcTemplate.class);
    ProjectService projects = backend.bean(ProjectService.class);
    billing =
        projects.create("Billing", Files.createDirectories(temp.resolve("b")).toString()).id();
    shop = projects.create("Shop", Files.createDirectories(temp.resolve("s")).toString()).id();

    jwtDecision =
        note(
            MemoryCategory.DECISION,
            billing,
            "Autenticação JWT",
            "Tokens assinados com chave rotativa; expiram em 15 minutos.");
    sessionContext =
        note(
            MemoryCategory.CONTEXT,
            billing,
            "Sessões do painel",
            "O painel antigo usa sessão no servidor. A autenticação dele migra depois, quando o"
                + " módulo de cobrança estiver estável, junto com a revisão de permissões,"
                + " auditoria e relatórios mensais do time financeiro.");
    cachePrinciple =
        note(
            MemoryCategory.PRINCIPLE,
            null,
            "Cache before database",
            "Read paths go through the cache first.");
    shopDecision =
        note(
            MemoryCategory.DECISION,
            shop,
            "Login social",
            "A loja usa autenticação via OAuth com provedores externos.");
    proposal =
        note(MemoryCategory.DECISION, billing, "Autenticação mútua", "Proposta: mTLS interno.");
    // Until controlled writing lands, a proposal is made by hand: the state is all that matters.
    jdbc.update("UPDATE memory_note SET state = 'PROPOSED' WHERE id = ?", proposal);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @Test
  void accentsAndCaseDoNotMatter() {
    assertThat(ids("AUTENTICACAO")).contains(jwtDecision, sessionContext, shopDecision);
    assertThat(ids("autenticação")).isEqualTo(ids("autenticacao"));
  }

  @Test
  void aNoteTitledWithTheTermRanksFirst() {
    // The JWT decision has "autenticação" in its title; the context note only mentions it in a
    // long body, so it comes after.
    List<UUID> found = ids("autenticação");

    assertThat(found.indexOf(jwtDecision)).isLessThan(found.indexOf(sessionContext));
  }

  @Test
  void aRareTermOutweighsACommonOne() {
    // "autenticação" is in three notes, "oauth" in one: the note with the rare term wins.
    assertThat(ids("autenticação oauth")).first().isEqualTo(shopDecision);
  }

  @Test
  void aProjectSeesItsNotesAndTheGlobalOnes() {
    SearchResult result = memory.search(new MemorySearch("autenticação cache", billing, null, 10));

    assertThat(result.hits())
        .extracting(h -> h.note().id())
        .contains(jwtDecision, sessionContext, cachePrinciple)
        .doesNotContain(shopDecision);
  }

  @Test
  void theCategoryFilterIsExact() {
    assertThat(
            memory
                .search(new MemorySearch("autenticação", null, MemoryCategory.CONTEXT, 10))
                .hits())
        .extracting(h -> h.note().id())
        .containsExactly(sessionContext);
  }

  @Test
  void aProposalIsNotFound() {
    assertThat(ids("mtls")).isEmpty();
    assertThat(ids("autenticação mútua")).doesNotContain(proposal);
  }

  @Test
  void aHitCarriesAnExcerptAndTheTermsLookedUp() {
    SearchResult result = memory.search(MemorySearch.of("Rotativa!"));

    assertThat(result.terms()).containsExactly("rotativa");
    assertThat(result.hits())
        .singleElement()
        .satisfies(hit -> {
          assertThat(hit.note().id()).isEqualTo(jwtDecision);
          assertThat(hit.snippet()).contains("chave rotativa");
          assertThat(hit.score()).isPositive();
        });
  }

  @Test
  void theLimitCutsTheList() {
    assertThat(memory.search(new MemorySearch("autenticação", null, null, 1)).hits()).hasSize(1);
  }

  @Test
  void aTextWithNothingToLookForIsRefused() {
    refused(() -> memory.search(MemorySearch.of("de a o ?!")), Reason.INVALID_INPUT);
    refused(() -> memory.search(MemorySearch.of(" ")), Reason.INVALID_INPUT);
  }

  @Test
  void aWordNoNoteHasFindsNothing() {
    assertThat(memory.search(MemorySearch.of("kubernetes")).hits()).isEmpty();
  }

  private static List<UUID> ids(String text) {
    return memory.search(MemorySearch.of(text)).hits().stream().map(h -> h.note().id()).toList();
  }

  private static UUID note(MemoryCategory category, UUID project, String title, String body) {
    return memory.create(new NoteContent(category, project, title, body)).info().id();
  }
}
