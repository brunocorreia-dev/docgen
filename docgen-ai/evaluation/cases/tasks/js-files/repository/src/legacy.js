// Left from the first version of the blog.

/** A text as a part of an address: "Olá, mundo!" is "ola-mundo". */
export function slug(text) {
  return text
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-|-$/g, '');
}

/** The first letter of each word of a name. */
export function initials(name) {
  return name
    .split(/\s+/)
    .filter(Boolean)
    .map((word) => word[0].toUpperCase())
    .join('');
}

export function hitCounter(visits) {
  return String(visits).padStart(6, '0');
}

export function marquee(text) {
  return `<marquee>${text}</marquee>`;
}
