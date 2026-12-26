package biblioteca;

import java.time.LocalDate;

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

  void testAtrasados() {
    biblioteca.emprestar("Iracema", "Ana", HOJE.minusDays(20));
    Confere.igual(1, biblioteca.atrasados(HOJE).size());
  }
}
