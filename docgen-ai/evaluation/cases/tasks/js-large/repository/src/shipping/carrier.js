/** Who takes a parcel, by the zone and the weight in grams. */
export function carrierFor(zone, weight) {
  if (weight > 20_000) {
    return 'freight';
  }
  return zone === 'home' ? 'post' : 'express';
}
