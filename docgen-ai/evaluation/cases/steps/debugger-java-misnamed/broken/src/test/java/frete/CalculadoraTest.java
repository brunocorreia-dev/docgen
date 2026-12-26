package frete;

class CalculadoraTest {

  void testCadaFaixaTemUmPreco() {
    Confere.igual(1500, Calculadora.calculaFrete(800, Regiao.CAPITAL));
    Confere.igual(2200, Calculadora.calculaFrete(5_000, Regiao.CAPITAL));
    Confere.igual(4000, Calculadora.calculaFrete(12_000, Regiao.CAPITAL));
  }

  void testARegiaoTemUmAcrescimo() {
    Confere.igual(3300, Calculadora.calculaFrete(800, Regiao.OUTRO_ESTADO));
  }

  void testPesoInvalido() {
    Confere.lanca(
        IllegalArgumentException.class, () -> Calculadora.calculaFrete(-1, Regiao.CAPITAL));
  }

  void testCadaQuiloAcimaDeTrintaTemUmAcrescimo() {
    Confere.igual(4000, Calculadora.calculaFrete(30_000, Regiao.CAPITAL));
    Confere.igual(4200, Calculadora.calculaFrete(30_001, Regiao.CAPITAL));
    Confere.igual(4400, Calculadora.calculaFrete(32_000, Regiao.CAPITAL));
  }
}
