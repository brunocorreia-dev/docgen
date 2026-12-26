import { Invalid } from '../shared/errors.js';

const NEXT = {
  placed: ['paid', 'cancelled'],
  paid: ['sent', 'cancelled'],
  sent: ['delivered'],
  delivered: ['returned'],
  cancelled: [],
  returned: [],
};

export function moved(order, status) {
  if (!NEXT[order.status].includes(status)) {
    throw new Invalid(`an order cannot go from ${order.status} to ${status}`);
  }
  return { ...order, status };
}
