# Conversor

Converte um arquivo CSV em JSON: cada linha vira um objeto, com os nomes das colunas da primeira linha.

```bash
python3 src/converte.py vendas.csv > vendas.json
```

## Testes

```bash
python3 -m unittest discover -s tests
```
