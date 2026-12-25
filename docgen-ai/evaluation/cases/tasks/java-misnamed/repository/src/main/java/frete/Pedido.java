package frete;

/** O que o cliente comprou. */
public record Pedido(int valor, int gramas, Regiao regiao) {

  /** Compras a partir deste valor não pagam frete. */
  private static final int FRETE_GRATIS = 30_000;

  public int total() {
    return valor >= FRETE_GRATIS ? valor : valor + Calculadora.calculaFrete(gramas, regiao);
  }
}
