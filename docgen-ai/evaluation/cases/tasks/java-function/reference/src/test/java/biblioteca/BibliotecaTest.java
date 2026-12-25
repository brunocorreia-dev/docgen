package biblioteca;

import java.time.LocalDate;
import java.util.List;

class BibliotecaTest {

  private static final LocalDate HOJE = LocalDate.of(2026, 5, 4);

  private final Biblioteca biblioteca = new Biblioteca();

  void testEmprestaPorQuatorzeDias() {
    Confere.igual(
        LocalDate.of(2026, 5, 18), biblioteca.emprestar("Iracema", "Ana", HOJE).prazo());
  }

  void testLivroEmprestadoNaoSaiDeNovo() {
    biblioteca.emprestar("Iracema", "Ana", HOJE);
    Confere.lanca(
        IllegalStateException.class, () -> biblioteca.emprestar("Iracema", "Rui", HOJE));
  }

  void testDevolverLiberaOLivro() {
    biblioteca.emprestar("Iracema", "Ana", HOJE);
    biblioteca.devolver("Iracema");
    Confere.igual(false, biblioteca.estaEmprestado("Iracema"));
  }

  void testLivrosDeUmLeitor() {
    biblioteca.emprestar("Iracema", "Ana", HOJE);
    biblioteca.emprestar("Dom Casmurro", "Rui", HOJE);
    Confere.igual(1, biblioteca.doLeitor("Ana").size());
  }

  void testAtrasadosDepoisDoPrazo() {
    LocalDate prazo = biblioteca.emprestar("Iracema", "Ana", HOJE).prazo();
    Confere.igual(List.of(), biblioteca.atrasados(prazo));
    Confere.igual(1, biblioteca.atrasados(prazo.plusDays(1)).size());
  }

  void testAtrasadosEmOrdemDePrazo() {
    biblioteca.emprestar("Iracema", "Ana", HOJE.minusDays(20));
    biblioteca.emprestar("Dom Casmurro", "Rui", HOJE.minusDays(30));
    biblioteca.emprestar("Vidas Secas", "Rui", HOJE.minusDays(40));
    biblioteca.devolver("Vidas Secas");
    List<String> livros = biblioteca.atrasados(HOJE).stream().map(Emprestimo::livro).toList();
    Confere.igual(List.of("Dom Casmurro", "Iracema"), livros);
  }
}
