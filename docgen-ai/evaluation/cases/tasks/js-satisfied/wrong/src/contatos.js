import { somenteNumeros } from './telefone.js';

const SEM_ACENTO = { á: 'a', à: 'a', â: 'a', ã: 'a', é: 'e', ê: 'e', í: 'i', ó: 'o', ô: 'o', ú: 'u' };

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

  /** Os contatos que têm o texto no nome, sem ligar para maiúsculas e acentos. */
  buscar(texto) {
    const procurado = this.#simplificar(texto);
    return this.#lista.filter(({ nome }) => this.#simplificar(nome).includes(procurado));
  }

  #simplificar(texto) {
    return [...texto.toLowerCase()].map((letra) => SEM_ACENTO[letra] ?? letra).join('');
  }
}
