import assert from 'node:assert/strict';
import { test } from 'node:test';

import { orderEmail } from '../src/messages/email.js';
import { money } from '../src/messages/money.js';
import { filled } from '../src/messages/templates.js';
import { placeOrder } from '../src/orders/order.js';
import { ana, cartWith, home, novel, now } from './shop.js';

test('money has two places', () => {
  assert.deepEqual([money(1250), money(-99)], ['€12.50', '-€0.99']);
});

test('a value that is missing stays visible', () => {
  assert.equal(filled('Hello, {name}. {other}', { name: 'Ana' }), 'Hello, Ana. {other}');
});

test('the e-mail of an order says what to pay', () => {
  const email = orderEmail(placeOrder(cartWith(novel), ana, home, { now }));
  assert.equal(email.to, 'ana@example.com');
  assert.match(email.text, /order 2026\/0001, of 10 April 2026\. To pay: €19\.00\./);
});
