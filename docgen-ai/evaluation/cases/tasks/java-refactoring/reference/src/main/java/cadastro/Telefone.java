package cadastro;

/** Como a loja escreve os telefones. */
public final class Telefone {

  /** Com o DDD entre parênteses. Um número incompleto fica como foi escrito. */
  public static String formatar(String telefone) {
    String numeros = telefone.replaceAll("\\D", "");
    if (numeros.length() < 10 || numeros.length() > 11) {
      return telefone;
    }
    int meio = numeros.length() - 4;
    return "(%s) %s-%s"
        .formatted(numeros.substring(0, 2), numeros.substring(2, meio), numeros.substring(meio));
  }

  private Telefone() {}
}
