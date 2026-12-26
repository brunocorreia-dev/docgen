import assert from 'node:assert/strict';
import { test } from 'node:test';

import { Cart, subtotal } from '../src/cart/cart.js';
import { problems } from '../src/cart/limits.js';
import { merged } from '../src/cart/merge.js';
import { cartWith, kite, novel } from './shop.js';

test('the same product stays in one line', () => {
  const cart = cartWith(novel, kite, novel);
  assert.deepEqual(cart.lines().map(({ quantity }) => quantity), [2, 1]);
});

test('many units of a product cost less', () => {
  assert.equal(subtotal(new Cart().add(novel, 5)), 7125);
  assert.equal(subtotal(new Cart().add(novel, 10)), 13500);
});

test('two carts become one', () => {
  assert.equal(merged(cartWith(novel), cartWith(novel, kite)).lines().length, 2);
});

test('an empty cart is not an order', () => {
  assert.deepEqual(problems(new Cart()), ['the cart is empty']);
});
