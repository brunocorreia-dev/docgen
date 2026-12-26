/** A text as it is compared: small letters and no accents. */
export function plain(text) {
  return text.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
}

export function capitalised(text) {
  return text.charAt(0).toUpperCase() + text.slice(1);
}
