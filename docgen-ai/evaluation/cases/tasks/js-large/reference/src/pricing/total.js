import { subtotal } from '../cart/cart.js';
import { quote } from '../shipping/quote.js';
import { discountOf } from './coupon.js';

/** What a customer pays for a cart, and how it adds up. All in cents. */
export function total(cart, address, { coupon = null, giftCard = null } = {}) {
  const products = subtotal(cart);
  const shipping = quote(cart, address);
  const discount = coupon ? discountOf(coupon, products) : 0;
  const price = products - discount + shipping;
  const card = giftCard ? giftCard.covers(price) : 0;
  return { products, shipping, discount, card, due: price - card };
}
