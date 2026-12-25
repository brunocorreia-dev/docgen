/** What happened to an order, from the oldest to the newest. */
export class History {
  #events = [];

  record(order, at) {
    this.#events.push({ number: order.number, status: order.status, at });
  }

  of(number) {
    return this.#events.filter((event) => event.number === number).sort((a, b) => a.at - b.at);
  }
}
