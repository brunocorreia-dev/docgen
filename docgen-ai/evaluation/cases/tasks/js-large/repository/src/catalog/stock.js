import { Invalid } from '../shared/errors.js';

export class Stock {
  #units = new Map();

  put(id, units) {
    this.#units.set(id, this.available(id) + units);
  }

  available(id) {
    return this.#units.get(id) ?? 0;
  }

  take(id, units) {
    if (units > this.available(id)) {
      throw new Invalid(`there are only ${this.available(id)} units of ${id}`);
    }
    this.#units.set(id, this.available(id) - units);
  }
}
