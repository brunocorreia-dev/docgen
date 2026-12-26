package cadastro;

class ClienteTest {

  void testLinhaComCelular() {
    Confere.igual("Ana (11) 91234-5678", new Cliente("Ana", "11912345678").linha());
  }

  void testLinhaComTelefoneFixo() {
    Confere.igual("Ana (11) 3234-5678", new Cliente("Ana", "11 3234-5678").linha());
  }
}
