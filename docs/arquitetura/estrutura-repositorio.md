# DocGen — Estrutura do Repositório

| Campo | Valor |
|---|---|
| Status | **Proposto** — aguardando aprovação do autor |
| Relacionados | [Arquitetura geral](arquitetura-geral.md), [Plano de implementação](../planejamento/plano-de-implementacao.md) |

A estrutura parte da proposta do documento mestre (seção 8). Cada acréscimo tem
justificativa na seção 2. Os diretórios de primeiro nível foram criados na F01-T08, cada um com
um `README.md` de propósito; subdiretórios e código só são criados quando a fase correspondente começa.

## 1. Árvore proposta

```text
docgen/
├── .github/
│   ├── workflows/                    # CI (Fase 02 em diante)
│   ├── ISSUE_TEMPLATE/
│   └── pull_request_template.md
├── .mvn/wrapper/                     # Maven Wrapper
├── mvnw, mvnw.cmd
├── pom.xml                           # POM agregador/pai: versões, plugins, módulos Java
│
├── docgen-backend/                   # Infraestrutura Java (sem JavaFX)
│   ├── pom.xml
│   └── src/
│       ├── main/java/<pacote-base>/backend/
│       │   ├── workspace/
│       │   ├── files/
│       │   ├── operations/
│       │   ├── engine/
│       │   ├── documents/
│       │   ├── chat/
│       │   ├── aimanagement/
│       │   ├── settings/
│       │   └── shared/
│       ├── main/resources/
│       │   ├── application.yml
│       │   └── db/migration/         # Flyway: V1__..., V2__...
│       └── test/java/...
│
├── docgen-desktop/                   # Interface JavaFX + ponto de entrada
│   ├── pom.xml
│   └── src/
│       ├── main/java/<pacote-base>/desktop/
│       │   ├── app/                  # launcher, integração do ciclo de vida com Spring
│       │   ├── shell/                # janela principal, navegação
│       │   ├── features/             # uma pasta por tela: projects/, analysis/, documents/, chat/, ai/ ...
│       │   └── common/               # componentes visuais reutilizáveis
│       ├── main/resources/
│       │   ├── styles/               # CSS
│       │   ├── i18n/                 # ResourceBundles (D-18)
│       │   └── icons/
│       └── test/java/...
│
├── docgen-ai/                        # Engine Python
│   ├── pyproject.toml
│   ├── <lockfile>                    # conforme D-08
│   ├── src/docgen_ai/
│   │   ├── api/
│   │   ├── contracts/
│   │   ├── runtime/
│   │   ├── providers/
│   │   ├── analyzers/
│   │   ├── pipelines/
│   │   ├── prompts/
│   │   ├── documents/
│   │   └── validation/
│   └── tests/
│       ├── unit/
│       ├── integration/
│       └── contract/
│
├── contracts/
│   └── engine-api/
│       └── v1/
│           ├── openapi.yaml          # fonte da verdade (D-06)
│           ├── examples/             # JSON de exemplo usados nos testes dos dois lados
│           └── CHANGELOG.md
│
├── infrastructure/
│   ├── packaging/
│   │   ├── engine/                   # configuração do empacotador Python (D-09)
│   │   ├── linux/
│   │   ├── windows/
│   │   └── macos/
│   ├── catalog/                      # catálogo curado de modelos (D-16)
│   └── scripts/                      # scripts de desenvolvimento (build local, execução)
│
├── docs/
│   ├── README.md                     # índice da documentação
│   ├── produto/                      # visão, escopo
│   ├── arquitetura/                  # arquitetura, diagramas, estrutura, decisões pendentes, modelo de ameaças
│   ├── adr/                          # NNNN-titulo.md
│   ├── planejamento/                 # plano por fases, backlog, riscos
│   └── desenvolvimento/              # guia de ambiente, padrões (Fase 01)
│
├── .editorconfig
├── .gitignore
├── CONTRIBUTING.md
├── SECURITY.md
├── LICENSE                           # D-02 — antes da publicação de qualquer release
└── README.md
```

## 2. Justificativa dos acréscimos em relação ao documento mestre

| Acréscimo | Justificativa |
|---|---|
| `pom.xml` na raiz | Necessário para um build Maven multimódulo: centraliza versões (Java 21, Spring Boot, JavaFX) e permite `mvn verify` único que falha se qualquer módulo falhar. |
| Maven Wrapper (`mvnw`) | Build reproduzível sem exigir uma versão específica de Maven instalada; padrão no ecossistema Spring. Não é dependência de runtime. |
| `.github/` | O GitHub só reconhece workflows e templates nesse caminho; não pode ficar em `infrastructure/`. |
| `contracts/engine-api/v1/examples/` | Os exemplos são o mecanismo de teste de contrato nos dois lados sem geração de código (D-06). |
| `infrastructure/catalog/` | O catálogo de modelos é dado operacional versionado, não código da engine (D-16). |
| `CONTRIBUTING.md`, `SECURITY.md` | Projeto open source público: padrões de contribuição e canal de reporte de vulnerabilidades. |
| `docs/` subdividido | Separa produto, arquitetura, decisões e planejamento para facilitar navegação e revisão. |

## 3. O que não está na estrutura (intencionalmente)

- **Nenhum módulo Java "common/shared" separado.** Com dois módulos Java e o desktop já
  dependendo do backend, um terceiro módulo seria fragmentação sem ganho.
- **Nenhum cliente Java gerado a partir do OpenAPI.** O contrato é pequeno no início;
  geração de código adicionaria uma dependência de build pesada (D-06).
- **Nenhum diretório `web/`.** Interface web está fora do escopo da v1.

## 4. Arquivo removido

O `main.py` original era o template padrão do PyCharm e não fazia parte do produto. Foi
removido na F01-T08.
