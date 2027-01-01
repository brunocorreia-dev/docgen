import assert from 'node:assert/strict';
import { test } from 'node:test';

import { somenteNumeros } from '../src/telefone.js';

test('guarda só os números', () => {
  assert.equal(somenteNumeros('(11) 98765-4321'), '11987654321');
});
