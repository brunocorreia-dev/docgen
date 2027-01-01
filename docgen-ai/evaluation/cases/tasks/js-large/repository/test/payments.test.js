import assert from 'node:assert/strict';
import { test } from 'node:test';

import { placeOrder } from '../src/orders/order.js';
import { isCardNumber, masked } from '../src/payments/card.js';
import { instalments } from '../src/payments/instalments.js';
import { receipt } from '../src/payments/receipt.js';
import { refundOf } from '../src/payments/refund.js';
import { ana, cartWith, home, novel, now, pan } from './shop.js';

const order = placeOrder(cartWith(novel, pan), ana, home, { now });

test('a wrong digit in a card number is found', () => {
  assert.equal(isCardNumber('4539 1488 0343 6467'), true);
  assert.equal(isCardNumber('4539 1488 0343 6468'), false);
});

test('only the end of a card number is shown', () => {
  assert.equal(masked('4539 1488 0343 6467'), '•••• 6467');
});

test('the instalments add up to the price', () => {
  assert.deepEqual(instalments(1000, 3), [334, 333, 333]);
});

test('the shipping does not come back', () => {
  assert.equal(refundOf(order, order.lines), 4500);
});

test('a receipt has no line for what is zero', () => {
  assert.deepEqual(receipt(order), [
    '1 × A Long Novel: €15.00',
    '1 × Frying Pan: €30.00',
    'Shipping: €5.00',
    'To pay: €50.00',
  ]);
});
