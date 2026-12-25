import biblioteca.Biblioteca;
import biblioteca.Emprestimo;
import java.time.LocalDate;
import java.util.List;

/** Hidden checks: one method for each, which returns what it observed. */
final class Checks {

  private static final LocalDate HOJE = LocalDate.of(2026, 3, 20);

  private static List<String> livros(List<Emprestimo> emprestimos) {
    return emprestimos.stream().map(Emprestimo::livro).toList();
  }

  private static Biblioteca comPrazos(int casmurro, int iracema, int secas) {
    Biblioteca biblioteca = new Biblioteca();
    biblioteca.emprestar("Dom Casmurro", "Ana", HOJE.minusDays(14 + casmurro));
    biblioteca.emprestar("Iracema", "Ana", HOJE.minusDays(14 + iracema));
    biblioteca.emprestar("Vidas Secas", "Ana", HOJE.minusDays(14 + secas));
    return biblioteca;
  }

  static Object no_dia_do_prazo() {
    return livros(comPrazos(0, 0, 0).atrasados(HOJE));
  }

  static Object um_dia_depois() {
    return livros(comPrazos(1, 0, -1).atrasados(HOJE));
  }

  static Object devolvido_nao_conta() {
    Biblioteca biblioteca = comPrazos(2, 1, 0);
    biblioteca.devolver("Dom Casmurro");
    return livros(biblioteca.atrasados(HOJE));
  }

  static Object do_prazo_mais_antigo() {
    return livros(comPrazos(1, 9, 4).atrasados(HOJE));
  }

  static Object sem_emprestimos() {
    return livros(new Biblioteca().atrasados(HOJE));
  }

  static Object nada_muda_na_biblioteca() {
    Biblioteca biblioteca = comPrazos(1, 9, 4);
    biblioteca.atrasados(HOJE);
    return livros(biblioteca.doLeitor("Ana"));
  }

  private Checks() {}
}
