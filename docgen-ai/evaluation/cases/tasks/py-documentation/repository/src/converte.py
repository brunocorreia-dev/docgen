"""Converte um CSV em JSON."""

import argparse
import csv
import itertools
import json
import sys

MAIOR_ARQUIVO = 1000


def opcoes():
    leitor = argparse.ArgumentParser(description="Converte um CSV em JSON.")
    leitor.add_argument("arquivo", help="o CSV")
    leitor.add_argument("--separador", default=";", help="o que separa as colunas do CSV")
    leitor.add_argument("--codificacao", default="utf-8", help="a codificação do CSV")
    leitor.add_argument(
        "--limite", type=int, default=MAIOR_ARQUIVO, help="quantas linhas converter, no máximo"
    )
    leitor.add_argument("--compacto", action="store_true", help="escreve o JSON em uma linha só")
    return leitor


def converte(linhas, separador=";", limite=MAIOR_ARQUIVO):
    """As linhas do CSV como uma lista de dicionários."""
    leitor = csv.DictReader(linhas, delimiter=separador)
    return list(itertools.islice(leitor, limite))


def main(argumentos=None):
    pedido = opcoes().parse_args(argumentos)
    with open(pedido.arquivo, encoding=pedido.codificacao, newline="") as arquivo:
        objetos = converte(arquivo, pedido.separador, pedido.limite)
    recuo = None if pedido.compacto else 2
    json.dump(objetos, sys.stdout, ensure_ascii=False, indent=recuo)
    print()


if __name__ == "__main__":
    main()
