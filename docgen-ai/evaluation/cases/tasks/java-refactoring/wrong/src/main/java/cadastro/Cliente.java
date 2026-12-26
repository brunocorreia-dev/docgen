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
    return nome + " " + Telefone.formatar(telefone);
  }
}
