import { weightOf } from './parcel.js';
import { zoneOf } from './zones.js';

const RATES = {
  home: { base: 300, kilo: 100 },
  europe: { base: 900, kilo: 400 },
  world: { base: 1900, kilo: 1200 },
};

/** The price of sending a cart to an address: a base and each kilo that began. */
export function quote(cart, address) {
  const { base, kilo } = RATES[zoneOf(address)];
  return base + Math.ceil(weightOf(cart) / 1000) * kilo;
}
