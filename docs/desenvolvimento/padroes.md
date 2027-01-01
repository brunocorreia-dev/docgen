# DocGen — Padrões de Desenvolvimento

| Campo | Valor |
|---|---|
| Status | **Proposto** — aguardando aprovação do autor via PR |
| Relacionados | [CONTRIBUTING](../../CONTRIBUTING.md), [Plano de implementação](../planejamento/plano-de-implementacao.md), [Decisões](../arquitetura/decisoes-pendentes.md) |

Este documento é a referência técnica de como o código do DocGen é escrito, testado e
entregue. O [`CONTRIBUTING.md`](../../CONTRIBUTING.md) resume o fluxo para quem contribui.

## 1. Branches

| Regra | Detalhe |
|---|---|
| `main` protegida | Nenhum commit direto; toda mudança entra por Pull Request. |
| Poucas branches de trabalho | No máximo **2–3 branches** ativas durante todo o projeto, cada uma dedicada a um segmento. |
| Segmentos sem sobreposição | Cada segmento tem arquivos próprios, para que as branches não gerem conflito entre si. |
| Reaproveitamento | Após o merge, a branch do segmento é recriada a partir da `main` atualizada; não se cria uma nova branch para a mesma atribuição. |

Segmentos:

| Segmento | Arquivos | Fases |
|---|---|---|
| Documentação, governança e contrato | `docs/`, `contracts/`, `.github/` (exceto os workflows dos outros segmentos), `infrastructure/security/`, arquivos da raiz (README, LICENSE, CONTRIBUTING, SECURITY, `.gitignore`, `.editorconfig`) | F01 e atualizações de documentação |
| Java | `pom.xml` raiz, `mvnw*`, `.mvn/`, `docgen-backend/`, `docgen-desktop/`, `infrastructure/packaging/desktop/`, `.github/workflows/java.yml` | F02, F03, F06 |
| Python | `docgen-ai/`, `infrastructure/packaging/engine/`, `.github/workflows/python.yml` | F04, F05 (parte Python) |

Quando uma mudança de código exige atualizar documentação ou contrato, a atualização vai no
mesmo PR **apenas** se for do próprio módulo (ex.: `docgen-ai/README.md`). Mudanças em `docs/`
ou `contracts/` seguem pela branch de documentação, antes do código que depende delas.

Contribuidores externos usam fork e uma branch por contribuição.

## 2. Commits

- Mensagens em **inglês** (D-18), no formato [Conventional Commits](https://www.conventionalcommits.org/):
  `tipo(escopo opcional): resumo no imperativo`.
- Tipos: `feat`, `fix`, `docs`, `test`, `refactor`, `build`, `ci`, `chore`, `perf`, `security`.
- Escopos sugeridos: `backend`, `desktop`, `ai`, `contract`, `infra`, `docs`.
- Um commit = uma mudança coerente e revisável. Corpo explica o **porquê** quando não for óbvio.
- **Autoria:** commits do projeto são de autoria de Bruno Correia ou do contribuidor humano.
  Não se adicionam linhas `Co-Authored-By` de ferramentas, `Generated with ...` ou qualquer
  atribuição de autoria a IA, em commits, PRs, comentários ou arquivos.

Exemplos:

```text
feat(backend): add single-instance lock for the data directory
fix(ai): reject requests with an unexpected Host header
docs(contract): document NDJSON event envelope
```

## 3. Pull Requests

- Pequenos e focados em um objetivo; o modelo de PR (`.github/pull_request_template.md`) é obrigatório.
- Título e descrição em **inglês**, como os commits (D-18), sem misturar idiomas no mesmo PR.
- Abertos como rascunho enquanto incompletos.
- Não são mesclados com CI vermelho (quando existir) nem sem revisão do autor.
- Implementação só com autorização explícita do autor: pedido direto, issue com a etiqueta
  `agente:implementar` ou manutenção previamente autorizada.

## 4. Definição de Pronto

A DoD oficial está no [plano de implementação](../planejamento/plano-de-implementacao.md#definição-de-pronto-dod--vale-para-toda-tarefa-de-implementação).
Resumo: critérios de aceitação demonstráveis, testes cobrindo o comportamento novo e os erros,
controles de segurança aplicáveis testados, documentação atualizada, PR revisado. Compilar
não é critério de conclusão.

## 5. Padrões Java

| Tema | Regra |
|---|---|
| Versão | Java 21. |
| Pacote base | `io.github.brunocorreiadev.docgen` (D-12); `...backend.<feature>` e `...desktop.<feature>`. |
| Organização | Por funcionalidade (package by feature); dependências entre features passam por serviços de aplicação. |
| Injeção | Por construtor; sem injeção em campos. Campos `final`. |
| Modelos | `record` para DTOs e objetos de valor imutáveis; entidades JPA apenas na camada de persistência. |
| Nulos | Métodos públicos não retornam `null` para coleções; `Optional` só como retorno. |
| Erros | Exceções de domínio específicas; nunca engolir exceções; mensagens sem dados sensíveis. |
| Concorrência | Nenhum I/O na thread JavaFX; executor dedicado para I/O. |
| Logs | SLF4J; sem token, segredo ou conteúdo integral de arquivo. |
| Testes | JUnit 5; nome descreve comportamento (`rejectsPathOutsideProjectRoot`); testes de integração com banco real em diretório temporário. |

## 6. Padrões Python

| Tema | Regra |
|---|---|
| Versão | Uma versão menor ≥ 3.12, fixada na F04 (D-11). |
| Layout | `src/docgen_ai/`, testes em `tests/` (`unit/`, `integration/`, `contract/`). |
| Tipagem | Anotações de tipo em todo código de `src/`; verificação estática obrigatória. |
| Modelos | Pydantic para tudo que cruza a API ou sai do modelo de IA. |
| Assíncrono | Rotas e provedores `async`; operações longas canceláveis. |
| Proibido | `subprocess`, `os.system`, `eval`, `exec`, `pickle` com dados externos; acesso ao sistema de arquivos do usuário (D-05, se aprovada). |
| Logs | `logging` estruturado para stdout/stderr; sem token nem conteúdo integral de arquivos. |
| Testes | Pytest; provedores reais só em testes marcados e fora do CI padrão. |

## 7. Ferramentas de qualidade (D-20)

Escolhidas nesta tarefa conforme D-20; cada uma entra no build do seu módulo quando o módulo
for criado (F02 para Java, F04 para Python).

| Ferramenta | Para quê | Por que esta | Bloqueia o build? |
|---|---|---|---|
| Spotless + google-java-format | Formatação Java | Formatação automática elimina discussão de estilo em revisão; integração Maven madura. | Sim (`spotless:check`) |
| JaCoCo | Relatório de cobertura Java | Padrão do ecossistema Maven. | Não — só relatório no início (sem meta arbitrária) |
| Maven Enforcer | Versão de Java/Maven e convergência de dependências | Evita builds com JDK errado e conflitos silenciosos de versões. | Sim |
| Ruff | Lint e formatação Python | Uma ferramenta para lint + format, rápida. | Sim |
| mypy (modo estrito em `src/`) | Verificação de tipos Python | Contratos Pydantic e provedores se beneficiam de tipos verificados. | Sim |
| pytest-cov | Relatório de cobertura Python | Integração direta com Pytest. | Não — só relatório no início |
| Dependabot (alertas e atualizações) | Dependências vulneráveis/desatualizadas | Gratuito em repositório público, sem ferramenta extra no build. | Não (gera PRs/alertas) |
| pip-audit | Vulnerabilidades em dependências Python | Verifica o lockfile no CI. | Sim, para vulnerabilidades conhecidas sem exceção documentada |

Metas de cobertura só serão definidas depois que houver código suficiente para medir com
sentido, e com aprovação do autor.

## 8. Dependências

Toda dependência nova (Java ou Python) é justificada no PR que a adiciona, com:

1. o problema que resolve e por que a biblioteca padrão não basta;
2. licença, verificada como compatível com Apache-2.0;
3. sinais de manutenção (lançamentos recentes, mantenedores);
4. impacto no tamanho do instalador, quando relevante.

Versões são fixadas (POM e lockfile). Dependências que fazem chamadas de rede ou telemetria
não são aceitas (P2, R-25).

## 9. Versionamento

| Item | Esquema |
|---|---|
| Aplicação | [SemVer](https://semver.org/lang/pt-BR/): `0.y.z` até a primeira versão estável. A versão fica no `pom.xml` (raiz e módulos), no `pyproject.toml`, no `uv.lock` e em `ENGINE_VERSION`; uma release é a tag `vX.Y.Z` (ou `vX.Y.Z-rc.N` para uma versão candidata), e o workflow `release.yml` recusa a tag se algum desses números for outro ou se faltar a entrada da versão no `CHANGELOG.md` ou as notas dela em `docs/releases/` (`infrastructure/scripts/release.py`). No macOS, o `jpackage` recusa versão iniciada em 0 e recebe `1.y.z` no lugar; o `package.sh` grava a versão real no `Info.plist` e no nome do `.dmg`. Passo a passo em [`release.md`](release.md). |
| Contrato Java ↔ Python | `MAJOR.MINOR`: MAJOR muda o prefixo da rota (`/v1` → `/v2`) e quebra compatibilidade; MINOR só acrescenta campos opcionais ou rotas. Toda mudança é registrada no `CHANGELOG.md` do contrato. |
| Migrações Flyway | `V<n>__descricao.sql`, nunca alteradas depois de mescladas. |

## 10. Documentação

- Decisão estrutural nova ou alterada → ADR (ou novo ADR que substitui o anterior).
- Decisão ainda aberta → item em [`decisoes-pendentes.md`](../arquitetura/decisoes-pendentes.md).
- Mudança de contrato → `contracts/engine-api/v1/CHANGELOG.md` + exemplos atualizados.
- Funcionalidade planejada nunca é descrita como implementada.
- Idiomas (D-18): código, identificadores, commits, PRs e contrato em inglês; documentação do projeto
  em pt-BR; README raiz em inglês, com uma versão em português (`README.pt-BR.md`).
