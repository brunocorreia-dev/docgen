package cadastro;

/** Quem compra da loja. */
public class Cliente {

  private final String nome;
  private final String telefone;

  public Cliente(String nome, String telefone) {
    this.nome = nome;
    this.telefone = telefone;
  }

  /** O cliente em uma linha, como aparece na agenda. */
  public String linha() {
    return nome + " " + formatarTelefone(telefone);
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
