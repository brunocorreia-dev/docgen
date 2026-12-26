const EUROPE = ['AT', 'BE', 'DE', 'DK', 'ES', 'FR', 'IE', 'IT', 'NL', 'SE'];
const HOME = 'PT';

export function zoneOf({ country }) {
  if (country === HOME) {
    return 'home';
  }
  return EUROPE.includes(country) ? 'europe' : 'world';
}
