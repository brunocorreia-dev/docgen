import assert from 'node:assert/strict';
import { test } from 'node:test';

import { page } from '../src/pages.js';

const list = (length) => Array.from({ length }, (_, index) => index + 1);

test('the last page has what is left', () => {
  assert.deepEqual(page(list(25), 3), { items: [21, 22, 23, 24, 25], number: 3, pages: 3 });
});

test('a full last page is not followed by an empty one', () => {
  assert.equal(page(list(20), 1).pages, 2);
});

test('a number out of range gives the nearest page', () => {
  assert.equal(page(list(25), 0).number, 1);
  assert.equal(page(list(25), 9).number, 3);
});
