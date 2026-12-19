# DocGen — Integração com a API do Backend

| Campo | Valor |
|---|---|
| Documento | Camada de comunicação HTTP/SSE e mapeamento de contratos |
| Status | **Alinhado ao rascunho `0.1.1-draft` (System, Session, Projects, Tasks, Agents, Events); aguardando fases B4–B8 do Backend** |
| Relacionados | [Arquitetura do Frontend](architecture.md), [Design System](design-system.md), [Roadmap](implementation-roadmap.md) |

---

## 1. Situação atual dos contratos no repositório

A inspeção da branch `main` e da branch paralela de Backend (`feat/backend-core`, somente leitura) identificou:

| Arquivo de contrato esperado | Status em `main` | Status em `feat/backend-core` | Ação no Frontend |
|---|---|---|---|
| `docs/api/openapi.yaml` | Ausente | **Rascunho `0.1.1-draft`** (System, Session, Projects, Tasks, Agents, Events; `x-status: draft`) | **Alinhado integralmente** na camada `live` (`openapiAdapters.ts`, `docgenClient.ts`, `session.ts`) com testes de contrato usando os exemplos literais do OpenAPI (`openapiContract.test.ts`). |
| `docs/api/api-conventions.md` | Ausente | **Rascunho `0.1.0-draft`** | Adotadas regras de erro RFC 9457 (`code` + `traceId` + `errors[]`), paginação por cursor (`items`/`nextCursor`), validação `additionalProperties: false` nos payloads enviados e descarte de campos desconhecidos nas respostas. |
| `docs/api/frontend-integration.md` | Ausente | **Rascunho `0.1.0-draft`** | Implementado fluxo completo de sessão (`#code=...` → `history.replaceState` → `POST /api/v1/session` + `DELETE /api/v1/session` via cookie `HttpOnly`), proxy Vite `/api` reescrevendo `Host`/`Origin`, `SessionExpiredState` (`docgen ui`), `stream.reset`, e `ApprovalDecision`/`RejectionDecision`. |
| `docs/api/CHANGELOG.md` | Ausente | **Atualizado até `0.1.1-draft`** | Regras de `0.1.1-draft` incorporadas: componentes `DISABLED` (`engine`, `memory`) nunca rebaixam o estado geral, e `ProjectInspection.excluded.total` é apresentado como contagem de caminhos excluídos. |
| `contracts/engine-api/v1/openapi.yaml` | Presente (v1.4) | Presente (v1.4) | Contrato **interno** Java Backend ↔ Python Engine. **Nunca consumido pela GUI.** |

> **Observação do rascunho `0.1.1-draft`:** o próprio `frontend-integration.md` do Backend registra que o servidor (`docgen serve`/`docgen ui`) entra na fase B4 e que **Memory, Architecture, Executions e Models** entram nas fases B5 a B8. Esses domínios permanecem com clientes `live` preparados sobre proposta REST aguardando publicação oficial.

### Regras de conformidade adotadas pelo Frontend

1. **Nenhum arquivo de contrato compartilhado foi alterado unilateralmente.** O Frontend não toca em `docs/api/` da branch de Backend.
2. **Nenhuma chamada direta ao Ollama ou à engine Python.** A GUI utiliza mesma origem (`''` → `/api/v1/...`, com proxy Vite `/api` em desenvolvimento apontando para `DOCGEN_BACKEND_URL`, padrão `http://127.0.0.1:7311`, reescrevendo `Host` e `Origin` para evitar `403 FORBIDDEN_ORIGIN`).
3. **Sessão exclusivamente por cookie `HttpOnly`.** Ao abrir via `docgen ui` (`/#code=<código>`), o código é extraído do fragmento, removido imediatamente da barra de endereço (`history.replaceState`) e trocado via `POST /api/v1/session`. Nenhum token é gravado em `localStorage`, `sessionStorage` ou variável global.
4. **Sem acesso a banco de dados ou filesystem local.** Operações de projetos, memória (H2 / Obsidian), documentação e aprovações dependem 100% de endpoints autorizados no Backend.

---

## 2. Modos de dados (`live` vs. `demo`)

Para permitir desenvolvimento e validação visual sem apresentar dados fictícios como reais, a camada `gui/src/services/api/` suporta dois modos explícitos:

| Modo | Configuração | Comportamento | Uso permitido |
|---|---|---|---|
| `live` (padrão em build de produção) | `VITE_DOCGEN_DATA_MODE=live` (ou omitido) | Executa requisições HTTP reais contra mesma origem `/api/v1/...` (ou `VITE_DOCGEN_API_BASE_URL`) e abre stream SSE real após troca de sessão. Se o Backend não responder, exibe `BackendUnavailableState`; em `401`, exibe `SessionExpiredState` (`docgen ui`). | Produção e integração com Backend |
| `demo` (somente desenvolvimento) | `VITE_DOCGEN_DATA_MODE=demo` | Serve fixtures tipadas de `gui/src/services/mocks/`. Exibe obrigatoriamente o banner persistente `DEMO MODE` no topo e o selo `DEMO` na barra de status. | Desenvolvimento local antes da disponibilidade do servidor/endpoint |

> **Regra de segurança de build:** em `import.meta.env.PROD`, o modo é sempre `live` (verificado por teste unitário e teste E2E Playwright contra o bundle de produção `vite preview`).

---

## 3. Arquitetura da camada de comunicação (`gui/src/services/`)

### 3.1. Cliente HTTP centralizado (`services/api/httpClient.ts`)

- Base URL padrão de mesma origem (`''`), configurável via `VITE_DOCGEN_API_BASE_URL`; em desenvolvimento o Vite faz proxy de `/api` para `http://127.0.0.1:7311` com reescrita de `Host` e `Origin`.
- `credentials: 'same-origin'` para envio automático do cookie `docgen_session`.
- Timeout configurável por requisição via `AbortController` (padrão `15s`) e cancelamento integrado ao `AbortSignal` do TanStack Query.
- Normalização de erros RFC 9457 (`application/problem+json`) em `ApiError` (`code`, `traceId`, `fieldErrors[]`) com categorias tipadas:
  - `BACKEND_UNAVAILABLE` (erro de rede / conexão recusada / timeout)
  - `UNAUTHORIZED` (`401` `UNAUTHENTICATED` → `SessionExpiredState`) / `PERMISSION_DENIED` (`403` `FORBIDDEN_ORIGIN`)
  - `NOT_FOUND` (`404`)
  - `CONFLICT` (`409` `INVALID_STATE`, `APPROVAL_OUTDATED`, `RESUME_CONFLICT`, `PROJECT_EXISTS`, `REPOSITORY_UNAVAILABLE`, `TASK_ACTIVE`)
  - `VALIDATION_ERROR` (`400` / `422` com `errors[]` por campo)
  - `RATE_LIMITED` (`429`) / `DEPENDENCY_UNAVAILABLE` (`503`) / `SERVER_ERROR` (`5xx`)
  - `CONTRACT_MISMATCH` (falha na validação Zod do payload recebido)
- Nenhum componente React importa `fetch` diretamente.

### 3.2. Adaptadores e validação de contrato com Zod (`services/api/openapiAdapters.ts`)

Cada resposta passa por schema Zod antes de entrar no cache do TanStack Query. Os adaptadores de `openapiAdapters.ts` normalizam os payloads do contrato `0.1.1-draft` (`SystemStatus`, `VersionInfo`, `ProjectPage`, `ProjectInspection`, `TaskPage`, `Task`, `Plan`, `TaskTransition`, `Agent`) ignorando campos futuros desconhecidos (`api-conventions.md` §1) e enviando payloads estritos (`additionalProperties: false`) em `POST /projects`, `POST /tasks/{id}/approve`, `POST /tasks/{id}/reject` e `POST /session`.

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
