import assert from 'node:assert/strict';
import { test } from 'node:test';

import { Cart } from '../src/cart/cart.js';
import { History } from '../src/orders/history.js';
import { placeOrder } from '../src/orders/order.js';
import { Orders } from '../src/orders/repository.js';
import { canReturn } from '../src/orders/returns.js';
import { moved } from '../src/orders/status.js';
import { coupon } from '../src/pricing/coupon.js';
import { GiftCard } from '../src/pricing/giftcard.js';
import { addDays } from '../src/shared/clock.js';
import { ana, cartWith, home, novel, now } from './shop.js';

const order = placeOrder(cartWith(novel), ana, home, { now, last: 41 });

test('an order has a number and a price', () => {
  assert.equal(order.number, '2026/0042');
  assert.equal(order.price.due, 1900);
});

test('an old coupon is left out', () => {
  const old = coupon('OLD', { percent: 50, until: addDays(now, -1) });
  const placed = placeOrder(cartWith(novel), ana, home, { now, coupon: old });
  assert.equal(placed.coupon, null);
  assert.equal(placed.price.discount, 0);
});

test('the gift card pays with the order', () => {
  const giftCard = new GiftCard('G1', 1000);
  placeOrder(cartWith(novel), ana, home, { now, giftCard });
  assert.equal(giftCard.balance, 0);
});

test('an empty cart does not become an order', () => {
  assert.throws(() => placeOrder(new Cart(), ana, home, { now }), /empty/);
});

test('an order follows its steps', () => {
  assert.equal(moved(order, 'paid').status, 'paid');
  assert.throws(() => moved(order, 'delivered'), /cannot go/);
});

test('an order can come back for 30 days', () => {
  const delivered = { ...order, status: 'delivered' };
  assert.equal(canReturn(delivered, now, addDays(now, 30)), true);
  assert.equal(canReturn(delivered, now, addDays(now, 31)), false);
});

test('the orders of a customer', () => {
  const orders = new Orders();
  orders.save(order);
  assert.deepEqual(orders.of(ana), [order]);
  assert.throws(() => orders.find('2020/0001'), /no order/);
});

test('the history goes from the oldest to the newest', () => {
  const history = new History();
  history.record({ ...order, status: 'paid' }, addDays(now, 1));
  history.record(order, now);
  assert.deepEqual(history.of(order.number).map(({ status }) => status), ['placed', 'paid']);
});
