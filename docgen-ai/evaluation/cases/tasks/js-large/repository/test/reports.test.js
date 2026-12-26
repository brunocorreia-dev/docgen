import assert from 'node:assert/strict';
import { test } from 'node:test';

import { Stock } from '../src/catalog/stock.js';
import { bestCustomers } from '../src/reports/customers.js';
import { csv } from '../src/reports/csv.js';
import { salesByMonth } from '../src/reports/sales.js';
import { toOrder } from '../src/reports/stock.js';
import { catalog, kite, novel, pan } from './shop.js';

const sale = (name, day, products, discount = 0, status = 'paid') => ({
  customer: { name },
  placedAt: new Date(`2026-${day}T10:00:00Z`),
  price: { products, discount },
  status,
});

test('a cell with a comma is quoted', () => {
  assert.equal(csv(['a', 'b'], [['1,5', 'say "x"']]), 'a,b\n"1,5","say ""x"""');
});

test('the sales of each month', () => {
  const orders = [
    sale('Rui', '05-02', 1000),
    sale('Ana', '04-30', 2000, 200),
    sale('Ana', '04-01', 500),
    sale('Eva', '04-02', 9000, 0, 'cancelled'),
  ];
  assert.equal(
    salesByMonth(orders),
    'month,orders,products,coupons\n2026-04,2,2500,200\n2026-05,1,1000,0',
  );
});

test('who spent more comes first', () => {
  const orders = [sale('Rui', '05-02', 1000), sale('Ana', '05-02', 1500, 100), sale('Rui', '05-03', 500)];
  assert.deepEqual(bestCustomers(orders, 1), [{ name: 'Rui', spent: 1500 }]);
});

test('what is about to end', () => {
  const stock = new Stock();
  stock.put(novel.id, 9);
  stock.put(pan.id, 4);
  assert.deepEqual(toOrder(catalog, stock).map(({ id }) => id), [kite.id, pan.id]);
});
