"""Confere se os sites da empresa respondem."""

ESPERA = 30
"""Segundos que um site tem para responder."""

TENTATIVAS = 3


def situacao(abrir, endereco):
    """Diz se um site está "no ar" ou "fora do ar"."""
    for _ in range(TENTATIVAS):
        try:
            abrir(endereco, ESPERA)
            return "no ar"
        except TimeoutError:
            pass
    return "fora do ar"
