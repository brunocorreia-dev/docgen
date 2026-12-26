package biblioteca;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Os empréstimos de uma biblioteca, na ordem em que foram feitos. */
public class Biblioteca {

  private static final int DIAS = 14;

  private final List<Emprestimo> emprestimos = new ArrayList<>();

  /** Empresta um livro por 14 dias. */
  public Emprestimo emprestar(String livro, String leitor, LocalDate hoje) {
    if (estaEmprestado(livro)) {
      throw new IllegalStateException(livro + " já está emprestado");
    }
    Emprestimo novo = new Emprestimo(livro, leitor, hoje.plusDays(DIAS), false);
    emprestimos.add(novo);
    return novo;
  }

  public void devolver(String livro) {
    for (int i = 0; i < emprestimos.size(); i++) {
      Emprestimo emprestimo = emprestimos.get(i);
      if (emprestimo.livro().equals(livro) && !emprestimo.devolvido()) {
        emprestimos.set(i, emprestimo.encerrado());
        return;
      }
    }
    throw new IllegalStateException(livro + " não está emprestado");
  }

  public boolean estaEmprestado(String livro) {
    return emprestimos.stream().anyMatch(e -> e.livro().equals(livro) && !e.devolvido());
  }

  /** Todos os empréstimos de um leitor, também os já devolvidos. */
  public List<Emprestimo> doLeitor(String leitor) {
    return emprestimos.stream().filter(e -> e.leitor().equals(leitor)).toList();
  }

  /** Os empréstimos com o prazo vencido e o livro ainda fora, do prazo mais antigo ao mais recente. */
  public List<Emprestimo> atrasados(LocalDate hoje) {
    return emprestimos.stream()
        .filter(e -> !e.devolvido() && e.prazo().isBefore(hoje))
        .sorted(Comparator.comparing(Emprestimo::prazo))
        .toList();
  }
}
