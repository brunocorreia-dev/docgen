"""Hidden checks: one function for each, which returns what it observed."""

import sys

sys.path.insert(0, "src")

from monitor import situacao


def tempos(responde):
    vistos = []

    def abrir(endereco, espera):
        vistos.append(espera)
        if not responde:
            raise TimeoutError

    situacao(abrir, "https://loja.example")
    return vistos


def tempo_de_cada_tentativa():
    return tempos(responde=True)


def tentativas():
    return len(tempos(responde=False))
