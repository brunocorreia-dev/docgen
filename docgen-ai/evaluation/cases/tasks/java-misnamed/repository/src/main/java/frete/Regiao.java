package frete;

/** Para onde vai o pedido. */
public enum Regiao {
  CAPITAL(0),
  INTERIOR(500),
  OUTRO_ESTADO(1800);

  private final int acrescimo;

  Regiao(int acrescimo) {
    this.acrescimo = acrescimo;
  }

  public int acrescimo() {
    return acrescimo;
  }
}
