# DocGen — Plano de migração para o núcleo CLI-first

| Campo | Valor |
|---|---|
| Documento | Plano de migração do desktop JavaFX (v0.1) para o núcleo CLI-first |
| Status | **Aprovado** (2026-12-19) |
| Data | 2026-12-19 |
| Ponto de partida | `main` em `1474ef4` (v0.1.0, lançada em 2026-12-17) |
| Relacionados | [Arquitetura de destino](../architecture/target-architecture.md), [Decisões propostas](../architecture/architecture-decisions.md), [Roadmap do backend](backend-roadmap.md) |

## 1. Diagnóstico resumido

A v0.1 é um **monólito desktop bem modularizado**: o `docgen-backend` já é um núcleo Spring sem
interface, com 18 pacotes por funcionalidade e serviços que devolvem DTOs (`ProjectInfo`,
`OperationInfo`, `DocumentInfo`…), e o `docgen-desktop` só fala com esses serviços. A separação
que a nova direção exige — "a CLI e a API consomem os mesmos serviços" — já existe em boa parte.

O que **não** existe e precisa ser criado: CLI, servidor HTTP, contrato público, domínio de
tarefas com aprovação, agentes, memória, mapa de conhecimento e execução de comandos.

O que **conflita** com a nova direção está concentrado em poucos pontos, listados na seção 3: a
proibição de servidor HTTP (D-01, imposta pelo enforcer), o JavaFX como interface (ADR 0002), o
bootstrap fixado em modo desktop, o banco de processo único e o princípio "não executa comandos".

Linha de base dos testes em `main` (medida nesta auditoria): backend 294 testes (0 falhas,
5 pulados), desktop 93 testes (0 falhas), engine Python 317 passaram (1 pulado, 5 desmarcados).

## 2. Inventário de componentes

Legenda: **Reaproveitar** = usar como está; **Adaptar** = manter a responsabilidade e mudar a
forma; **Substituir** = outra peça assume; **Remover** = sai, só depois que o substituto estiver
pronto.

### 2.1. `docgen-backend`

| Pacote | Classes principais | Decisão | Destino |
|---|---|---|---|
| `bootstrap` | `DocGenBootstrap`, `ApplicationLifecycle`, `RunningApplication` | **Adaptar** | Modos `CLI`/`SERVER`/`DESKTOP`; hoje fixa `.web(NONE)` e `.headless(false)`. |
| `platform` | `DataDirectory`, `DataDirectoryResolver`, `OperatingSystem`, `SingleInstanceLock` | **Reaproveitar** | Mesma pasta de dados; o bloqueio ganha o arquivo de descoberta do servidor (D-30). |
| `persistence` | `DatabaseEncryption`, `DatabaseKeyStore`, `SecretVault` e cofres por SO, `MigrationBackup` | **Reaproveitar** | Sem mudança; Flyway continua a partir da V5. |
| `files` | `FileGuardian`, `RepositoryPathPolicy`, `RepositoryInventory`, `IgnoreRules`, `SensitiveFiles`, `SecretRedactor`, `AuthorizedWriter`, `ContextPackage` | **Reaproveitar** | Base do Knowledge Engine, das ferramentas dos agentes e da escrita do Executor. É o ativo de segurança mais valioso do repositório. |
| `logging` | `SensitiveDataMasker`, conversores de máscara | **Reaproveitar** | Vale também para a saída da CLI e o log de comandos. |
| `engine` | `EngineProcessManager`, `EngineClient`, `EngineContract`, `EngineDiagnostics` | **Reaproveitar** | Gerência do serviço Python; novas rotas de agentes entram no contrato da engine. |
| `ai` | `AiOperations`, `ModelService`, `HardwareService`, `Lane`, `ModelFit` | **Adaptar** | Renomear para `models`; `AgentModelGateway` passa a ser a porta usada pelos agentes (D-37). |
| `operations` | `OperationService`, `OperationState`, `InterruptedOperationsRecovery` | **Reaproveitar** | Continua registrando operações de IA; tarefas (novo) ficam acima delas, uma tarefa agrupa várias operações. |
| `tasks` | `BackgroundTaskExecutor`, `ThreadGuard` | **Adaptar** | Renomear para `concurrency` para liberar o nome ao domínio Tasks; `ThreadGuard` deixa de supor uma thread de UI fora do modo desktop. |
| `workspace` | `ProjectService`, `Project`, `ProjectInfo` | **Reaproveitar** | Base de `docgen project …` e do domínio Projects da API. |
| `analysis` | `AnalysisService`, `AnalysisReport` | **Reaproveitar** | `docgen analyze` na B2; insumo do snapshot de conhecimento na B6. |
| `documents` | `DocumentService`, `DocumentVersion`, `ApplyPreview`, `LineDiff` | **Reaproveitar** | Base do Documenter e modelo para os conjuntos de alterações (D-36). |
| `requirements` | `RequirementService`, `RequirementReview` | **Reaproveitar** | Continua como funcionalidade; pode alimentar o Planner com critérios de aceitação. |
| `chat` | `ChatService`, `Conversation` | **Reaproveitar** | Sem papel no fluxo de tarefas; exposto na API só se a GUI pedir (a decidir com o Frontend). |
| `settings` | `SettingsService`, `SettingDefinition` | **Adaptar** | Ganha as configurações de memória, comandos e servidor; exposto em System → Configuration. |
| `metrics` | `MetricsService`, `UsageEvent`, `DiagnosticExport` | **Reaproveitar** | Eventos da CLI e do fluxo de tarefas entram como novas categorias. |
| `shared` | `ClockConfiguration` | **Reaproveitar** | — |

### 2.2. Demais partes

| Parte | Decisão | Observação |
|---|---|---|
| `docgen-desktop` (JavaFX, 93 testes) | **Congelar**, depois **Remover** (D-28) | Só correções críticas. Sai quando a GUI Web cobrir os fluxos da v0.1. |
| `docgen-ai` (FastAPI, Ollama) | **Reaproveitar** e **estender** | Novas pipelines de agentes; o Python continua sem acesso ao H2. |
| `contracts/engine-api/v1` | **Reaproveitar** | Mudanças compatíveis viram MINOR (1.5…); incompatíveis, `v2`. |
| Migrações Flyway V1–V4 | **Reaproveitar** | Nunca editadas; tudo novo em V5+. |
| `infrastructure/packaging/desktop` | **Adaptar** | Passa a gerar o lançador `docgen` (D-43) e, mais tarde, a servir a GUI empacotada. |
| `infrastructure/packaging/engine`, `security`, `scripts` | **Reaproveitar** | — |
| Workflows do CI | **Adaptar** | Novos módulos e `docs/api/**` nos filtros de caminho; teste da CLI nos 3 SOs. |
| `NoProcessExecutionTest` | **Adaptar** (só se D-35 for aprovada) | Passa a permitir também o executor de comandos permitidos, e nada mais. `test_forbidden_calls.py` não muda: a engine Python nunca executa comandos. |
| Regras do enforcer (proibição de web) | **Adaptar** (D-29) | A proibição sai do pai e fica no `docgen-backend` e na CLI; só o `docgen-api` pode ter Spring Web. |
| ADRs 0001–0010, D-01–D-27 | **Reaproveitar** | Revogação ou substituição registrada em ADR novo, nunca apagando o antigo. |

## 3. Incompatibilidades e como cada uma se resolve

| # | Incompatibilidade | Onde está | Resolução | Decisão |
|---|---|---|---|---|
| I-1 | Interface oficial é JavaFX | ADR 0002, `docgen-desktop` | CLI + GUI Web; desktop congelado | D-28 |
| I-2 | Proibido servidor HTTP | D-01, enforcer no `pom.xml` pai | Spring Web MVC só no `docgen-api`, só no modo servidor, ligado a `127.0.0.1` | D-29 |
| I-3 | Bootstrap fixo em desktop (`web(NONE)`, `headless(false)`) | `DocGenBootstrap` | Modo escolhido pelo ponto de entrada | D-30, D-32 |
| I-4 | H2 em processo único + `SingleInstanceLock` | `platform`, `persistence` | CLI em processo **ou** cliente do servidor ativo; nunca dois processos no banco | D-30 |
| I-5 | "Não executa comandos" (visão §6, T-17, `NoProcessExecutionTest`) | docs + teste | Comandos declarados pelo usuário, sem shell, com aprovação; ou manter a proibição e limitar Executor/Debugger | D-35 |
| I-6 | Escrita limitada a documentos com prévia | `AuthorizedWriter`, ADR 0010 | Conjuntos de alterações com várias escritas, mesmos controles | D-36 |
| I-7 | Nome `tasks` ocupado | `backend.tasks` | Renomear para `concurrency` | D-32 |
| I-8 | "Interface web fora do escopo" | visão e escopo §6 | Atualizar visão na B1 | D-28 |
| I-9 | Empacotamento e CI centrados no desktop | `infrastructure/packaging/desktop`, `java.yml` | Lançador `docgen`; matriz da CLI | D-43 |

**Convivência desktop ↔ CLI durante a migração:** o desktop detém o bloqueio e não publica arquivo
de descoberta. Se o desktop estiver aberto, a CLI encerra com código 4 e a mensagem "o DocGen
desktop está em uso; feche-o para usar a CLI". Não há acesso simultâneo ao banco.

## 4. Estratégia

**Estrangulamento incremental**, sem reescrita:

1. Os módulos novos (`docgen-cli`, `docgen-api`) nascem **ao lado** do desktop e usam os mesmos
   serviços do `docgen-backend`.
2. Cada fase adiciona capacidade nova; nenhuma remove o que funciona antes do substituto estar
   validado.
3. **Migrações só aditivas.** Tabelas e colunas novas em V5+; nenhuma coluna existente é removida
   ou renomeada até a B10.
4. **Mesma pasta de dados e mesmo banco criptografado.** Um usuário da v0.1.0 abre a CLI e vê os
   mesmos projetos, documentos, requisitos e histórico; a primeira execução aplica V5+ com o backup
   automático que já existe (`MigrationBackup`).
5. O desktop é removido **por último** (B10), depois da GUI Web cobrir os fluxos da v0.1.

### 4.1. Etapas e reversão

| Etapa | O que muda | Como reverter |
|---|---|---|
| M1 — Documentos e ADRs (B1) | Só documentação | Reverter o commit |
| M2 — Módulos e renomeações (B2) | `docgen-cli`, `docgen-api`, enforcer, `tasks` → `concurrency`, `ai` → `models` | Reverter o PR; nenhum dado é tocado |
| M3 — Bootstrap por modo (B2) | `DocGenBootstrap` aceita modos; desktop usa `DESKTOP` | Testes do desktop são o critério; reverter o PR |
| M4 — Esquema V5 (B3) | Tabelas de tarefas, aprovações, checkpoints, auditoria | Backup pré-migração restaurável; tabelas novas não afetam as antigas |
| M5 — Servidor (B4) | `docgen serve`, filtro de segurança, SSE | Modo opcional; sem `serve` nada muda |
| M6 — Memória e conhecimento (B5–B6) | V6+, vault opcional | Desconectar o vault; o DocGen não apaga notas do usuário |
| M7 — Agentes e comandos (B7–B8) | Escrita multi-arquivo e, se aprovado, comandos | Desligados por padrão por projeto; aprovação obrigatória |
| M8 — Remoção do desktop (B10) | Sai `docgen-desktop` e o instalador JavaFX | Versão 0.1.x continua disponível nas releases |

## 5. Dependências novas

Versões fixadas pelo BOM do Spring Boot quando ele as gerencia; as demais, fixadas no `pom.xml` pai.
Cada uma entra no `NOTICE` e na revisão de licenças da release.

| Dependência | Módulo | Licença | Justificativa |
|---|---|---|---|
| `info.picocli:picocli` (núcleo, sem o starter Spring) | `docgen-cli` | Apache-2.0 | Exigida pelo pedido; o núcleo evita depender da compatibilidade do starter com o Boot 4 — uma `IFactory` de poucas linhas liga o Picocli ao contexto Spring. |
| Starter Spring Web MVC (nome exato a conferir no BOM do Boot 4.2) | `docgen-api` | Apache-2.0 | API REST e SSE (D-29). Tomcat embarcado, threads virtuais. |
| `spring-boot-starter-validation` | `docgen-api` (e serviços que validam entrada) | Apache-2.0 | Bean Validation, exigido pelo pedido. |
| `com.networknt:json-schema-validator` 3.0.9 (somente teste), com `com.ethlo.time:itu`, `jackson-dataformat-yaml` e `snakeyaml-engine` | `docgen-api` | Apache-2.0 (as quatro) | Teste (b) do D-33: valida as respostas reais e os exemplos do contrato contra os schemas (JSON Schema 2020-12, dialeto OpenAPI 3.1). A linha 3.x usa o Jackson 3 do projeto. Escopo de teste: não vai para o instalador nem para o `NOTICE`. |

**Não entram:** Spring Security (D-31: um filtro próprio cobre token, cookie e `Host`/`Origin`),
springdoc/geradores (D-33), WebSocket (SSE basta, D-34), Lucene ou banco vetorial (D-41),
LangChain/LangGraph (D-37), GraalVM (D-43).

## 6. Riscos

| # | Risco | Prob. | Impacto | Mitigação |
|---|---|---|---|---|
| R-M1 | Partida lenta da CLI (Spring + Flyway + cofre) torna o uso em scripts ruim | Alta | Médio | `--version`/`--help` sem Spring; medir na B2; contexto mínimo por comando; CDS/AOT se passar de ~2 s (D-43); `docgen serve` mantém tudo quente. |
| R-M2 | H2 de processo único gera erros confusos com CLI, servidor e desktop | Média | Alto | Regras da seção 3; mensagens com o que fazer; testes de integração com dois processos. |
| R-M3 | API local atacada pelo navegador (DNS rebinding, CSRF, sites maliciosos) | Média | Alto | Loopback, token, cookie `SameSite=Strict` por código de uso único, validação de `Host`/`Origin`, sem CORS (D-31); testes dedicados na B4. |
| R-M4 | Execução de comandos vira execução arbitrária | Média | Crítico | D-35: lista do usuário, sem shell, sem argumentos vindos do modelo, aprovação, timeout, auditoria. Alternativa segura: manter a proibição. |
| R-M5 | Injeção de prompt por arquivos, memória ou vault altera o comportamento | Alta | Alto | Conteúdo recuperado sempre como dado delimitado; o modelo só propõe; ferramentas e política no Java; testes com conteúdo hostil. |
| R-M6 | Modelos locais pequenos não planejam ou editam bem ([R-02](../planejamento/matriz-de-riscos.md) da v0.1) | Alta | Alto | Saída estruturada validada; tarefas pequenas; recomendação de modelo por hardware; avaliação registrada na B8; falha clara em vez de alteração ruim. |
| R-M7 | Escopo grande para um mantenedor | Alta | Alto | Uma fase por vez; nada declarado antes de pronto; cortar comandos em vez de entregar pela metade. |
| R-M8 | Contrato diverge entre backend e frontend | Média | Alto | OpenAPI como fonte da verdade; testes de conformidade; rascunho marcado; registro de mudanças em `frontend-integration.md`. |
| R-M9 | Vault com sincronização (iCloud, Dropbox, Syncthing) e caminhos do Windows | Média | Médio | Escrita atômica, hash por nota, conflito detectado e nunca sobrescrito; testes com nomes Unicode e caminhos longos. |
| R-M10 | Picocli e Spring Boot 4 | Baixa | Médio | Núcleo do Picocli sem starter; testes da CLI nos 3 SOs. |
| R-M11 | Usuários da v0.1.0 perdem dados na migração | Baixa | Crítico | Migrações aditivas, backup automático, teste de atualização a partir de um banco da v0.1.0. |

## 7. Divisão de responsabilidades com o Frontend

| Área | Dono | Caminhos |
|---|---|---|
| Núcleo, CLI, API, engine, contratos | Backend | `docgen-backend/`, `docgen-cli/`, `docgen-api/`, `docgen-ai/`, `contracts/` |
| Documentação de backend e contrato | Backend | `docs/api/`, `docs/architecture/`, `docs/implementation/` |
| GUI Web | Frontend (Antigravity) | Pasta própria na raiz, nome a combinar (por exemplo `docgen-web/`) — o backend não cria nem altera |
| Desktop legado | Backend (só manutenção) | `docgen-desktop/` |
| Empacotamento da GUI dentro do instalador | Combinado | O backend serve arquivos estáticos de um diretório; o Frontend entrega o build |

O Frontend trabalha a partir de `docs/api/openapi.yaml`. Toda mudança segue o processo do pedido:
atualizar o contrato, explicar o motivo, listar endpoints afetados, atualizar exemplos e avisar o
responsável pelo Frontend.

## 8. Mudanças no CI

- Filtros de caminho do `java.yml` incluem `docgen-cli/**`, `docgen-api/**` e `docs/api/**`.
- Job da CLI nos 3 SOs: `docgen --version`, `init` em pasta temporária, `project add`, `status`
  com saída JSON.
- Teste de atualização: banco gerado pela v0.1.0 migrado para V5+.
- Desktop continua no CI até a remoção.

## 9. Primeiras tarefas após a aprovação

1. Registrar as decisões aprovadas e escrever os ADRs 0011–0013.
2. Atualizar o modelo de ameaças com as fronteiras B7 a B10.
3. Criar `docgen-cli` com `--version`, `--help` e os códigos de saída, sem iniciar o Spring.
4. Bootstrap por modo, com o desktop verde.
5. `docgen init`, `status` e `project add/list/inspect`.
6. Renomear `tasks` → `concurrency`.
7. Filtros de caminho e job da CLI no CI.
8. Rascunho do contrato v0 (System e Projects), se aprovado.
