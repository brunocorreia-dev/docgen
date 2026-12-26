import assert from 'node:assert/strict';
import { test } from 'node:test';

import { menu } from '../src/catalog/categories.js';
import { imageOf } from '../src/catalog/images.js';
import { search } from '../src/catalog/search.js';
import { Stock } from '../src/catalog/stock.js';
import { catalog, kite, novel } from './shop.js';

test('a search finds every word, in any order', () => {
  assert.deepEqual(search(catalog, 'novel LONG'), [novel]);
});

test('the menu has only the categories with products', () => {
  assert.deepEqual(menu(catalog), ['Books', 'Games', 'Kitchen']);
});

test('nobody takes more than there is', () => {
  const stock = new Stock();
  stock.put(kite.id, 3);
  stock.take(kite.id, 2);
  assert.equal(stock.available(kite.id), 1);
  assert.throws(() => stock.take(kite.id, 2), /only 1 units/);
});

test('a size that does not exist is the medium one', () => {
  assert.equal(imageOf(kite, 'huge'), imageOf(kite, 'medium'));
});
