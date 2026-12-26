import assert from 'node:assert/strict';
import { test } from 'node:test';

import { address } from '../src/customers/address.js';
import { carrierFor } from '../src/shipping/carrier.js';
import { label } from '../src/shipping/labels.js';
import { quote } from '../src/shipping/quote.js';
import { trackingAddress } from '../src/shipping/tracking.js';
import { ana, cartWith, home, novel, pan } from './shop.js';

test('a farther address costs more', () => {
  const prices = ['PT', 'FR', 'BR'].map((country) =>
    quote(cartWith(novel), address('Street 1', 'City', '1000', country)),
  );
  assert.deepEqual(prices, [400, 1300, 3100]);
});

test('each kilo that began is paid', () => {
  assert.equal(quote(cartWith(pan), home), 500);
});

test('a heavy parcel goes by freight', () => {
  assert.equal(carrierFor('home', 25_000), 'freight');
  assert.equal(carrierFor('europe', 900), 'express');
});

test('the label has the address and the number', () => {
  const text = label({ customer: ana, address: home, number: '2026/0001' });
  assert.equal(text, 'Ana Reis\nRua Nova 1\n4000-001 Porto\nPT\nOrder 2026/0001');
});

test('the code of a parcel is safe in an address', () => {
  assert.equal(trackingAddress('express', 'A/1 b'), 'https://express.example/?parcel=A%2F1%20b');
});
