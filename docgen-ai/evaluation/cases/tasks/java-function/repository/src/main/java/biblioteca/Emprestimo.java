package biblioteca;

import java.time.LocalDate;

/** Um livro com um leitor, até um prazo. */
public record Emprestimo(String livro, String leitor, LocalDate prazo, boolean devolvido) {

  Emprestimo encerrado() {
    return new Emprestimo(livro, leitor, prazo, true);
  }
}
