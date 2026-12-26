import { lines } from '../customers/address.js';

/** What goes on the box. */
export function label(order) {
  return [order.customer.name, ...lines(order.address), `Order ${order.number}`].join('\n');
}
