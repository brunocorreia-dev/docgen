import assert from 'node:assert/strict';
import { test } from 'node:test';

import { Contatos } from '../src/contatos.js';

function agenda() {
  const contatos = new Contatos();
  contatos.adicionar('Zélia Rocha', '(11) 3456-7890');
  contatos.adicionar('Antônio Sá', '(11) 98765-4321');
  return contatos;
}

test('os contatos ficam em ordem de nome', () => {
  assert.deepEqual(agenda().todos().map(({ nome }) => nome), ['Antônio Sá', 'Zélia Rocha']);
});

test('a busca não liga para maiúsculas nem acentos', () => {
  assert.equal(agenda().buscar('ZELIA').length, 1);
  assert.equal(agenda().buscar('antonio').length, 1);
});
