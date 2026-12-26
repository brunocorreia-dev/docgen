import { groupBy, sortedBy, sum } from '../shared/lists.js';

/** The customers who spent more, from the first to the last. */
export function bestCustomers(orders, count = 10) {
  const spent = [...groupBy(orders, ({ customer }) => customer.name)].map(([name, group]) => ({
    name,
    spent: sum(group, ({ price }) => price.products - price.discount),
  }));
  return sortedBy(spent, (one) => -one.spent).slice(0, count);
}
