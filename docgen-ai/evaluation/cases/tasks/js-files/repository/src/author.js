import { initials } from './legacy.js';

export class Author {
  constructor(name) {
    this.name = name;
  }

  signature() {
    return initials(this.name);
  }
}
