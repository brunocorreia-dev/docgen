# Estoque

Controle simples do estoque de uma papelaria.

```python
estoque = Estoque()
estoque.adicionar("caneta", 10)
estoque.retirar("caneta", 2)
estoque.quantidade("caneta")  # 8
```

## Testes

```bash
python3 -m unittest discover -s tests
```
