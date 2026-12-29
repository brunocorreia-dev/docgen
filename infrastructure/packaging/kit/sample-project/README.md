# Horta

Organiza a rega de uma horta comunitária: quais canteiros precisam de água hoje e como fica a semana.

> **Projeto de demonstração do DocGen.** A horta, os canteiros e os números são inventados. O projeto
> existe para você conhecer o DocGen sem usar código seu. Trabalhe sempre numa cópia.

## Usar

Precisa só do Python 3.11 ou mais novo. Não há nada para instalar.

```text
python horta.py hoje --data 2026-03-10 --chuva 2
python horta.py semana --data 2026-03-10
python run_tests.py
```

`hoje` lista os canteiros que precisam de água. `--chuva` é a chuva do dia, em milímetros. `semana`
mostra os próximos sete dias, sem contar com chuva.

## Organização

| Módulo | O que faz |
|---|---|
| `packages/horta-core` | Os canteiros e as regras de rega |
| `packages/horta-report` | O texto da lista do dia e da semana |
| `packages/horta-cli` | O programa de linha de comando |

Os canteiros ficam em `data/canteiros.json`, e as regras que se ajustam, em `config/horta.toml`.

- [Requisitos](docs/requisitos.md)
- [Arquitetura](docs/arquitetura.md)
- [Problema conhecido](docs/problema-conhecido.md)
- [Pedidos para experimentar no DocGen](docs/pedidos.md)
