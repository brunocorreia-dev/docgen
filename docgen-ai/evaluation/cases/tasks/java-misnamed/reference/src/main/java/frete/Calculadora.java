package frete;

/** O preço da entrega. */
public final class Calculadora {

  /** O frete de um peso: o preço da faixa mais o acréscimo da região. */
  public static int calculaFrete(int gramas, Regiao regiao) {
    if (gramas <= 0) {
      throw new IllegalArgumentException("o peso tem de ser maior que zero");
    }
    return precoDaFaixa(gramas) + regiao.acrescimo();
  }

  private static int precoDaFaixa(int gramas) {
    if (gramas <= 1_000) {
      return 1500;
    }
    if (gramas <= 5_000) {
      return 2200;
    }
    int quilosAMais = Math.ceilDiv(Math.max(gramas - 30_000, 0), 1_000);
    return 4000 + quilosAMais * 200;
  }

  private Calculadora() {}
}
