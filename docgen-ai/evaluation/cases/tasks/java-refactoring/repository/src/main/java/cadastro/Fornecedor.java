package cadastro;

/** Quem vende para a loja. */
public class Fornecedor {

  private final String empresa;
  private final String contato;
  private final String telefone;

  public Fornecedor(String empresa, String contato, String telefone) {
    this.empresa = empresa;
    this.contato = contato;
    this.telefone = telefone;
  }

  /** O fornecedor em uma linha, com a pessoa a chamar. */
  public String linha() {
    return "%s, com %s: %s".formatted(empresa, contato, formatarTelefone(telefone));
  }

  private static String formatarTelefone(String telefone) {
    String numeros = telefone.replaceAll("\\D", "");
    if (numeros.length() < 10 || numeros.length() > 11) {
      return telefone;
    }
    int meio = numeros.length() - 4;
    return "(%s) %s-%s"
        .formatted(numeros.substring(0, 2), numeros.substring(2, meio), numeros.substring(meio));
  }
}
