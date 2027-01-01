export const TEMPLATES = {
  placed: 'Hello, {name}. We have your order {number}, of {date}. To pay: {due}.',
  sent: 'Hello, {name}. Your order {number} is on its way: {tracking}',
  coupon: 'Hello, {name}. The coupon {code} is yours. Use it before {until}.',
};

export function filled(template, values) {
  return template.replace(/\{(\w+)\}/g, (whole, name) => values[name] ?? whole);
}
