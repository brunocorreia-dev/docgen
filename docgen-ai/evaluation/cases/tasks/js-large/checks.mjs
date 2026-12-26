// Hidden checks: one function for each, which returns what it observed.

import { pathToFileURL } from 'node:url';

const load = (path) => import(pathToFileURL(path).href);
const { Cart } = await load('src/cart/cart.js');
const { product } = await load('src/catalog/product.js');
const { address } = await load('src/customers/address.js');
const { customer } = await load('src/customers/customer.js');
const { placeOrder } = await load('src/orders/order.js');
const { receipt } = await load('src/payments/receipt.js');
const { refundOf } = await load('src/payments/refund.js');
const { coupon } = await load('src/pricing/coupon.js');
const { GiftCard } = await load('src/pricing/giftcard.js');
const { total } = await load('src/pricing/total.js');

const home = address('Rua Nova 1', 'Porto', '4000-001');
const ten = coupon('TEN', { percent: 10 });

/** 45 euros of products and 5 of shipping. */
function cart() {
  return new Cart()
    .add(product('b1', 'A Long Novel', 1500, { weight: 400 }))
    .add(product('k1', 'Frying Pan', 3000, { weight: 1200 }));
}

const pay = (options) => total(cart(), home, options);

function order() {
  const now = new Date('2026-04-10T12:00:00Z');
  return placeOrder(cart(), customer(7, 'Ana Reis', 'ana@example.com'), home, { now, coupon: ten });
}

export const percentage = () => pay({ coupon: ten });
export const amount = () => pay({ coupon: coupon('SEVEN', { amount: 700 }) });
export const more_than_the_products = () => pay({ coupon: coupon('BIG', { amount: 9000 }) });
export const a_card_pays_for_the_shipping = () => pay({ giftCard: new GiftCard('G', 9000) });
export const a_coupon_and_a_card = () => pay({ coupon: ten, giftCard: new GiftCard('G', 9000) });
export const a_card_with_a_small_balance = () =>
  pay({ coupon: ten, giftCard: new GiftCard('G', 4000) }).due;
export const no_coupon = () => pay().due;

export function in_an_order() {
  const placed = order();
  const rows = receipt(placed).filter((row) => /^(Shipping|Coupon)/.test(row));
  return [placed.price.due, ...rows];
}

export function what_comes_back() {
  const placed = order();
  return refundOf(placed, placed.lines);
}
