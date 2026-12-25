import assert from 'node:assert/strict';
import { test } from 'node:test';

import { coupon, discountOf, isValid } from '../src/pricing/coupon.js';
import { GiftCard } from '../src/pricing/giftcard.js';
import { taxIn } from '../src/pricing/price.js';
import { total } from '../src/pricing/total.js';
import { cartWith, home, now, novel, pan } from './shop.js';

test('a coupon takes a percentage or an amount', () => {
  assert.equal(discountOf(coupon('TEN', { percent: 10 }), 1995), 200);
  assert.equal(discountOf(coupon('FIVE', { amount: 500 }), 1995), 500);
});

test('a coupon never takes more than the price', () => {
  assert.equal(discountOf(coupon('BIG', { amount: 9000 }), 1995), 1995);
});

test('a coupon is valid up to its day', () => {
  assert.equal(isValid(coupon('OLD', { percent: 5, until: new Date('2026-04-09') }), now), false);
  assert.equal(isValid(coupon('ANY', { percent: 5 }), now), true);
});

test('without a coupon, the customer pays the products and the shipping', () => {
  const price = total(cartWith(novel, pan), home);
  assert.deepEqual(price, { products: 4500, shipping: 500, discount: 0, card: 0, due: 5000 });
});

test('a gift card pays up to its balance', () => {
  const card = new GiftCard('G1', 1200);
  assert.equal(total(cartWith(novel, pan), home, { giftCard: card }).due, 3800);
});

test('books have no tax', () => {
  assert.equal(taxIn(1500, 'books'), 0);
  assert.equal(taxIn(1230, 'kitchen'), 230);
});
