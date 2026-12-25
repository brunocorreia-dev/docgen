import { slug } from './legacy.js';

export class Post {
  constructor(title, text, author) {
    this.title = title;
    this.text = text;
    this.author = author;
  }

  address() {
    return `/posts/${slug(this.title)}`;
  }

  /** The beginning of the text, up to a number of characters and without cutting a word. */
  summary(length = 80) {
    if (this.text.length <= length) {
      return this.text;
    }
    const end = this.text.lastIndexOf(' ', length);
    return `${this.text.slice(0, end > 0 ? end : length)}…`;
  }
}
