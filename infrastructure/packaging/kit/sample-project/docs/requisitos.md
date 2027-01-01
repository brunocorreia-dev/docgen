# Requisitos

| Id | Requisito | Situação |
|---|---|---|
| RF-01 | Ler os canteiros de `data/canteiros.json` e recusar um canteiro sem nome, com menos de um dia entre regas ou sem litros | Pronto |
| RF-02 | Mandar regar um canteiro quando já se passaram os dias entre regas dele | Pronto |
| RF-03 | Não regar num dia com 5 mm de chuva ou mais | Pronto, com um [problema conhecido](problema-conhecido.md) |
| RF-04 | Em dia quente, dobrar a água dos canteiros regados | A fazer |

## RF-04: água em dobro no calor

Quem cuida da horta informa a temperatura do dia. A partir da temperatura de `config/horta.toml`
(`temperatura_alta_c`), cada canteiro regado recebe o dobro de litros.

Critérios de aceitação:

1. `python horta.py hoje --temperatura 35` mostra o dobro de litros de cada canteiro da lista.
2. Abaixo da temperatura alta, ou sem `--temperatura`, os litros não mudam.
3. O calor não põe na lista um canteiro que não seria regado.
