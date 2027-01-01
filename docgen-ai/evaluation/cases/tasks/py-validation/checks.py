"""Hidden checks: one function for each, which returns what it observed."""

import sys

sys.path.insert(0, "src")

from estoque import Estoque


def com(**itens):
    estoque = Estoque()
    for nome, quantidade in itens.items():
        estoque.adicionar(nome, quantidade)
    return estoque


def retirar_demais():
    com(caneta=3).retirar("caneta", 4)


def retirar_de_item_desconhecido():
    Estoque().retirar("caneta", 1)


def quantidade_depois_da_recusa():
    estoque = com(caneta=3)
    try:
        estoque.retirar("caneta", 4)
    except ValueError:
        pass
    return estoque.quantidade("caneta")


def retirar_tudo():
    estoque = com(caneta=3)
    estoque.retirar("caneta", 3)
    return estoque.quantidade("caneta")


def retirar_uma_parte():
    estoque = com(caneta=3)
    estoque.retirar("caneta", 1)
    return estoque.quantidade("caneta")


def itens_nao_se_misturam():
    estoque = com(caneta=5, lapis=2)
    estoque.retirar("lapis", 1)
    return [estoque.quantidade("caneta"), estoque.quantidade("lapis")]
