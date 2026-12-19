# ADR 0011 — Plataforma CLI-first com GUI Web complementar

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-19) |
| Data | 2026-12-19 |
| Autor | Bruno Correia |
| Substitui | [ADR 0002](0002-desktop-javafx-com-spring-boot.md) |
| Decisões relacionadas | D-28, D-32, D-43 |

## Contexto

A v0.1.0 é uma aplicação desktop JavaFX na mesma JVM do Spring Boot (ADR 0002). A nova direção do
produto é um ambiente local de engenharia assistida por IA, **CLI-first**, com uma GUI Web
desenvolvida em paralelo por outro responsável (Antigravity), consumindo uma API local.

Fatos que limitam a solução:

- Os usuários da 0.1.0 só têm a interface JavaFX.
- Nenhuma regra de negócio está no `docgen-desktop`: ele segue MVVM sobre os serviços do
  `docgen-backend`.
- O pedido proíbe JavaFX e qualquer tecnologia desktop no backend novo, e exige que CLI e API
  consumam os mesmos serviços de aplicação.

## Decisão

1. A interface principal do DocGen passa a ser a **CLI** (`docgen`), escrita com Picocli.
2. A **GUI Web** é complementar: consome a API REST local (ADR 0012) e é servida pelo próprio
   Java. O backend não implementa componentes visuais nem decide design.
3. O reactor Maven passa a ter:

   | Módulo | Papel | Pode depender de |
   |---|---|---|
   | `docgen-backend` | Core: serviços, domínio, persistência, engine. Sem Picocli, Spring Web ou JavaFX. | — |
   | `docgen-api` | Controladores REST, DTOs públicos, segurança da API, SSE. | `docgen-backend` |
   | `docgen-cli` | Ponto de entrada `docgen`, comandos Picocli, modo cliente HTTP. | `docgen-backend`, `docgen-api` |
   | `docgen-desktop` | Legado congelado. | `docgen-backend` |

4. O `docgen-desktop` fica **congelado** (só correções críticas) e é removido quando a GUI Web
   cobrir os fluxos da 0.1.0.
5. A distribuição continua com `jpackage`; o lançador principal passa a ser `docgen` no `PATH`.
   `--version` e `--help` respondem sem iniciar o Spring. Se a partida dos comandos que iniciam o
   Core passar de ~2 s, avaliar CDS/AOT do Spring Boot antes de qualquer outra tecnologia.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Remover o desktop já | Deixa a 0.2 sem interface gráfica até a GUI Web ficar pronta. |
| Manter desktop e GUI Web em paralelo | Dobra o custo de manutenção para um único mantenedor. |
| Picocli dentro do `docgen-backend` | Mistura adaptador e Core; a API também precisaria carregar Picocli. |
| GraalVM native-image para a partida rápida | Dependência nova, incompatibilidades com JNA e H2, build mais lento nos três SOs. |

## Consequências

**Positivas**

- CLI e API são adaptadores finos sobre os mesmos serviços; nenhuma regra fica presa a uma interface.
- Os usuários da 0.1.0 mantêm a interface durante a transição.
- A GUI evolui em paralelo, guiada só pelo contrato OpenAPI.

**Negativas / custos**

- Três módulos novos de build e um lançador novo nos três SOs.
- A partida do Spring pesa em comandos curtos; precisa ser medida e otimizada.
- Durante a transição, desktop e CLI não podem usar a mesma pasta de dados ao mesmo tempo (ADR 0013).

## Critérios de validação

- Regras do `maven-enforcer-plugin`: `docgen-backend` sem Picocli, Spring Web e JavaFX;
  `docgen-cli` sem JavaFX.
- `docgen --version` e `docgen --help` terminam sem criar contexto Spring (teste de unidade).
- Testes do desktop continuam verdes até a remoção.
