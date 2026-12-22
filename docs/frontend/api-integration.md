# DocGen — Integração com a API do Backend

| Campo | Valor |
|---|---|
| Documento | Camada de comunicação HTTP/SSE e mapeamento de contratos |
| Status | **Integrado ao vivo ao servidor B7.1 (`docs/api/openapi.yaml` `0.5.0-draft` em `main`: System, Session, Projects, Tasks, Agents, Events, Memory e Architecture/Snippets); aguardando fases B7.2–B9 do Backend** |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Design System](design-system.md), [Roadmap](implementation-roadmap.md) |

---

## 1. Situação atual dos contratos no repositório

O contrato oficial da API local publicado em `main` (`docs/api/`) está na versão **`0.5.0-draft`** com o servidor **`docgen serve`** atendendo B4, B5 (Memory), B6 (Knowledge/Architecture) e B7.1 (Agent Engine — Orchestrator e Planner):

| Arquivo de contrato | Status em `main` | Ação no Frontend |
|---|---|---|
| `docs/api/openapi.yaml` | **Publicado (`0.5.0-draft`, fases B4–B7.1)** — System, Session, Projects (CRUD + Inspection), Tasks (`GET`/`POST`, `/plan`, `/transitions`, `/activity`, `approve`/`reject`/`cancel`/`resume`), Agents (`GET /agents`), Events (SSE), Memory (`GET /memory`, vault `PUT`/`DELETE`/`sync`, `search`, `notes` CRUD/`approve`/`reject`) e Architecture (`architecture`, `dependencies`, `snippets`). | **Integrado e validado ao vivo contra o servidor Java `docgen serve`** (`openapiAdapters.ts`, `docgenClient.ts`, `MemoryPage`, `ArchitecturePage`, `TasksPage`, `TaskDetailPage`, `AgentsPage`, `openapiContract.test.ts`). |
| `docs/api/api-conventions.md` | **Publicado** | Erros RFC 9457 (`code`, `traceId`, `errors[]`) com tratamento completo para os códigos `409` (`MODEL_NOT_CHOSEN`, `NOTE_EXISTS`, `NOTE_CONFLICT`, `NOTE_READ_ONLY`, `VAULT_NOT_CONNECTED`, `VAULT_UNAVAILABLE`, `REPOSITORY_UNAVAILABLE`, `RESUME_CONFLICT`, `TASK_ACTIVE`, `APPROVAL_OUTDATED`, `INVALID_STATE`). |
| `docs/api/frontend-integration.md` | **Publicado (`0.5.0-draft`)** | Fluxo definitivo de sessão (`#code=...` → `POST /api/v1/session` + `DELETE /api/v1/session` via cookie `HttpOnly` para B9) **e** sessão provisória de desenvolvimento (§2.1) via proxy Vite lendo `runtime/server.json` por requisição; seções §8 (Memória), §9 (Arquitetura) e §10 (Agentes) implementadas. |
| `docs/api/CHANGELOG.md` | **Atualizado até `0.5.0-draft`** | Regras de `0.3.0-draft` (Memory + `baseHash` SHA-256 + `memory: DISABLED` normal), `0.4.0-draft` (mapa determinístico, `refresh=true`, `stale`, `partial`/`error`, BM25 snippets com `[REDACTED]`) e `0.5.0-draft` (`POST /tasks`, `Task.model`, `GET /agents` com Orchestrator/Planner, `GET /tasks/{id}/activity`, riscos `[DocGen]` conferidos pelo Java) implementadas. |
| `contracts/engine-api/v1/openapi.yaml` | Presente (v1.5) | Contrato **interno** Java Backend ↔ Python Engine. **Nunca consumido pela GUI.** |

> **Fases pendentes do Backend:** `Executor`, `Reviewer`, `Debugger`, `Documenter`, `Memory Agent`, `Executions` REST e eventos `memory.*` entram nas fases **B7.2–B7.3**; `Models` e `Settings` REST entram na fase **B8**; `docgen ui` (emissão do código de sessão e entrega estática de `gui/dist/`) entra na fase **B9**.

### Regras de conformidade e desenvolvimento local (§2 e §2.1)

1. **Nenhum arquivo de contrato compartilhado foi alterado unilateralmente.** O Frontend não toca em `docs/api/` nem nos módulos Java/Python.
2. **Proxy local sem CORS e sem vazamento de token (`gui/vite.config.ts` + `gui/dev/serverDiscovery.ts`):**
   - Em produção (B9), o Java servirá `gui/dist/` na mesma origem de `/api/v1/...` (`baseUrl = ''`).
   - Em desenvolvimento local contra `docgen serve`, o Vite escuta exclusivamente em `127.0.0.1` com `allowedHosts: ['127.0.0.1', 'localhost']` (proteção contra DNS rebinding), reescreve `Host`/`Origin`, mantém `Sec-Fetch-Site` intacto, faz flush imediato de headers `text/event-stream` para o `EventSource` abrir sem aguardar o keep-alive de 15s e, provisoriamente até B9 (§2.1), lê `token` de `<data-dir>/runtime/server.json` a cada requisição no processo Node (rejeitando symlinks, arquivos >4 KiB, hosts não-loopback e tokens malformados) sem jamais expor o token ao navegador, logs ou bundle `dist/`.
3. **Sessão definitiva exclusivamente por cookie `HttpOnly` (§1):** ao abrir via `docgen ui` (`/#code=<código>`), o código é extraído do fragmento, removido via `history.replaceState` e trocado em `POST /api/v1/session`. Nenhum token é gravado em `localStorage`, `sessionStorage` ou variável global.
4. **Sem acesso direto ao Ollama, banco H2 ou filesystem local.** Toda operação passa exclusivamente pela API `/api/v1`.

---

## 2. Modos de dados (`live` vs. `demo`)

Para permitir desenvolvimento e validação visual das telas cujos endpoints ainda chegam nas fases B7.2–B8 sem apresentar dados fictícios como reais, a camada `gui/src/services/api/` suporta dois modos explícitos:

| Modo | Configuração | Comportamento | Uso permitido |
|---|---|---|---|
| `live` (padrão em `npm run dev` e forçado em `PROD=true`) | `VITE_DOCGEN_DATA_MODE=live` (ou omitido) | Executa requisições HTTP reais contra mesma origem `/api/v1/...` (proxy Vite → `docgen serve` em dev) e abre stream SSE real. Exibe `BackendUnavailableState` se o servidor estiver offline e `SessionExpiredState` (`docgen ui`) em `401`. | Produção e desenvolvimento integrado ao `docgen serve` |
| `demo` (somente desenvolvimento) | `VITE_DOCGEN_DATA_MODE=demo` (`npm run dev:demo`) | Serve fixtures tipadas de `gui/src/services/mocks/`. Exibe obrigatoriamente o banner persistente `DEMO MODE` no topo e o selo `DEMO` na barra de status. | Validação visual dos domínios pendentes (B7.2–B8) antes da publicação no OpenAPI |

> **Regra de segurança de build:** em `import.meta.env.PROD`, o modo é sempre `live` e a leitura provisória de `runtime/server.json` não existe no bundle `dist/` (verificado por Vitest, auditoria de bundle e Playwright contra `vite preview`).

---

## 3. Arquitetura da camada de comunicação (`gui/src/services/`)

### 3.1. Cliente HTTP centralizado (`services/api/httpClient.ts`)

- Base URL padrão de mesma origem (`''`), configurável via `VITE_DOCGEN_API_BASE_URL`; em desenvolvimento o Vite faz proxy de `/api` para `DOCGEN_BACKEND_URL` ou para a porta descoberta em `runtime/server.json` (padrão `http://127.0.0.1:7311`).
- `credentials: 'same-origin'` para envio automático do cookie `docgen_session`.
- Timeout configurável por requisição via `AbortController` (padrão `15s`) e cancelamento integrado ao `AbortSignal` do TanStack Query.
- Normalização de erros RFC 9457 (`application/problem+json`) em `ApiError` (`code`, `traceId`, `fieldErrors[]`) com dicas de recuperação dedicadas para todos os códigos `409` da `0.5.0-draft`.
- Nenhum componente React importa `fetch` diretamente.

### 3.2. Adaptadores e validação de contrato com Zod (`services/api/openapiAdapters.ts`)

Cada resposta passa por schema Zod antes de entrar no cache do TanStack Query. Os adaptadores de `openapiAdapters.ts` normalizam integralmente os payloads do contrato **`0.5.0-draft`** (`SystemStatus`, `VersionInfo`, `ProjectPage`, `ProjectInspection`, `Architecture`, `DependencyList`, `SnippetResult`, `TaskPage`, `Task` com `model`, `Plan` com diferenciação de riscos `[DocGen]`, `TaskTransition`, `Agent`, `AgentActivity`, `MemoryStatus`, `VaultConnected`, `SyncReport`, `NotePage`, `NoteDetail`, `SearchResult`) ignorando campos futuros desconhecidos (`api-conventions.md` §1) e enviando payloads estritos (`additionalProperties: false`).

### 3.3. Cliente SSE em tempo real (`services/events/sseClient.ts`)

Projetado para acompanhar o trabalho dos agentes sem recarregar a página:

- **Máquina de estados de conexão:** `idle` → `connecting` → `connected` → `reconnecting` → `disconnected` / `unavailable`.
- **Reconexão com backoff exponencial:** `1s`, `2s`, `4s`, `8s`, teto `30s` com jitter leve, resetando o contador ao estabilizar conexão.
- **Deduplicação de eventos:** janela limitada (ring buffer de IDs recentes) usando `Last-Event-ID` / `event.id` para evitar duplicações após reconexão.
- **Sem simulação enganosa:** em modo `demo`, o `SseClient` **não** gera atividade falsa periódica de agentes; permanece em estado explícito `demo_static` para respeitar a diretriz de não simular atividade em tempo real.
- **Integração com TanStack Query:** eventos recebidos invalidam ou atualizam de forma determinística as chaves de query afetadas (`tasks`, `executions`, `agents`, `reviews`, `overview`).

---

## 4. Eventos SSE esperados

Alinhados aos requisitos operacionais da plataforma (nomes finais sujeitos ao contrato `docs/api/openapi.yaml`):

| Evento lógico | Efeito esperado no cache da GUI |
|---|---|
| Task created | Invalida lista de tarefas e visão geral |
| Task updated | Atualiza tarefa específica em cache e invalida resumo do projeto |
| Execution started | Atualiza lista de execuções ativas e estado do agente associado |
| Execution progress | Acrescenta progresso/log incremental à execução ativa (deduplicado) |
| Agent activity | Atualiza atividade atual do agente sem sobrescrever histórico |
| Step completed | Atualiza etapas da tarefa e da execução relacionada |
| Review completed | Invalida revisões da tarefa/projeto e atualiza estado da tarefa |
| Execution failed | Marca execução com erro, atualiza tarefa e notifica na UI |
| Execution completed | Finaliza execução, atualiza resultado e invalida artefatos afetados |

---

## 5. Necessidades de API propostas ao responsável pelo Backend

> **Aviso:** os caminhos e formatos abaixo são **propostas de levantamento de requisitos** do Frontend, conforme Seção 14. Eles **não** constituem contrato definitivo e serão substituídos exatamente pelo que for definido em `docs/api/openapi.yaml`.

### 5.1. Sistema e saúde

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Saúde do ambiente | Status bar, `Overview`, detecção de `BackendUnavailable` | `GET /api/v1/health` | Status do backend, versão, estado da engine/Ollama, estado da memória (H2 e Obsidian), uptime |
| Stream de eventos | Atualizações em tempo real | `GET /api/v1/events` (`text/event-stream`) | `id`, `type`, `timestamp`, `projectId?`, `payload` cobrindo os 9 eventos da Seção 4 |

### 5.2. Projetos

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Listar projetos | Seletor de projeto, `Overview`, `Projects` | `GET /api/v1/projects` | `id`, `name`, `repositoryPath`, `repositoryStatus`, `analysisStatus`, `detectedStack[]`, `updatedAt` |
| Registrar projeto | Formulário de novo projeto | `POST /api/v1/projects` | Entrada: `name`, `repositoryPath`; Saída: projeto criado |
| Contexto do projeto | Página `/projects/:projectId` | `GET /api/v1/projects/{projectId}` | Metadados, stack identificada, estrutura resumida, informações arquiteturais, histórico recente |

### 5.3. Tarefas e aprovações

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Listar tarefas | `Overview` e `Tasks` com filtros | `GET /api/v1/tasks` (`?projectId=&status=&q=`) | `id`, `projectId`, `title`, `status` (11 estados exatos), `activeAgent?`, `createdAt`, `updatedAt` |
| Detalhes da tarefa | `/tasks/:taskId` | `GET /api/v1/tasks/{taskId}` | Objetivo, contexto, plano, critérios de aceitação, etapas, agentes envolvidos, arquivos afetados, resultados, problemas, aprovações, histórico |
| Aprovar / Cancelar / Retomar | Ações humanas com confirmação | `POST /api/v1/tasks/{taskId}/approve`, `.../cancel`, `.../resume` | Confirmação explícita, justificativa opcional; retorna tarefa atualizada |

### 5.4. Execuções, agentes e revisões

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Listar execuções e logs | `Executions` | `GET /api/v1/executions`, `GET /api/v1/executions/{executionId}` | `id`, `taskId`, `agent`, `status`, `startedAt`, `finishedAt`, `durationMs`, `steps[]`, `logs[]`, `result` |
| Estado dos agentes | `Overview` e `Agents` | `GET /api/v1/agents` | Os 7 agentes (`Orchestrator`, `Planner`, `Executor`, `Reviewer`, `Debugger`, `Documenter`, `Memory Agent`), responsabilidade, disponibilidade, estado real, atividade atual, último resultado e histórico |
| Revisões | `Reviews` e `Task Details` | `GET /api/v1/reviews` (`?projectId=&taskId=`) | Resumo, critérios avaliados, problemas com severidade (`CRITICAL`/`WARNING`/`OBSERVATION`), arquivos relacionados, recomendações, resultado final |

### 5.5. Conhecimento (Arquitetura, Documentação e Memória)

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Arquitetura do projeto | `Architecture` | `GET /api/v1/projects/{projectId}/architecture` | Componentes, módulos, dependências, relacionamentos, tecnologias, estrutura (somente dados reais analisados) |
| Documentação gerada | `Documentation` | `GET /api/v1/documents`, `GET /api/v1/documents/{docId}` | Lista, pesquisa, conteúdo Markdown, referências, projeto relacionado, data de atualização |
| Estado da memória e Obsidian | `Overview` e `Memory` | `GET /api/v1/memory/status`, `POST /api/v1/memory/obsidian/connect`, `POST /api/v1/memory/obsidian/disconnect` | Estado H2, estado conexão Obsidian (opcional), caminho do vault, estado da indexação, categorias |
| Consulta e busca de memória | `Memory` | `GET /api/v1/memory/entries` (`?scope=global|project&projectId=&source=h2|obsidian&q=`), `GET /api/v1/memory/entries/{id}` | Origem explícita (`H2` vs. `OBSIDIAN`), categoria, decisões técnicas, conteúdo da nota, histórico, permissões de edição/exclusão (`writable`) |

### 5.6. Modelos e Configurações

| Necessidade | Caso de uso | Proposta de endpoint | Dados necessários |
|---|---|---|---|
| Provedores e modelos | `Overview` e `Models` | `GET /api/v1/models/providers`, `PATCH /api/v1/models/selection` | Provedor (`ollama`), disponibilidade, conexão, modelos disponíveis, modelo selecionado, configuração |
| Configurações | `Settings` | `GET /api/v1/settings`, `PATCH /api/v1/settings` | Configurações agrupadas (Geral, Projetos, Memória, Modelos, Agentes, Interface, Sistema), sem retorno de segredos |

---

## 6. Plano de alinhamento quando `docs/api/openapi.yaml` for publicado

1. Comparar schemas de `docs/api/openapi.yaml` com `gui/src/types/` e `gui/src/services/api/`.
2. Substituir caminhos provisórios pelos endpoints oficiais sem alterar componentes de apresentação.
3. Atualizar validadores Zod e adicionar testes de contrato validando exemplos oficiais do OpenAPI.
4. Desativar mocks por domínio assim que cada endpoint real estiver operacional e validado.
