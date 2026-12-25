// Hidden checks: one function for each, which returns what it observed.

import { pathToFileURL } from 'node:url';

const { Contatos } = await import(pathToFileURL('src/contatos.js').href);

function buscar(texto) {
  const contatos = new Contatos();
  contatos.adicionar('José Lima', '11 98765-4321');
  contatos.adicionar('Conceição Müller', '21 3456-7890');
  contatos.adicionar('Andre Dias', '31 3456-7890');
  return contatos.buscar(texto).map(({ nome }) => nome);
}

export const sem_acento_no_texto = () => buscar('jose');
export const acento_so_no_texto = () => buscar('André');
export const maiusculas = () => buscar('JOSÉ');
export const cedilha_til_e_trema = () => buscar('conceicao muller');
export const parte_do_nome = () => buscar('E l');
export const ninguem = () => buscar('marta');
