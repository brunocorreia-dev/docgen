import { identifier } from '../shared/ids.js';

export function customer(number, name, email) {
  return { id: identifier('C', number), name, email: email.trim().toLowerCase() };
}
