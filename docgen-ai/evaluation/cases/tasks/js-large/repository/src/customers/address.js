import { Invalid } from '../shared/errors.js';

export function address(street, city, postcode, country = 'PT') {
  if (!/^[A-Z]{2}$/.test(country)) {
    throw new Invalid('a country has two letters');
  }
  return { street, city, postcode, country };
}

/** An address as it goes on a label. */
export function lines({ street, city, postcode, country }) {
  return [street, `${postcode} ${city}`, country];
}
