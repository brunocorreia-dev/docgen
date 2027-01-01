import { initials, slug } from './legacy.js';

/** The entries of the feed, in the order of the posts. */
export function feed(posts) {
  return posts.map(({ title, author }) => ({
    id: `${slug(author.name)}/${slug(title)}`,
    title,
    by: initials(author.name),
  }));
}
