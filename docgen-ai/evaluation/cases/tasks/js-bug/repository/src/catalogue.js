import { page } from './pages.js';

export class Catalogue {
  #books = [];

  add(title, author) {
    this.#books.push({ title, author });
  }

  /** A page of the books whose title or author has the text, in order of title. */
  search(text, number = 1) {
    const wanted = text.toLowerCase();
    const found = this.#books
      .filter(({ title, author }) => `${title} ${author}`.toLowerCase().includes(wanted))
      .sort((a, b) => a.title.localeCompare(b.title));
    return page(found, number);
  }
}
