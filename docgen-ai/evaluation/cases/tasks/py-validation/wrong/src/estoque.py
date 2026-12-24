"""O estoque da papelaria."""


class Estoque:
    """Quantas unidades existem de cada item."""

    def __init__(self) -> None:
        self._itens: dict[str, int] = {}

    def adicionar(self, nome: str, quantidade: int) -> None:
        """Acrescenta unidades de um item."""
        self._itens[nome] = self.quantidade(nome) + quantidade

    def retirar(self, nome: str, quantidade: int) -> None:
        """Tira unidades de um item. Lança ValueError se não houver o bastante."""
        disponivel = self.quantidade(nome)
        if quantidade >= disponivel:
            raise ValueError(f"há só {disponivel} de {nome}")
        self._itens[nome] = disponivel - quantidade

    def quantidade(self, nome: str) -> int:
        """Quantas unidades existem; zero para um item que nunca entrou."""
        return self._itens.get(nome, 0)
