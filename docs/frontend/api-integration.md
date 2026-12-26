# DocGen — Integração com a API do Backend

| Campo | Valor |
|---|---|
| Documento | Camada de comunicação HTTP/SSE e mapeamento de contratos |
| Status | **Cobertura integral do contrato publicado `0.7.0-draft` (B7.3, integrado em `main`) mantendo compatibilidade retroativa com `0.6.0-draft` (B7.2)** |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Design System](design-system.md), [Roadmap](implementation-roadmap.md) |

---

## 1. Situação atual dos contratos e matriz de verificação

O contrato oficial da API local publicado em `main` (`docs/api/openapi.yaml`) encontra-se na versão **`0.7.0-draft`** (fase B7.3 integrada). O cliente e a UI cobrem integralmente todos os endpoints publicados da `0.7.0-draft` e mantêm compatibilidade retroativa com servidores **`0.6.0-draft`** (B7.2):

| Arquivo / versão de contrato | Status no repositório | Cobertura no Frontend |
|---|---|---|
| `docs/api/openapi.yaml` (`0.6.0-draft`, B7.2) | **Versão anterior suportada** — Executions (`/tasks/{id}/executions`, `/executions/{id}`, `/executions/{id}/log`), Operations (`CHANGE_SET`, `DELETION`, `COMMAND` sem propriedade `correction`), `kind: OPERATION` em `approve`/`reject`, `GET /projects/{id}/commands`, sem `/tasks/{id}/reviews` nem `/projects/{id}/analyses`. | **Implementado e validado por testes de contrato e componentes:** `TaskOperationSchema` aceita ausência de `correction` (normalizando para `null`); telas de revisão e análises exibem aviso explícito quando o servidor responde `404`/`405` (sem fallback simulado). |
| `docs/api/openapi.yaml` (`0.7.0-draft`, B7.3 em `main`) | **Publicado em `main`** — acrescenta `Operation.kind: CORRECTION` (`VERIFICATION` / `REVIEW`), `POST /tasks/{id}/execute`, `POST /tasks/{id}/replan`, `POST /tasks/{id}/debug`, `ExecutionStep.origin`, crescimento dinâmico de `Task.progress.totalSteps`, revisões por tarefa (`GET/POST /tasks/{id}/reviews`, `/{number}`), análises arquiteturais de IA (`GET/POST /projects/{id}/analyses`, `/{id}`, `/{id}/cancel`), 7 agentes completos e eventos SSE `review.finished`, `analysis.state_changed`, `memory.*`. | **100% dos endpoints publicados implementados, validados em testes unitários/componentes/contrato/E2E simulado e validados ao vivo contra backend Java B7.3 real** (detalhamento na tabela abaixo). |
| `docs/api/api-conventions.md` | **Publicado** | Erros RFC 9457 (`code`, `traceId`, `errors[]`) com tratamento dedicado para `409` (`APPROVAL_OUTDATED`, `INVALID_STATE`, `MODEL_NOT_CHOSEN`, `WRITE_NOT_ALLOWED`, `RESUME_CONFLICT`, `TASK_ACTIVE`, `NOTE_EXISTS`, `NOTE_CONFLICT`, `NOTE_READ_ONLY`, `VAULT_NOT_CONNECTED`, `VAULT_UNAVAILABLE`, `REPOSITORY_UNAVAILABLE`) e `403 TOKEN_REQUIRED` (sem UI de administração de comandos). |
| `docs/api/frontend-integration.md` | **Publicado (`0.7.0-draft`)** | Regras de consentimento explícito (§6, §11), análises de IA com auditoria de contexto/redação (§9), revisões por tarefa e limites de evidência (§12), eventos SSE (§5.1) e dados não confiáveis/sensíveis (diffs não persistidos nem registrados em log) aplicadas. |
| `contracts/engine-api/v1/openapi.yaml` | Contrato **interno** Java Backend ↔ Python Engine | **Nunca consumido pela GUI.** |

### Separação transparente dos níveis de validação

| Capacidade | Implementada | Testes de contrato (`openapiContract`) | Unitários / Componentes / E2E HTTP simulado | Backend Java B7.3 real (`0.7.0-draft`) | Pendente de validação real |
|---|---|---|---|---|---|
| `Overview`, `SystemStatus`, `SystemVersion` (`0.7.0-draft`) | Sim | Sim | Sim | **Validado ao vivo** (repositório descartável) | — |
| `Agents` (7 agentes / 10 capacidades B7.3) | Sim | Sim | Sim | **Validado ao vivo** (`GET /api/v1/agents` → 7 agentes) | — |
| `Projects` (CRUD + File Guardian inspection + `GET /projects/{id}/commands` read-only) | Sim | Sim | Sim | **Validado ao vivo** (incl. comando real declarado via CLI exibido somente leitura com aviso `403 TOKEN_REQUIRED`) | — |
| `Tasks` (criação, detalhes, `execute` + recuperação `409 WRITE_NOT_ALLOWED`, `replan`, `debug`, `ROLLBACK_INCOMPLETE`, `409 RESUME_CONFLICT`, histórico `/operations`) | Sim | Sim | Sim | **Validado ao vivo** (`POST /tasks`, `GET /tasks/{id}`, `/operations` → `200 []`) | Transições `execute`/`replan`/`debug` geradas por LLM/Ollama |
| Aprovações `PLAN`, `CHANGE_SET`, `DELETION`, `COMMAND`, `CORRECTION` | Sim | Sim (`0.6.0` e `0.7.0`) | Sim (unitários + componentes + E2E simulado) | Pendente (requer Ollama ativo para gerar planos/operações reais) | Fluxo completo com Ollama + servidor `0.6.0-draft` real |
| `Executions` (`GET /tasks/{id}/executions`, `GET /executions/{id}`, `/log?after=`, `Run #N`, `Plan vM`, `ExecutionStep.origin`, `files[]`) | Sim | Sim | Sim | **Validado ao vivo** (`ExecutionsPage` usando `/tasks/{id}/executions` sem 404 em `/api/v1/executions`) | Inspeção de execução com passos/logs gerados por Ollama |
| Revisões por tarefa (`GET/POST /tasks/{id}/reviews`, `/{number}`) | Sim | Sim (`0.7.0` + `404` em `0.6.0`) | Sim (componentes + E2E simulado) | **Parcialmente validado ao vivo** (`GET /tasks/{id}/reviews` → `200 []`) | Revisão gerada pelo agente `Reviewer` com achados reais + `POST /reviews` com Ollama |
| `Architecture` + `AI Analyses` (`GET/POST /projects/{id}/analyses`, `/{id}`, `/{id}/cancel`, auditoria `report.context`) | Sim | Sim | Sim | **Validado ao vivo** (`GET /projects/{id}/architecture` + `GET /projects/{id}/analyses` → `200 []`) | Execução real `POST /analyses` e cancelamento com Ollama ativo |

> **Itens das fases futuras fora da `0.7.0-draft`:** contratos REST de `Models`, `Settings` e `Documentation` (fase B8) e empacotamento/fluxo `docgen ui` (fase B9).

### Regras de conformidade e segurança (§1, §2, §6, §9, §11, §12)

1. **Nenhum arquivo de contrato compartilhado nem módulo Java/Python foi alterado pelo Frontend.**
2. **Consentimento informado e fail-closed em aprovações (`approvalModel.ts` + `PendingApprovalPanel.tsx`):**
   - `PLAN` nunca é confundido com `OPERATION`; os botões, painéis e diálogos de confirmação distinguem explicitamente `PLAN`, `CHANGE_SET`, `DELETION`, `COMMAND` e `CORRECTION` (`VERIFICATION` vs. `REVIEW`).
   - Operações sempre carregam `GET /api/v1/tasks/{taskId}/operations/{number}` antes de habilitar qualquer decisão, com `gcTime: 0` e sem persistência/log de diffs (que podem conter segredos em texto puro, conforme §11).
   - **Integridade estrita de arquivos e diffs (`validateFileOperationIntegrity`):** `CHANGE_SET` aceita somente ações `CREATE`/`MODIFY` e `DELETION` aceita somente `DELETE`; `diffs[]` deve existir e corresponder 1-para-1 a `files[]` na mesma ordem e com o mesmo `path`. Conteúdo textual vazio ou composto apenas por espaços é permitido exclusivamente quando `added === 0 && removed === 0` (criação ou exclusão legítima de arquivo vazio); qualquer contador positivo exige conteúdo textual não vazio de diff unificado (sem confundir `outputCut` — exclusivo de saída de `COMMAND` — com truncamento de diff). Qualquer inconsistência bloqueia decisões (`INCONSISTENT_OPERATION`) e oferece recarga segura (`Reload Operation Details`).
   - **Vínculo integral de identidade na confirmação (`ApprovalTarget` + `isApprovalTargetStale`):** o diálogo captura `taskId`, `baseUrl`, `dataMode`, `version` e (para operações) `operationId`, `executionId`, `operationKind` e um digest em memória não reversível do conteúdo autorizado. Troca de rota, tarefa, execução, operação, workspace, falha de consulta ou corrupção dos detalhes invalida imediatamente a confirmação e impede o envio de qualquer decisão. A requisição HTTP usa explicitamente o `taskId` capturado no alvo revisado.
   - **Comunicação precisa de comandos pré-aprovados:** painéis e diálogos de `PLAN`, `execute` e `CORRECTION` informam que alterações/exclusões de arquivos exigem aprovação individual e que comandos declarados seguem a política de autorização configurada pelo usuário, incluindo eventuais pré-aprovações existentes.
   - Tipos de operação desconhecidos, falhas ao carregar detalhes, divergência de versão/número ou metadados obrigatórios ausentes **bloqueiam** decisões (fail-closed) sem jamais fabricar `kind: 'PLAN'` ou `version: 1`.
   - Proteção síncrona contra submissões duplicadas e recarregamento automático em `409 APPROVAL_OUTDATED` / `INVALID_STATE`.
3. **Execução, recuperação e histórico de operações (`0.6.0`/`0.7.0-draft`, §6 e §11):**
   - `POST /tasks/{id}/execute` exige confirmação explícita vinculada ao contexto imutável (`lifecycleGuard.ts`: `taskId`, `projectId`, `planVersion`, `taskStatus`, `baseUrl`, `dataMode`). No fluxo de recuperação `409 WRITE_NOT_ALLOWED`, divulga explicitamente o escopo em nível de projeto (que permanece habilitado mesmo se a execução concluir ou falhar), consulta `GET /projects/{id}` primeiro e executa validação autoritativa de `GET /tasks/{id}` imediatamente antes do `PATCH /projects/{id}` e novamente antes do `POST /tasks/{id}/execute`.
   - Proteções em toda a sequência assíncrona: `AbortController` por submissão, token de posse de lock no `finally` (operações antigas nunca liberam bloqueios de confirmações mais novas), preservação monotônica de cache (respostas `GET /tasks/{id}` atrasadas nunca sobrescrevem estados mais recentes de SSE/cache), revalidação limitada a 2 tentativas com rejeição fail-closed (`TASK_CONCURRENTLY_MODIFIED`) caso eventos SSE consecutivos impeçam a estabilização, conferência de `validatedRevision` imediatamente antes de `PATCH`/`POST` e isolamento de cache por conexão `(mode, baseUrl)`.
   - **Limitação arquitetural explícita e resultados parciais/incertos:** `PATCH /projects/{id}` e `POST /tasks/{id}/execute` são duas requisições HTTP independentes e não atômicas (a atomicidade distribuída exigiria suporte específico no backend). Se o `PATCH` concluir e a tarefa mudar ou o `POST` falhar, a interface bloqueia/interrompe a execução e exibe alerta de resultado parcial sem revogar automaticamente a permissão (que pode ter sido alterada legitimamente por outra sessão). Se o `PATCH` sofrer timeout ou perda de comunicação (resultado incerto), a GUI não afirma que o projeto permaneceu inalterado, não dispara execução automática e reconsulta `GET /projects/{id}` para confirmar o estado real ou informar a impossibilidade de confirmação. Se outra sessão já habilitou `repositoryWriteAllowed`, o `PATCH` redundante é omitido.
   - `POST /tasks/{id}/replan` e `POST /tasks/{id}/debug` aplicam o mesmo vínculo contextual e seguem estritamente `allowedActions`; `ROLLBACK_INCOMPLETE` exibe alerta de perigo no topo com `failure.message` completo e `409 RESUME_CONFLICT` orienta a restauração dos arquivos ou `Replan Task`.
   - `TaskOperationsHistorySection` lista `GET /tasks/{id}/operations` e carrega detalhes sob demanda via `GET /tasks/{id}/operations/{number}`, atribuindo `comment` ao usuário somente quando `status === 'REJECTED'` (caso contrário, nota do DocGen) e jamais rotulando `exitCode === 0` como garantia sobre edições futuras.
   - `ExecutionsPage` e `ExecutionDetailPage` utilizam exclusivamente `GET /tasks/{id}/executions`, `GET /executions/{id}` e `GET /executions/{id}/log?after=` (removendo completamente a chamada obsoleta `GET /api/v1/executions`). Consultas por `?taskId=` chamam diretamente `GET /tasks/{taskId}` e `GET /tasks/{taskId}/executions` sem varrer páginas de tarefas; a visão global percorre `nextCursor` com proteção contra loops, concorrência limitada (`<= 6`), deduplicação, divulgação explícita de histórico parcial (`Load More History`) e exibição de `Run #N`, `Plan vM`, `ExecutionStep.origin` (`PLAN`/`DOCUMENTATION`/`CORRECTION`) e `step.files[]`.
   - `useSynchronizedExecutionLogs` (`ExecutionDetailPage`) usa exclusivamente `sequence` persistido (`GET /executions/{id}/log?after=<maxSequence>&limit=500`) como identidade e ordenação autoritativa: eventos SSE `execution.log` (que não trazem `sequence`) atuam como gatilho coalescido (80 ms, single-flight, dreno multipágina para `> 500` linhas), eliminando duplicação REST/SSE, preservando mensagens idênticas com sequências distintas, recuperando automaticamente após reconexão/`stream.reset` e exibindo erro não destrutivo com `Retry` em falhas incrementais.
4. **Comandos de projeto somente leitura (`GET /projects/{id}/commands`, §11):**
   - `ProjectCommandsSection` em `ProjectDetailPage` apresenta a política de comandos (`enabled`, `line`, `timeoutSeconds`, `verification`, `preapproved`) sem nenhum controle de escrita, explicando que declarações e alterações são exclusivas da CLI (`403 TOKEN_REQUIRED` para navegadores).
5. **Análises arquiteturais de IA (`0.7.0-draft`, §9):**
   - `ProjectAnalysesSection` em `ArchitecturePage` consome `GET/POST /projects/{id}/analyses`, `GET .../analyses/{id}` (polling de 1,5s enquanto `PENDING`/`RUNNING` + SSE `analysis.state_changed`) e `POST .../analyses/{id}/cancel`.
   - **Sincronização terminal sem SSE e recuperação de falhas transitórias (`analysisPolling.ts` + `useProjectAnalysis`):** `retry: false` elimina sobreposição entre `retry` interno do TanStack Query e `refetchInterval`. Erros transitórios (rede, offline, timeout, HTTP `408`/`429`/`502`/`503`/`504`) mantêm o último estado válido conhecido (sem jamais rotular a análise como `FAILED`) e aplicam backoff progressivo limitado (`1,5s → 3s → 6s → 12s → 30s`, respeitando `Retry-After` até o teto seguro), retornando imediatamente a `1,5s` após recuperação ou reconexão SSE e oferecendo tentativa manual (`Retry now` / `Retry status check`). Erros definitivos (`400`/`401`/`403`/`404`/`405`/`422`, incompatibilidade de schema), cancelamentos via `AbortSignal` e estados terminais (`SUCCEEDED`/`FAILED`/`CANCELLED`) encerram o polling imediatamente.
   - Ao observar estado terminal — seja via detalhe ou via listagem — a reconciliação monotônica (`reconcileAnalysisListItem`) atualiza `['project-analyses', projectId]` preservando `report: null` sem jamais rebaixar um estado terminal para `RUNNING`/`PENDING`, desbloqueia `Run AI Analysis` e (em `SUCCEEDED`) invalida `architecture`, `projects` e `overview`. Análises ativas continuam monitoradas em segundo plano mesmo com relatório histórico selecionado, exibindo aviso discreto e ação de nova tentativa em falhas transitórias sem descartar o relatório visível.
   - Trata `409 INVALID_STATE` focando a análise ativa, renderiza estágios desconhecidos de `progress.stage` como `"working"`, e exibe a auditoria completa `report.context` via `AnalysisPrivacyAudit` (totais, lista expansível de todos os arquivos incluídos com `path`/`bytes`/`redactions`, lista completa de arquivos excluídos com `path`/`reason` e controle `Show all` acima de 12 itens, diferenciando explicitamente truncamento de backend de recolhimento na GUI).
6. **Revisões por tarefa (`0.7.0-draft`, §12):**
   - Remoção definitiva das chamadas obsoletas `GET /api/v1/reviews` e `GET /api/v1/reviews/{reviewId}`.
   - Uso exclusivo de `GET /api/v1/tasks/{taskId}/reviews`, `GET /api/v1/tasks/{taskId}/reviews/{number}` e `POST /api/v1/tasks/{taskId}/reviews`, com identidade composta `(taskId, number)`, aviso explícito em servidores `0.6.0-draft` (`404`), distinção `DOCGEN` vs. `MODEL`, estados `RUNNING`/`FAILED` ("Not reviewed") e atualização reativa via SSE `review.finished`.
7. **Sessão, proxy local, isolamento de preview/produção e auditoria de dependências (Etapa 11):**
   - Cookie `HttpOnly` via `POST /api/v1/session` em produção (B9) e leitura por requisição de `runtime/server.json` inicializada **exclusivamente** quando o Vite executa o servidor de desenvolvimento (`command === 'serve' && !isPreview`). Tanto `vite build` quanto `vite preview` jamais leem `runtime/server.json`, tokens locais ou diretórios de dados do usuário, nem herdam o proxy `/api` autenticado de desenvolvimento.
   - A ausência de módulos dev/demo (`DemoDocGenClient`, `demoFixtures`, `DemoModeBanner`, `dev/serverDiscovery`), sourcemaps e credenciais literais em `gui/dist/` é garantida em três camadas automatizadas em `.github/workflows/frontend.yml`: (1) ESLint 10, (2) plugin estrutural Rollup (`gui/dev/productionIsolationPlugin.ts`) exigindo correspondência canônica POSIX/Windows exata de importador e destino (sem `endsWith()`), e (3) auditoria de 100% dos artefatos emitidos em `gui/dist/` por classificação de conteúdo via `lstatSync` (`gui/scripts/auditBundle.mjs` — sem lista fechada de extensões textuais, validando assinatura *magic bytes* de binários legítimos e reprovando symlinks, arquivos ilegíveis, binários desconhecidos e materiais privados). Como verificação estática baseada em heurísticas e padrões, `auditBundle.mjs` complementa — e não substitui — scanners dedicados de segredos (`gitleaks`) e análise estática (`CodeQL`).
   - A política de segurança de dependências executa o job dedicado `audit` (`node scripts/runNpmAudit.mjs`, `npm audit --omit=dev --audit-level=high` e `npm audit --audit-level=high`) sobre `gui/package-lock.json` (com `zod@4.6.7`, `vitest@4.1.12`, `@vitest/coverage-v8@4.1.12` e `jsdom@29.1.1` zerando todos os alertas conhecidos em produção e desenvolvimento).
   - A suíte Playwright E2E (`11` testes contra HTTP/SSE simulado) é dividida explicitamente em **6 jornadas em modo Demo de desenvolvimento** (`e2e/workspace-flows.spec.ts` em `http://127.0.0.1:4174`) e **5 testes sobre o bundle de produção auditado em modo `live` estrito** (`e2e/live-backend.spec.ts` em `http://127.0.0.1:4175` via `vite preview` isolado).

---

## 2. Modos de dados (`live` vs. `demo`)

| Modo | Configuração | Comportamento | Uso permitido |
|---|---|---|---|
| `live` (padrão em `npm run dev` e travado em tempo de compilação em `PROD=true`) | `VITE_DOCGEN_DATA_MODE=live` (ou omitido) | Requisições HTTP reais contra `/api/v1/...` e SSE real. Erros nunca são substituídos por dados simulados; módulos demo são removidos do bundle de produção. | Produção e desenvolvimento integrado ao `docgen serve` |
| `demo` (somente desenvolvimento) | `npm run dev:demo` (lançador multiplataforma `gui/scripts/devDemo.mjs`) | Serve fixtures tipadas de `gui/src/services/mocks/demoFixtures.ts` via `gui/src/services/mocks/demoClient.ts` com banner `DEMO MODE` visível. | Validação visual dos domínios pendentes (B8) ou sem backend local |

---

## 3. Eventos SSE (`0.7.0-draft` §5.1)

`KNOWN_REALTIME_EVENT_TYPES` e `handleRealtimeEvent` (`AppProviders.tsx`) cobrem todos os eventos oficiais do contrato `0.7.0-draft`:

| Evento SSE | Invalidação no TanStack Query |
|---|---|
| `stream.reset` | Recarrega todos os domínios ativos (`overview`, `projects`, `tasks`, `task`, `task-activity`, `task-operations`, `task-operation`, `task-reviews`, `task-review`, `task-executions`, `executions`, `execution`, `agents`, `architecture`, `project-analyses`, `project-analysis`, `memory*`, `documents`) e dispara ressincronização incremental de logs |
| `task.created`, `task.state_changed`, `task.step_started`, `task.step_completed`, `task.progress`, `task.failed`, `task.completed` | Invalida `overview`, `tasks`, `executions`, `agents`, `task`, `task-activity`, `task-operations`, `task-operation` e `task-executions` (e `task-reviews` ao concluir/falhar) |
| `agent.activity`, `tool.result`, `execution.*` | Invalida `overview`, `executions`, `agents`, `task`, `task-activity`, `task-operations`, `task-executions` e `execution` |
| `review.finished` | Invalida `task-reviews` da tarefa e `task-review` específica para `(taskId, payload.review)` (além de `task`, `tasks`, `overview`, `agents`) |
| `memory.note_changed`, `memory.status_changed` | Invalida `memory`, `memory-entries`, `memory-entry`, `overview` |
| `analysis.state_changed` | Invalida `architecture`, `project-analyses`, `project-analysis`, `projects`, `overview` |
| `execution.log` | Aciona pull REST incremental coalescido em `GET /executions/{id}/log?after=<lastSequence>&limit=500` (identidade e ordenação exclusivamente por `sequence`) |

---

## 4. Limitações conhecidas de endpoints ainda fora do contrato

- `GET /api/v1/documents` (Documentation), `GET /api/v1/models/providers` (Models) e `GET /api/v1/settings` (Settings) seguem como integrações preparadas aguardando publicação dos respectivos contratos nas próximas fases (B8).
- O fluxo completo com geração de planos, operações, execuções, análises e revisões por LLM local permanece pendente de validação com Ollama ativo no ambiente.
