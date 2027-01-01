package cadastro;

class FornecedorTest {

  void testLinhaTemOContato() {
    Fornecedor fornecedor = new Fornecedor("Papel & Cia", "Bia", "1132345678");
    Confere.igual("Papel & Cia, com Bia: (11) 3234-5678", fornecedor.linha());
  }
}
