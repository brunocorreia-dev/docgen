import { groupBy, sum } from '../shared/lists.js';
import { csv } from './csv.js';

const month = ({ placedAt }) => placedAt.toISOString().slice(0, 7);

/** What was sold in each month, without the cancelled orders. */
export function salesByMonth(orders) {
  const sold = orders.filter(({ status }) => status !== 'cancelled');
  const rows = [...groupBy(sold, month)].map(([name, group]) => [
    name,
    group.length,
    sum(group, ({ price }) => price.products),
    sum(group, ({ price }) => price.discount),
  ]);
  return csv(['month', 'orders', 'products', 'coupons'], rows.sort());
}
