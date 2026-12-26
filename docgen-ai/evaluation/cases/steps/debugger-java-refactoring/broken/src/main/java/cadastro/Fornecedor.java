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
    return "%s, com %s: %s".formatted(empresa, contato, Telefone.formatar(telefone));
  }
}
