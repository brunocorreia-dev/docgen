// What the tests share: a small shop.

import { Cart } from '../src/cart/cart.js';
import { Catalog } from '../src/catalog/catalog.js';
import { product } from '../src/catalog/product.js';
import { address } from '../src/customers/address.js';
import { customer } from '../src/customers/customer.js';

export const novel = product('b1', 'A Long Novel', 1500, { category: 'books', weight: 400 });
export const pan = product('k1', 'Frying Pan', 3000, { category: 'kitchen', weight: 1200 });
export const kite = product('g1', 'Kite', 990, { category: 'games', weight: 150 });

export const catalog = new Catalog().add(novel).add(pan).add(kite);
export const ana = customer(7, 'Ana Reis', ' Ana@Example.com ');
export const home = address('Rua Nova 1', 'Porto', '4000-001');
export const now = new Date('2026-04-10T12:00:00Z');

export function cartWith(...products) {
  const cart = new Cart();
  products.forEach((one) => cart.add(one));
  return cart;
}
