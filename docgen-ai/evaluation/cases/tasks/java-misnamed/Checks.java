import frete.Calculadora;
import frete.Pedido;
import frete.Regiao;
import java.util.List;
import java.util.stream.IntStream;

/** Hidden checks: one method for each, which returns what it observed. */
final class Checks {

  private static List<Integer> naCapital(int... gramas) {
    return IntStream.of(gramas)
        .mapToObj(peso -> Calculadora.calculaFrete(peso, Regiao.CAPITAL))
        .toList();
  }

  static Object ate_trinta_quilos() {
    return naCapital(1_000, 5_000, 5_001, 30_000);
  }

  static Object um_grama_a_mais() {
    return naCapital(30_001).getFirst();
  }

  static Object quilos_completos() {
    return naCapital(31_000, 32_000, 40_000);
  }

  static Object quilo_incompleto() {
    return naCapital(32_500).getFirst();
  }

  static Object com_a_regiao() {
    return Calculadora.calculaFrete(31_000, Regiao.INTERIOR);
  }

  static Object no_pedido() {
    return new Pedido(10_000, 30_500, Regiao.CAPITAL).total();
  }

  static Object peso_invalido() {
    return Calculadora.calculaFrete(0, Regiao.CAPITAL);
  }

  private Checks() {}
}
