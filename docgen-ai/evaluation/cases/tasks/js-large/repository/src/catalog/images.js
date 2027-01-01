const SIZES = { small: 160, medium: 480, large: 1200 };

/** The address of the picture of a product. */
export function imageOf(product, size = 'medium') {
  return `/images/${product.id}-${SIZES[size] ?? SIZES.medium}.webp`;
}
