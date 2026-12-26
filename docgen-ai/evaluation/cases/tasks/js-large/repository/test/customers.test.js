import assert from 'node:assert/strict';
import { test } from 'node:test';

import { address } from '../src/customers/address.js';
import { Consent } from '../src/customers/consent.js';
import { points } from '../src/customers/loyalty.js';
import { ana } from './shop.js';

test('an e-mail has small letters and no spaces', () => {
  assert.deepEqual([ana.id, ana.email], ['C-00007', 'ana@example.com']);
});

test('a country has two letters', () => {
  assert.throws(() => address('Street 1', 'City', '1000', 'Portugal'), /two letters/);
});

test('a cancelled order gives no points', () => {
  const orders = [
    { status: 'paid', price: { products: 1990 } },
    { status: 'cancelled', price: { products: 5000 } },
  ];
  assert.equal(points(orders), 19);
});

test('the messages about orders are always sent', () => {
  const consent = new Consent();
  consent.give('news');
  consent.take('news');
  consent.take('orders');
  assert.deepEqual([consent.allows('news'), consent.allows('orders')], [false, true]);
});
