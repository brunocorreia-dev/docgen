import { somenteNumeros } from './telefone.js';
import { simples } from './texto.js';

/** Os contatos, em ordem de nome. */
export class Contatos {
  #lista = [];

  adicionar(nome, telefone) {
    this.#lista.push({ nome, telefone: somenteNumeros(telefone) });
    this.#lista.sort((a, b) => a.nome.localeCompare(b.nome));
  }

  todos() {
    return [...this.#lista];
  }

  /** Os contatos que têm o texto no nome. */
  buscar(texto) {
    const procurado = simples(texto);
    return this.#lista.filter(({ nome }) => simples(nome).includes(procurado));
  }
}
