package frete;

class PedidoTest {

  void testTotalComFrete() {
    Confere.igual(11_500, new Pedido(10_000, 900, Regiao.CAPITAL).total());
    Confere.igual(30_000, new Pedido(30_000, 900, Regiao.CAPITAL).total());
  }
}
