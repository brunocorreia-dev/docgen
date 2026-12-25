import { Invalid } from '../shared/errors.js';

export class GiftCard {
  constructor(code, balance) {
    this.code = code;
    this.balance = balance;
  }

  /** How much of a price the card can pay. */
  covers(price) {
    return Math.min(this.balance, price);
  }

  pay(amount) {
    if (amount > this.balance) {
      throw new Invalid(`the card ${this.code} has only ${this.balance}`);
    }
    this.balance -= amount;
  }
}
