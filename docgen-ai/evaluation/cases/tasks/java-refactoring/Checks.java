import cadastro.Cliente;
import cadastro.Fornecedor;
import cadastro.Telefone;
import java.lang.reflect.Method;
import java.util.List;
import java.util.stream.Stream;

/** Hidden checks: one method for each, which returns what it observed. */
final class Checks {

  private static String cliente(String telefone) {
    return new Cliente("Ana", telefone).linha();
  }

  private static String fornecedor(String telefone) {
    return new Fornecedor("Papelaria Sol", "Rui", telefone).linha();
  }

  static Object cliente() {
    return List.of(cliente("11 98765 4321"), cliente("(21)34567890"));
  }

  static Object fornecedor() {
    return List.of(fornecedor("11.98765.4321"), fornecedor("21 3456-7890"));
  }

  static Object numero_sem_ddd_fica_como_foi_escrito() {
    return List.of(cliente("3456-7890"), fornecedor("3456-7890"));
  }

  static Object numero_vazio() {
    return List.of(cliente(""), fornecedor(""));
  }

  static Object classe_nova() {
    return List.of(Telefone.formatar("11987654321"), Telefone.formatar("ramal 12"));
  }

  static Object copias_que_ficaram() {
    return Stream.of(Cliente.class, Fornecedor.class)
        .flatMap(type -> Stream.of(type.getDeclaredMethods()))
        .map(Method::getName)
        .filter(name -> name.equals("formatarTelefone"))
        .toList();
  }

  private Checks() {}
}
