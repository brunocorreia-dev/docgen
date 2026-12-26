const SITES = {
  post: 'https://post.example/track/',
  express: 'https://express.example/?parcel=',
  freight: 'https://freight.example/',
};

export function trackingAddress(carrier, code) {
  return SITES[carrier] + encodeURIComponent(code);
}
