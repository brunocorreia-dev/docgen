/** What a customer agreed to receive. */
export class Consent {
  #kinds = new Set(['orders']);

  give(kind) {
    this.#kinds.add(kind);
  }

  take(kind) {
    if (kind !== 'orders') {
      this.#kinds.delete(kind);
    }
  }

  allows(kind) {
    return this.#kinds.has(kind);
  }
}
