/** Um telefone sem espaços, traços e parênteses. */
export function somenteNumeros(telefone) {
  return telefone.replace(/\D/g, '');
}
