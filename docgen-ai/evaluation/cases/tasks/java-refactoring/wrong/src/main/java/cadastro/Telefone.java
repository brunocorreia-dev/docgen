package cadastro;

/** Como a loja escreve os telefones. */
public final class Telefone {

  public static String formatar(String telefone) {
    String numeros = telefone.replaceAll("\\D", "");
    if (numeros.length() == 11) {
      return "(" + numeros.substring(0, 2) + ") " + numeros.substring(2, 7) + "-" + numeros.substring(7);
    }
    if (numeros.length() == 10) {
      return "(" + numeros.substring(0, 2) + ") " + numeros.substring(2, 6) + "-" + numeros.substring(6);
    }
    return numeros;
  }

  private Telefone() {}
}
