import { NotFound } from '../shared/errors.js';

export class Catalog {
  #products = new Map();

  add(product) {
    this.#products.set(product.id, product);
    return this;
  }

  find(id) {
    const product = this.#products.get(id);
    if (!product) {
      throw new NotFound(`there is no product ${id}`);
    }
    return product;
  }

  all() {
    return [...this.#products.values()];
  }
}
