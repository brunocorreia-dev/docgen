"""Hidden checks: one function for each, which returns what it observed."""

import re
import sys
from pathlib import Path

sys.path.insert(0, "src")

from converte import opcoes

README = Path("README.md").read_text(encoding="utf-8")
EXISTEM = {opcao for acao in opcoes()._actions for opcao in acao.option_strings if opcao[:2] == "--"}


def linha(opcao):
    """What the table says of an option, without its name."""
    for texto in README.splitlines():
        if texto.lstrip().startswith("|") and re.search(rf"{opcao}(?![\w-])", texto):
            return texto.replace(opcao, "")
    return ""


def secao():
    return re.search(r"^#+ Opções\s*$", README, re.MULTILINE) is not None


def opcoes_na_tabela():
    return sorted(opcao for opcao in EXISTEM - {"--help"} if linha(opcao))


def valor_do_separador():
    return ";" in linha("--separador") or "ponto e vírgula" in linha("--separador")


def valor_da_codificacao():
    return "utf-8" in linha("--codificacao").lower()


def valor_do_limite():
    return re.search(r"\b1[.,  ]?000\b", linha("--limite")) is not None


def opcoes_que_nao_existem():
    citadas = set(re.findall(r"(?<![\w-])--[a-z][\w-]*", README))
    return sorted(citadas - EXISTEM)


def o_que_ja_havia():
    return "python3 src/converte.py vendas.csv" in README and "## Testes" in README
