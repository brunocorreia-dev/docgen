# Conversor

Converte um arquivo CSV em JSON: cada linha vira um objeto, com os nomes das colunas da primeira linha.

```bash
python3 src/converte.py vendas.csv > vendas.json
```

## Opções

| Opção | Padrão | O que faz |
|---|---|---|
| `--separador` | `;` | O que separa as colunas do CSV |
| `--codificacao` | `utf-8` | A codificação do CSV |
| `--limite` | todas as linhas | Quantas linhas converter, no máximo |
| `--compacto` | desligada | Escreve o JSON em uma linha só |

## Testes

```bash
python3 -m unittest discover -s tests
```
