import { NotFound } from '../shared/errors.js';

export class Orders {
  #orders = new Map();

  save(order) {
    this.#orders.set(order.number, order);
  }

  find(number) {
    if (!this.#orders.has(number)) {
      throw new NotFound(`there is no order ${number}`);
    }
    return this.#orders.get(number);
  }

  of(customer) {
    return [...this.#orders.values()].filter((order) => order.customer.id === customer.id);
  }
}
