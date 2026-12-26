/** Um texto como ele é comparado: em minúsculas e sem acentos. */
export function simples(texto) {
  return texto
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase();
}
