# DocGen — Roadmap Incremental do Frontend

| Campo | Valor |
|---|---|
| Documento | Plano incremental de implementação da GUI Web local |
| Branch | `frontend` |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Design System](design-system.md), [Integração com API](api-integration.md) |

---

## 1. Estratégia de entrega

A construção do Frontend segue entregas incrementais pequenas, verificáveis e com fronteira explícita entre **integração real** e **modo de demonstração temporário**. Nenhuma etapa é considerada concluída apenas por compilar: cada uma exige tipagem estrita (`tsc --noEmit`), testes automatizados passando e revisão de acessibilidade/estados.

---

## 2. Etapas planejadas

### Etapa 0 — Diagnóstico e especificação técnica
- **Escopo:** inspeção do repositório, avaliação da UI legada (`docgen-desktop`), definição de arquitetura, design system, estratégia de integração com API/SSE e plano incremental.
- **Entregáveis:**
  - `docs/frontend/architecture.md`
  - `docs/frontend/design-system.md`
  - `docs/frontend/api-integration.md`
  - `docs/frontend/implementation-roadmap.md`
- **Critério de pronto:** documentos coerentes com o estado real do repositório e sem contratos inventados como definitivos.

### Etapa 1 — Fundação (`gui/`), Design System, App Shell, Camada HTTP/SSE e Overview
- **Escopo:**
  - Inicialização do projeto Vite + React + TypeScript + Tailwind CSS v4 + TanStack Query + React Router + Lucide Icons + Zod em `gui/`.
  - Implementação dos tokens de design (`styles/tokens.css`, `styles/index.css`) e primitivos base acessíveis (`Button`, `Badge`, `Panel`, `Skeleton`, `ConfirmDialog`, `TaskStateBadge`).
  - Implementação dos componentes de estado de interface (`LoadingState`, `EmptyState`, `ErrorState`, `BackendUnavailableState`, `DemoModeBanner`, `ConnectionStatus`).
  - `AppShell` completo com sidebar nos 4 grupos (`Workspace`, `Engineering`, `Knowledge`, `System`), seletor de projeto ativo, breadcrumbs, barra de status e suporte responsivo.
  - Camada centralizada `services/api/` (`HttpClient`, `ApiError`, registro `live`/`demo`), `services/events/` (`SseClient` com reconexão exponencial e deduplicação) e `services/mocks/` (explicitamente sinalizado em desenvolvimento).
  - Página **Overview** funcional consumindo a camada de serviços, com visualização de projeto atual, projetos registrados, tarefas recentes, execuções em andamento, estado dos 7 agentes, estado da memória (H2 + Obsidian), provedor de IA (Ollama) e atividades recentes.
  - Rotas estruturadas para as demais seções sinalizando claramente o estágio incremental (sem métricas falsas).
  - Suíte inicial de testes com Vitest + React Testing Library cobrindo `HttpClient`, `SseClient`, navegação, estados de UI e `Overview`.
- **Critério de pronto:** `typecheck`, `test` e `build` verdes em `gui/`.

### Etapa 2 — Projects, Tasks e Task Details
- **Escopo:**
  - **Projects:** lista de projetos, formulário validado com Zod para registro de projeto e página de contexto individual (`/projects/:projectId`) com stack identificada, estrutura, estado de análise, informações arquiteturais e histórico.
  - **Tasks:** lista filtrável por projeto, busca e pelos 11 estados oficiais (`CREATED` a `CANCELLED`), contadores reais e navegação rápida.
  - **Task Details (`/tasks/:taskId`):** objetivo, contexto, plano, critérios de aceitação, etapas, agentes envolvidos, arquivos afetados, resultados, problemas, aprovações, histórico e ações de aprovar/cancelar/retomar com diálogo de confirmação explícita.
- **Testes:** filtros, renderização dos 11 estados, fluxo de criação de projeto e confirmação de aprovação/cancelamento.

### Etapa 3 — Executions (SSE ao vivo) e Agents
- **Escopo:**
  - **Executions:** tabela e detalhe de execuções (ID, tarefa relacionada, agente, estado, início, duração, resultado, etapas e viewer de logs técnicos), com atualização em tempo real via `SseClient` (tratamento de reconexão e desconexão sem simulação artificial).
  - **Agents:** painel dos 7 agentes especializados (`Orchestrator`, `Planner`, `Executor`, `Reviewer`, `Debugger`, `Documenter`, `Memory Agent`) mostrando responsabilidade, disponibilidade, estado real, atividade atual, último resultado e histórico.
- **Testes:** reconexão/deduplicação SSE, atualização reativa da lista de execuções e validação de que agentes ociosos nunca são exibidos como ativos.

### Etapa 4 — Reviews, Architecture e Documentation
- **Escopo:**
  - **Reviews:** resumo, critérios avaliados, lista de problemas com hierarquia clara (`CRITICAL`, `WARNING`, `OBSERVATION`), arquivos relacionados, recomendações e veredito.
  - **Architecture:** visão estrutural de componentes, módulos, dependências, relacionamentos e tecnologias baseada estritamente em dados reais do projeto.
  - **Documentation:** listagem, busca, navegação, referências, data de atualização e renderizador `SafeMarkdown` (sem execução de scripts, sem carregamento de imagens externas, sem edição direta sem endpoint suportado).
- **Testes:** sanitização/bloqueio de conteúdo não confiável no `SafeMarkdown`, hierarquia de severidade e empty states para projetos sem análise.

### Etapa 5 — Memory (H2 + Obsidian), Models e Settings
- **Escopo:**
  - **Memory:** painel completo distinguindo explicitamente memória operacional (H2) e memória externa em Markdown (Obsidian — opcional), estado da conexão e caminho do vault, estado da indexação, fluxos de conectar/desconectar vault, categorias, memórias globais vs. por projeto, decisões técnicas, busca e leitura de notas (edição/exclusão condicionada a permissão explícita da API).
  - **Models:** gerenciamento de provedor local (`Ollama`) via Backend — disponibilidade, conexão, modelos disponíveis, modelo selecionado e configuração.
  - **Settings:** configurações categorizadas (Geral, Projetos, Memória, Modelos, Agentes, Interface, Sistema), sem armazenamento indevido de dados sensíveis no navegador.
- **Testes:** fluxo conectar/desconectar Obsidian, distinção visual H2 vs. Obsidian, indisponibilidade do Ollama sem travar demais telas.

### Etapa 6 — Alinhamento ao OpenAPI oficial e Testes E2E (Playwright)
- **Escopo:**
  - Alinhamento final de tipos, validadores Zod, endpoints REST e nomes de eventos SSE com `docs/api/openapi.yaml`, `docs/api/api-conventions.md` e `docs/api/frontend-integration.md`.
  - Remoção de qualquer fallback simulado em caminhos de produção.
  - Suíte Playwright cobrindo os fluxos ponta a ponta principais (navegação, aprovação de tarefa, acompanhamento de execução, gerenciamento de memória e tratamento de backend indisponível).
  - Verificação de acessibilidade (teclado, contraste, ARIA) e responsividade.

### Etapa 7 — Integração ao vivo com o servidor B4 (`0.2.0-draft`)
- **Escopo:**
  - Sincronização da branch `frontend` com `main` (incluindo `docs/api/` `0.2.0-draft` e `docgen serve`).
  - Sessão provisória de desenvolvimento (`frontend-integration.md` §2.1) exclusivamente no proxy Node do Vite (`gui/dev/serverDiscovery.ts` + `gui/vite.config.ts`) com proteção DNS rebinding (`allowedHosts`), passthrough de `Sec-Fetch-Site` e flush imediato de headers `text/event-stream`.
  - CRUD completo de projetos em `ProjectDetailPage` (`PATCH` renomear / `repositoryWriteAllowed`, `DELETE` com `ConfirmDialog` e tratamento `409 TASK_ACTIVE`) e painel estruturado de inspeção do File Guardian (`includedFiles`, `includedBytes`, `excludedPathsTotal`).
  - Adequação às regras de `0.2.0-draft`: fallback limpo para `GET /agents` (`404` `x-status: planned` até B7), busca por `idPrefix`, preferência por `Plan.version`, validação de caracteres de controle/bidi em `RejectionDecision.comment`, `RESUME_CONFLICT` e resync SSE após reconexão.
  - Validação ponta a ponta ao vivo contra o servidor Java B4 real (`docgen serve --port 0`).

### Etapa 8 — Integração ao vivo com B5 (Memory), B6 (Architecture/Snippets) e B7.1 (Agents/Tasks — `0.5.0-draft`)
- **Escopo:**
  - **Memory (B5 `0.3.0-draft`):** integração ao vivo com `GET /memory`, `PUT|DELETE /memory/vault` (com `includedFolders` somente leitura e opt-in explícito `exportInternalNotes`), `POST /memory/vault/sync` (`SyncReport`), `GET /memory/search` (BM25), `GET|POST /memory/notes` (criação de notas respeitando escopos Global/Projeto/Operacional e mesclagem de escopo `GLOBAL + PROJECT`), `PATCH /memory/notes/{id}` com `baseHash` SHA-256 e recuperação de `409 NOTE_CONFLICT`, além de aprovação e recusa de propostas (`PROPOSED`).
  - **Architecture & Snippets (B6 `0.4.0-draft`):** integração ao vivo com `GET /projects/{id}/architecture` (incluindo botão explícito `Recompute Map` `?refresh=true`, avisos `stale`/`truncated`/`partial`/`error`, linguagens, entry points e `AnalysisSummary`), dependências sob demanda por módulo (`GET .../dependencies?module=...`) e busca BM25 de trechos de código (`GET .../snippets` com texto não confiável seguro e `[REDACTED]`).
  - **Tasks & Agents (B7.1 `0.5.0-draft`):** criação de tarefas via `POST /tasks` (`CreateTaskDialog` com suporte a `model` opcional e recuperação de `409 MODEL_NOT_CHOSEN`), painel `Agent Activity` (`GET /tasks/{id}/activity` revalidado ao vivo por eventos SSE `agent.activity`/`tool.result`), diferenciação visual de riscos `[DocGen]` conferidos pelo Java e listagem ao vivo de `GET /agents` (`Orchestrator` e `Planner`) sem fabricar agentes pendentes.
  - Validação ponta a ponta ao vivo contra o servidor Java B7.1 real (`docgen serve --port 0`, contrato `0.5.0-draft`).

### Etapa 9 — Aprovação humana contextualizada (`P1-01` / `P1-02`), compatibilidade `0.6.0`/`0.7.0` (`P2-01`), comunicação de pré-aprovações (`P2-02`) e Revisões por tarefa
- **Escopo:**
  - **P1-01 — Aprovações contextualizadas, integridade de diffs e fail-closed (`PLAN` vs. `OPERATION`):**
    - Consulta obrigatória de `GET /api/v1/tasks/{taskId}/operations/{number}` antes de habilitar decisões em operações (`gcTime: 0`, sem persistir/logar diffs).
    - Fluxos dedicados e textos inequívocos para `PLAN`, `CHANGE_SET` (exclusivamente `CREATE`/`MODIFY` com diffs ordenados 1-para-1, contadores e avisos do DocGen), `DELETION` (exclusivamente `DELETE` com diffs ordenados 1-para-1 e ênfase destrutiva dedicada), `COMMAND` (linha e vetor de argumentos somente leitura, timeout, contexto e `outputCut` restrito à saída de comando) e `CORRECTION` (origem `VERIFICATION` vs. `REVIEW`, causa, título, descrição, arquivos relacionados, explicação de etapa adicional sem diff imediato e consequências da recusa).
    - Bloqueio fail-closed (`INCONSISTENT_OPERATION`) com opção de recarga (`Reload Operation Details`) quando `diffs[]` estiver ausente, vazio para arquivos afetados, com contagem divergente, caminhos/ordem inconsistentes, ações contraditórias com `Operation.kind` ou diff textual vazio/apenas espaços quando `added > 0` ou `removed > 0` (preservando arquivos legitimamente vazios com `added === 0 && removed === 0`).
    - Bloqueio fail-closed para tipos desconhecidos (`Operation.kind` futuro), falhas de carregamento e metadados obrigatórios ausentes (sem fabricar `kind: 'PLAN'` ou `version: 1`).
  - **P1-02 — Identidade integral na confirmação humana:**
    - Snapshot imutável (`ApprovalTarget`) vinculando `taskId`, conexão/modo do workspace (`baseUrl`, `dataMode`), versão e, em operações, `operationId`, `executionId`, `operationKind` e digest em memória não reversível do conteúdo autorizado.
    - Revalidação contínua (inclusive imediatamente antes do envio HTTP) e fechamento automático em mudança de rota/workspace, impedindo reaproveitamento entre tarefas distintas com mesma versão/número ou envio após falha/cancelamento.
    - Proteção síncrona contra submissões duplicadas e recarga automática em `409 APPROVAL_OUTDATED` / `INVALID_STATE`.
  - **P2-01 — Compatibilidade `0.6.0-draft` / `0.7.0-draft` e Revisões por tarefa:**
    - `TaskOperationSchema` aceita ausência de `correction` em servidores `0.6.0-draft` (normalizando para `null`) mantendo exigência estrita para operações `CORRECTION` da `0.7.0-draft`.
    - Migração definitiva de `/api/v1/reviews` para `GET /api/v1/tasks/{taskId}/reviews`, `GET /api/v1/tasks/{taskId}/reviews/{number}` e `POST /api/v1/tasks/{taskId}/reviews`, com identidade composta `(taskId, number)`, aviso explícito quando servidores `0.6.0-draft` retornam `404` (sem dados simulados), distinção visual entre achados `DOCGEN` e `MODEL`, estados `RUNNING`/`FAILED` ("Not reviewed") e atualização reativa via SSE `review.finished`.
  - **P2-02 — Comunicação precisa sobre comandos pré-aprovados:**
    - Painéis e diálogos de `PLAN` e `CORRECTION` esclarecem que alterações/exclusões de arquivos requerem aprovação individual e que comandos declarados seguem a política de autorização configurada pelo usuário, incluindo comandos já pré-aprovados.
  - **Compatibilidade complementar (`0.6.0-draft` / `0.7.0-draft`):** `ExecutionStep.origin` (`PLAN`/`DOCUMENTATION`/`CORRECTION`), crescimento dinâmico de `Task.progress.totalSteps`, falhas recuperáveis (`ROLLBACK_INCOMPLETE`, `VALIDATION_FAILED`, `ITERATION_LIMIT`), todos os 7 agentes/10 capacidades e eventos SSE `review.finished`, `analysis.state_changed`, `memory.note_changed` e `memory.status_changed`.

### Etapa 10 — Fechamento integral do contrato OpenAPI `0.7.0-draft` (Execução, Recuperação, Histórico de Operações, Comandos Somente Leitura, Análises de IA e Revisões Independentes)
- **Escopo:**
  - **Execução, recuperação e histórico de operações em `TaskDetailPage` (incl. P1-01 Rodadas 1 e 2):**
    - Ações explícitas de `POST /api/v1/tasks/{taskId}/execute` (com recuperação dedicada de `409 WRITE_NOT_ALLOWED` vinculada ao contexto imutável `lifecycleGuard.ts`, divulgação de escopo em nível de projeto, revalidação autoritativa `GET /projects/{id}` → `GET /tasks/{id}` imediatamente antes do `PATCH` e novamente antes do `POST /execute`, proteção contra respostas `getTask` atrasadas, detecção de eventos SSE durante consultas pendentes, lock por token + `AbortController` seguro contra unmount/troca de rota/conexão, sondagem de resultados incertos em timeout de `PATCH` sem autoexecução e tratamento de sucesso parcial sem revogação automática), `POST /api/v1/tasks/{taskId}/replan` e `POST /api/v1/tasks/{taskId}/debug`, todas condicionadas a `allowedActions`.
    - Alerta de destaque para `ROLLBACK_INCOMPLETE` com `failure.message` completo e banner dedicado para `409 RESUME_CONFLICT`.
    - Novo painel `TaskOperationsHistorySection` listando `GET /api/v1/tasks/{taskId}/operations` com inspeção sob demanda (`GET /api/v1/tasks/{taskId}/operations/{number}`), atribuição fiel de `comment` (`REJECTED` = usuário; demais status = nota do DocGen) e aviso explícito de que `exitCode === 0` não garante validade sobre edições posteriores.
  - **Migração completa, paginação e sincronização de logs em `ExecutionsPage` / `ExecutionDetailPage` (incl. P2-01 e P2-02):**
    - Remoção definitiva da chamada legada `GET /api/v1/executions`; consulta direta via `GET /api/v1/tasks/{taskId}` + `GET /api/v1/tasks/{taskId}/executions` para filtro `?taskId=` (sem varredura de páginas) e paginação por cursor `nextCursor` na visão global (limite OpenAPI, proteção contra loops, concorrência limitada `<= 6`, deduplicação e banner de histórico parcial + `Load More History`).
    - Detalhe via `GET /api/v1/executions/{executionId}` + `GET /api/v1/executions/{executionId}/log`, exibindo `Run #N`, `Plan vM`, `ExecutionStep.origin` (`PLAN`/`DOCUMENTATION`/`CORRECTION`), `step.files[]` e números `#sequence`.
    - Sincronização REST/SSE autoritativa por `sequence` (`useSynchronizedExecutionLogs` + `executionLogModel.ts`): eventos `execution.log` acionam pull incremental coalescido (`?after=<lastSequence>&limit=500`) com dreno multipágina (`> 500` linhas), zero duplicatas REST/SSE, preservação de mensagens repetidas com sequências distintas, recuperação em reconexão/`stream.reset` e erro não destrutivo com `Retry`.
  - **Comandos de projeto somente leitura em `ProjectDetailPage`:**
    - Novo painel `ProjectCommandsSection` consumindo `GET /api/v1/projects/{projectId}/commands`, exibindo status (`enabled`), comandos (`line` somente leitura), timeout, `verification` e `preapproved`, com aviso explícito de que alterações são exclusivas da CLI (`403 TOKEN_REQUIRED`) e zero controles de escrita na GUI.
  - **Análises arquiteturais de IA, recuperação de polling e auditoria completa de privacidade em `ArchitecturePage` (incl. P2-03, P2-04 e P3-01):**
    - Painel `ProjectAnalysesSection` consumindo `GET/POST /api/v1/projects/{projectId}/analyses`, `GET .../analyses/{analysisId}` (polling de 1,5s enquanto `PENDING`/`RUNNING` + SSE `analysis.state_changed`) e `POST .../analyses/{analysisId}/cancel`, com sincronização determinística e monotônica de estados terminais (`SUCCEEDED`, `FAILED`, `CANCELLED`) sem depender de SSE, recuperação automática de falhas transitórias via backoff limitado (`1,5s → 3s → 6s → 12s → 30s`, `Retry-After`, ressincronização em reconexão SSE e recuperação manual sem sobrescrever relatórios históricos ou mascarar falhas como `FAILED`), parada imediata em erros definitivos (`400`/`401`/`403`/`404`/`422`/schema), foco automático em `409 INVALID_STATE` e fallback `"working"` para `progress.stage` desconhecido.
    - Novo componente `AnalysisPrivacyAudit` expondo integralmente `report.context.included` (`path`, `bytes`, `redactions`) e `report.context.excluded` (`path`, `reason`) com controles acessíveis de expansão/`Show all`, distinção explícita entre truncamento de backend e recolhimento na GUI e renderização estrita como texto não confiável.
  - **Validação ao vivo contra backend Java B7.3 real (`0.7.0-draft`, `origin/main` `41f1672`):** 6/6 verificações aprovadas (incl. `GET /projects/{id}/commands` com comando real declarado via CLI, `GET /projects/{id}/analyses`, `GET /tasks/{id}/operations`, `ExecutionsPage` sem 404 em `/api/v1/executions` e zero respostas inesperadas 4xx/5xx).

### Etapa 11 — Qualidade, Integração Contínua e Confiabilidade do Frontend
- **Status:** **Implementada — aguardando revisão independente e merge** (PR `#70`, branch `frontend`).
- **Escopo (exclusivamente qualidade, CI, segurança de dependências e confiabilidade, sem alteração de telas, contratos OpenAPI ou backend):**
  - **Workflow dedicado `.github/workflows/frontend.yml`:** acionado em alterações de `gui/**`, `.github/workflows/frontend.yml` e `docs/api/**` (`pull_request`, `push` em `main` e `workflow_dispatch`), seguindo as práticas do repositório (`permissions: contents: read`, actions fixadas por SHA completo, `persist-credentials: false`, cache de npm e Playwright, `concurrency` com cancelamento de execuções obsoletas e `timeout-minutes` por job).
  - **Matriz multiplataforma, compatibilidade de Node e auditoria portátil de dependências (`AC-07`, `AC-14`, `P1-01`, `P2-04`):**
    - Job `verify` em `ubuntu-latest`, `windows-latest` e `macos-latest` com **Node 22 LTS** + validação adicional com **Node 24 LTS** em `ubuntu-latest` (`engines.node: "^22.13.0 || >=24.0.0"`), incluindo etapa dedicada `npm run audit:deps` no runner `windows-latest`.
    - Job `e2e` em `ubuntu-latest` executando os **11 testes Playwright** (explicitamente divididos em **6 fluxos dev-demo** em `127.0.0.1:4174` via `e2e/workspace-flows.spec.ts` e **5 testes de bundle de produção estrito** em `127.0.0.1:4175` via `e2e/live-backend.spec.ts`, ambos contra HTTP/SSE simulado sem Ollama).
    - Job dedicado `audit` (`ubuntu-latest`, Node 22) executando `npm run audit:deps`, `npm audit --omit=dev --audit-level=high` e `npm audit --audit-level=high`. O script `gui/scripts/runNpmAudit.mjs` resolve e invoca `npm-cli.js` diretamente via `process.execPath` (`shell: false`, sem chamar `npm.cmd`, eliminando `spawnSync npm.cmd EINVAL` no Windows e suportando caminhos com espaços em Windows, Linux e macOS tanto via `npm run audit:deps` quanto via `node scripts/runNpmAudit.mjs`), distingue produção vs. árvore completa, diferencia falhas operacionais/timeout/sinal/código de saída anormal (código `2`) de vulnerabilidades bloqueantes (código `1`) e publica apenas contagens no `$GITHUB_STEP_SUMMARY`.
    - Atualizações autorizadas para eliminar todas as 10 vulnerabilidades identificadas na 1ª revisão do PR `#70` (`0 critical, 0 high, 0 moderate, 0 low` tanto em `--omit=dev` quanto completo): `vitest@4.1.12` + `@vitest/coverage-v8@4.1.12` (pareamento exato, removendo `tinypool` e `glob@10.5.0`), `jsdom@29.1.1` (resolvendo `parse5@8.1.1`) e migração controlada de produção `zod@3.25.76 → 4.6.7` (versão única dedupada, acompanhada de `zodMigration.test.ts` preservando todos os contratos `0.6.0`/`0.7.0-draft`; impacto no chunk `vendor-validation`: `54,23 kB` / `12,36 kB` gzip → `94,32 kB` / `26,79 kB` gzip, `+14,43 kB` comprimido, mantido `index-*.js` em `361,81 kB` / `106,81 kB` gzip).
  - **ESLint 10 (`gui/eslint.config.js`):** lint estrito (`--max-warnings 0`) com TypeScript (`typescript-eslint`), React 19 (`eslint-plugin-react-x`, `eslint-plugin-react-dom` com proibição de `dangerouslySetInnerHTML`/`javascript:` URLs), React Hooks (`eslint-plugin-react-hooks`) e React Refresh.
  - **Isolamento estrutural de produção e preview em três camadas (`P1-02`, `P2-01`, `P2-02`, `P2-03`, `AC-11`, `AC-12`, `AC-16`):**
    1. **Camada 1 (ESLint):** bloqueio de importações estáticas e dinâmicas de `services/mocks/**`, `dev/**`, `serverDiscovery` e `demoClientBridge` (permitindo apenas a borda controlada em `docgenClient.ts`).
    2. **Camada 2 (Vite/Rollup — `gui/dev/productionIsolationPlugin.ts` + `gui/vite.config.ts`):** `readServerDiscovery()` e o proxy local de desenvolvimento são inicializados **exclusivamente** quando `command === 'serve' && !isPreview` (tanto `vite build` quanto `vite preview` jamais leem `runtime/server.json`, tokens locais ou diretório de dados do usuário, nem herdam proxy autenticado); `DemoDocGenClient` extraído para `gui/src/services/mocks/demoClient.ts` e substituído por stub **exclusivamente** quando o importador **e** o destino correspondem exatamente aos caminhos canônicos POSIX/Windows dentro de `guiRoot` (sem `endsWith()`); inspeção de `moduleIds`, chunks e sourcemaps em `generateBundle`.
    3. **Camada 3 (`gui/scripts/auditBundle.mjs` — `npm run verify:bundle`):** descoberta via `lstatSync` (recusando symlinks e entradas especiais), classificação por conteúdo de **100% dos arquivos** em `gui/dist/` (sem lista fechada de extensões textuais; binários legítimos aceitos somente quando extensão e assinatura *magic bytes* coincidem; demais arquivos UTF-8 sem NUL auditados como texto independentemente da extensão; binários desconhecidos, arquivos ilegíveis e materiais privados `.key`/`.p12`/`.pfx`/`.npmrc`/PEM privado reprovados explicitamente), bloqueio de dados demo, marcadores de proxy/desenvolvimento, sourcemaps externos/inline e padrões literais de credenciais com padrões separados deduplicados por intervalo (`Authorization: Bearer ...` completo em texto/strings JS/JSON/minificado, objetos JS/JSON, `Headers.set`/`append`, tuplas de header e prefixos `gh*`/`sk-*-`/`AIza`), preservando construções dinâmicas legítimas (`Bearer ${token}`, `"Bearer " + token`) e sem ecoar segredos brutos.
  - **Portabilidade multiplataforma (`AC-15`):** `npm run dev:demo` via `gui/scripts/devDemo.mjs` (sem atribuição inline POSIX), `npm run audit:deps` via `process.execPath` + `npm-cli.js`, `webServer.env` nativo em `gui/playwright.config.ts` e junção de caminhos independente de SO em `gui/dev/serverDiscovery.ts`.
  - **Relatórios sanitizados, cobertura V8, dados exclusivamente sintéticos e política segura de artefatos (`P1-03`, `P2-03`, `P2-04`, `AC-06`, `AC-17`):** cobertura V8 (`@vitest/coverage-v8@4.1.12`, usando instrumentação AST `ast-v8-to-istanbul` sobre linhas/instruções/funções/ramos reais sem exclusões artificiais: `81,43%` lines, `80,79%` statements, `77,35%` functions, `71,49%` branches), resumo quantitativo sanitizado (`gui/scripts/writeCiSummary.mjs`) computando arquivos físicos diretamente de `raw.testResults` (separando `Test files` de `Test suites` recursivas, sinalizando relatórios ausentes/malformados/sem asserções e rastreando as 6 suítes de segurança/isolamento), `coverage-summary.json` numérico e artefatos de diagnóstico (`vitest-junit.xml`, relatório/traces/screenshots do Playwright em ambiente puramente sintético) publicados apenas em falhas (`if: failure()`, retenção de 7 dias, caminhos explicitamente selecionados). Todas as fixtures de teste utilizam dados exclusivamente sintéticos; eventuais falsos positivos históricos em scanners de segredos seguem exclusivamente triagem individual por fingerprint em `.gitleaksignore` com justificativa em `infrastructure/security/README.md`.

#### Tabela individual de critérios de aceite — Etapa 11 (`AC-01` a `AC-18`)

| ID | Critério de aceite | Método de verificação | Evidência verificável | Situação |
|---|---|---|---|---|
| **AC-01** | Workflow `.github/workflows/frontend.yml` dedicado, acionado por alterações em `gui/**`, no próprio workflow e em `docs/api/**`. | Inspeção do YAML e execução real no GitHub Actions do PR `#70`. | `.github/workflows/frontend.yml` (`pull_request`, `push: [main]`, `workflow_dispatch`). | Implementada — aguardando revisão independente e merge |
| **AC-02** | Instalação reproduzível via `npm ci` utilizando `gui/package-lock.json` travado, sem `--legacy-peer-deps` ou `--force`. | Execução de `npm ci` local e nos 6 jobs do CI (`verify` ×4, `e2e`, `audit`). | `gui/package-lock.json` validado com `npm ci` (0 vulnerabilidades). | Implementada — aguardando revisão independente e merge |
| **AC-03** | ESLint 10 com suporte a TypeScript, React 19, React Hooks e regras de segurança DOM/isolamento (`--max-warnings 0`). | `npm run lint` + `dev/eslintIsolation.test.ts` (4 testes). | `gui/eslint.config.js`; 0 erros e 0 avisos no CI. | Implementada — aguardando revisão independente e merge |
| **AC-04** | Automação no CI de lint, typecheck, Vitest, testes de contrato, build de produção, auditoria do bundle, auditoria npm e Playwright E2E. | Execução dos jobs `verify`, `e2e` e `audit` em `.github/workflows/frontend.yml`. | Todos os 6 jobs do `frontend.yml` e `security / scan` verdes no PR `#70`. | Implementada — aguardando revisão independente e merge |
| **AC-05** | Verificação automatizada de ausência de módulos dev/demo, sourcemaps e credenciais literais no bundle de produção. | `npm run verify:bundle` + `scripts/auditBundle.test.ts` (31 testes, B01–B48). | `BUNDLE_AUDIT_PASS: discovered=28 textScanned=28 binaries=0 skipped=0 unreadable=0 jsChunks=25 violations=0`. | Implementada — aguardando revisão independente e merge |
| **AC-06** | Relatórios de testes e cobertura V8 com artefatos de diagnóstico apenas em falha e sem exposição de segredos. | `writeCiSummary.mjs` + `scripts/writeCiSummary.test.ts` (10 testes, S01–S15) + inspeção de artefatos no CI. | `Test files` físicos via `raw.testResults` separados de `Test suites`; cobertura V8 (`81,43%` lines) publicada apenas em JSON numérico. | Implementada — aguardando revisão independente e merge |
| **AC-07** | Execução multiplataforma equilibrada (Linux, Windows e macOS no `verify`; Linux Chromium no `e2e`; `audit:deps` validado em Ubuntu e Windows). | Matriz `verify` (Ubuntu/Windows/macOS Node 22 + Ubuntu Node 24), `e2e` e `audit`. | Logs verdes nos 4 ambientes do job `verify` (incl. `npm run audit:deps` no Windows), `e2e` e `audit`. | Implementada — aguardando revisão independente e merge |
| **AC-08** | Governança de GitHub Actions: permissões mínimas, SHAs fixados, `persist-credentials: false`, cache, `concurrency` e `timeout-minutes`. | Revisão de `.github/workflows/frontend.yml` comparada aos workflows existentes. | `permissions: contents: read`, SHAs de 40 caracteres, timeouts 10–20 min, retenção de 7 dias. | Implementada — aguardando revisão independente e merge |
| **AC-09** | Preservação integral dos 215 testes Vitest originais, dos 28 testes de contrato e dos 11 testes Playwright E2E, ampliando cobertura. | `npm test`, `npm run test:contract` e `npm run test:e2e`. | 287 testes Vitest em 35 arquivos (incl. 28 contrato + 8 migração Zod 4 + 67 CI/segurança/isolamento) + 11 Playwright E2E. | Implementada — aguardando revisão independente e merge |
| **AC-10** | Documentação e roadmap do frontend atualizados com critérios reais, limitações explícitas e status honesto. | Revisão de `docs/frontend/implementation-roadmap.md` e `docs/frontend/api-integration.md`. | Tabela individual `AC-01`–`AC-18`, divisão real Playwright 6+5, impacto Zod 4 e política npm documentados. | Implementada — aguardando revisão independente e merge |
| **AC-11** | Auditoria do bundle reprova o baseline anterior (`2a04def`) com marcadores demo e aprova o bundle corrigido. | Execução controlada de `auditBundle.mjs --dir` sobre builds isolados de `2a04def` e HEAD. | `2a04def`: FAIL (3 regras / 68 ocorrências em `index-BjgPerYL.js`); HEAD: PASS (`violations=0`). | Implementada — aguardando revisão independente e merge |
| **AC-12** | Build de produção e `vite preview` independentes de `runtime/server.json`, tokens locais e proxy dev. | `dev/productionIsolation.test.ts` (7 testes) + `dev/previewIsolation.test.ts` (2 testes, incl. servidor real `vite preview`). | `isDevServer = command === 'serve' && !isPreview`; zero vazamento de token sintético em build e preview. | Implementada — aguardando revisão independente e merge |
| **AC-13** | Autotestes de auditoria e isolamento em `dev/` e `scripts/` descobertos e executados automaticamente no Vitest e no CI. | `gui/vitest.config.ts` (`src/`, `dev/`, `scripts/`), `gui/tsconfig.node.json` e tabela no resumo do CI. | 7 arquivos de CI/segurança/isolamento (`67` testes) executados em todos os ambientes do CI. | Implementada — aguardando revisão independente e merge |
| **AC-14** | Compatibilidade validada com Node 22 LTS e Node 24 LTS, respeitando requisitos reais das dependências. | `engines.node: "^22.13.0 || >=24.0.0"` + jobs CI em Node 22 e Node 24. | Jobs `verify (ubuntu-latest, Node 22)` e `verify (ubuntu-latest, Node 24)` verdes. | Implementada — aguardando revisão independente e merge |
| **AC-15** | Scripts `npm run dev:demo`, `npm run audit:deps` e configuração Playwright portáveis entre Linux, Windows e macOS. | `gui/scripts/devDemo.mjs`, `gui/scripts/runNpmAudit.mjs` (`process.execPath` + `npm-cli.js`, N01–N25), `playwright.config.ts` e CI Windows/macOS/Linux. | Sem atribuições inline POSIX nem `spawnSync('npm.cmd')`; CI verde nos 3 sistemas operacionais. | Implementada — aguardando revisão independente e merge |
| **AC-16** | Verificação estrutural (ESLint + Rollup com caminho canônico exato) e textual/binária complementar sobre `dist/`. | `eslintIsolation.test.ts`, `productionIsolation.test.ts` (R01–R17) e `auditBundle.test.ts` (B01–B48). | Sem `endsWith()` no plugin Rollup; 100% dos arquivos em `dist/` classificados por conteúdo, cobrindo headers `Authorization` completos. | Implementada — aguardando revisão independente e merge |
| **AC-17** | Política segura de artefatos de diagnóstico (somente dados sintéticos, caminhos selecionados, retenção de 7 dias, sem segredos). | `.github/workflows/frontend.yml` + `scripts/writeCiSummary.test.ts` (S13) + `scripts/runNpmAudit.test.ts` (N22). | Em sucesso, apenas `frontend-coverage-summary-node22`; diagnósticos apenas em `if: failure()`. | Implementada — aguardando revisão independente e merge |
| **AC-18** | Evidências verificáveis de licenças, vulnerabilidades npm (0 alertas) e SHAs das GitHub Actions. | Auditoria comparativa `npm audit` (`2a04def` vs `c4c0b00` vs HEAD), análise do lockfile e job `audit`. | 0 vulnerabilidades (`--omit=dev` e completo), todas as dependências diretas MIT/Apache-2.0/ISC e SHAs fixados. | Implementada — aguardando revisão independente e merge |

---

## 3. Matriz de acompanhamento (Implementação vs. Contrato vs. Simulação vs. Backend Real)

| Domínio | Etapa alvo | Estado atual | Nível de validação atual |
|---|---|---|---|
| Design System, Shell & Acessibilidade | Etapas 1 / 6 | Concluído | Local (UI), skip-link, Escape drawer, modais responsivos; validado em Vitest + Playwright |
| Session Auth, Dev Proxy & Preview Isolation (`§1` / `§2.1`) | Etapas 6 / 7 / 11 | Implementada — aguardando revisão independente e merge (Etapa 11) | **Validado ao vivo contra B7.3 real (`0.7.0-draft`)** + isolamento de `runtime/server.json` e proxy estritamente a `command === 'serve' && !isPreview` validado por build real e servidor `vite preview` real com dados sintéticos |
| Overview & System Status | Etapas 1 / 6–10 | Concluído | **Validado ao vivo contra B7.3 real (`0.7.0-draft`)** (`GET /system/status`, `/system/version`, `/projects`, `/tasks`, `/agents`) |
| Projects (CRUD + File Guardian + Read-Only Commands) | Etapas 2 / 6–10 | Concluído | **Validado ao vivo contra B7.3 real (`0.7.0-draft`)** (`GET\|POST /projects`, `GET\|PATCH\|DELETE /projects/{id}`, `/inspection`, `GET /projects/{id}/commands` somente leitura) |
| Tasks, Operations, Execution, Recovery & Human Approvals | Etapas 2 / 6–10 | Concluído | **Validado em unitários (43), componentes (66), contrato `0.6.0`/`0.7.0` (28) e E2E HTTP simulado**; criação/leitura de tarefa e `/operations` validados ao vivo contra B7.3 real; fluxos gerados por LLM/Ollama pendentes de modelo local |
| Agents | Etapas 3 / 6–10 | Concluído | **Validado ao vivo contra B7.3 real (`0.7.0-draft`)** (`GET /agents` retornando todos os 7 agentes reais e 10 capacidades) |
| Reviews (`P2-01`) | Etapas 4 / 9–10 | Concluído | **Validado em contrato (`0.7.0` + `404` em `0.6.0`), componentes (6) e E2E simulado**; `GET /tasks/{id}/reviews` validado ao vivo contra B7.3 real; revisão completa com achados do `Reviewer` pendente de execução com Ollama |
| Architecture, Snippets, AI Analyses, Polling Recovery & Privacy Audit (`0.7.0-draft`) | Etapas 4 / 8 / 10 | Concluído | **Validado ao vivo contra B7.3 real (`0.7.0-draft`)** (`GET /architecture(?refresh=true)`, `/dependencies`, `/snippets` BM25, `GET /analyses`) + unitários (4) + componentes (18) + E2E simulado; disparo/cancelamento real `POST /analyses` pendente de Ollama |
| Memory (H2 + Obsidian Vault + Proposals) | Etapas 5 / 8–10 | Concluído | **Validado ao vivo (B5 + contrato SSE `0.7.0-draft`)** (`GET /memory`, `PUT\|DELETE /memory/vault`, `POST /memory/vault/sync`, `GET /memory/search`, `GET\|POST\|PATCH /memory/notes`, `approve`/`reject`, eventos `memory.*`) |
| Executions, Pagination & REST/SSE Log Sync (`0.7.0-draft`) | Etapas 3 / 6–10 | Concluído | **Migrado integralmente e validado ao vivo contra B7.3 real** (`GET /tasks/{id}/executions`, paginação por `nextCursor`, consulta direta por `taskId`, `GET /executions/{id}`, `/log?after=` autoritativo por `sequence`, zero chamadas a `/api/v1/executions`) |
| Documentation | Etapa 4 | Concluído | `SafeMarkdown` (D-13, validado em Vitest + Playwright) + cliente `live` pronto sobre proposta REST (aguardando B8) |
| Models (Ollama via Backend) | Etapa 5 | Concluído | Provedor local exclusivamente via Backend; cliente `live` aguardando fase B8 / `demo` explícito em dev |
| Settings | Etapa 5 | Concluído | 7 categorias, zero segredos no browser; cliente `live` aguardando fase B8 / `demo` explícito em dev |
| Qualidade, CI Multiplataforma, Auditoria npm & Isolamento do Bundle | Etapa 11 | **Implementada — aguardando revisão independente e merge** | **`.github/workflows/frontend.yml`** (Linux/Windows/macOS Node 22 + Ubuntu Node 24 + Playwright E2E Chromium + job dedicado `audit` e verificação Windows de `npm run audit:deps` com 0 vulnerabilidades npm), **ESLint 10** (0 erros/avisos), isolamento em 3 camadas (ESLint + Rollup canônico exato + `verify:bundle` por conteúdo + isolamento de `vite preview`), Zod 4.6.7, cobertura V8 AST (`81,43%` lines) e política segura de artefatos |
| Suítes Automatizadas (Vitest + Playwright + Smoke Real B7.3) | Etapas 6–11 | **Implementada — aguardando revisão independente e merge** | **287 testes Vitest/RTL** em **35 arquivos** (73 unitários de domínio/API incl. 8 migração Zod 4, 67 autotestes de CI/segurança/isolamento, 119 componentes, 28 contrato `0.6.0`/`0.7.0-draft`) + **11 testes Playwright E2E simulados** (**6 dev-demo `:4174`** + **5 bundle de produção estrito `:4175`**) + **6/6 verificações Stage 10 ao vivo contra B7.3 real** (sem Ollama) |


