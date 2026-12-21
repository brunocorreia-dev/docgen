# DocGen — Guia de integração para o Frontend

| Campo | Valor |
|---|---|
| Documento | Como a GUI Web consome a API local |
| Status | **Rascunho** (contrato `0.2.0-draft`) |
| Data | 2026-12-19 |
| Público | Responsável pelo Frontend (Antigravity) |
| Relacionados | [openapi.yaml](openapi.yaml), [Convenções](api-conventions.md), [Changelog do contrato](CHANGELOG.md), [Arquitetura de destino](../architecture/target-architecture.md) |

## 0. O que já existe e o que ainda não existe

| Parte | Estado |
|---|---|
| Contrato `openapi.yaml` (System, Projects, Tasks, Agents, Events) | **Rascunho** publicado; pode mudar até ser marcado como estável |
| Servidor (`docgen serve`, `docgen ui`) | Ainda não implementado (fase B4 do [roadmap](../implementation/backend-roadmap.md)) |
| Regras das tarefas (estados, aprovação, cancelamento, retomada) | Implementadas no Core (B3) e usáveis pela CLI (`docgen task`, `docgen plan`). Os endpoints chegam na B4 com as mesmas regras e os mesmos códigos de erro. Nenhuma tarefa é criada por pedido antes da B7 |
| Memory, Architecture, Executions, Models | Ainda não estão no contrato; entram nas fases B5 a B8 |

Até o servidor existir, use **mocks gerados do contrato**. Os exemplos do `openapi.yaml` servem de
dados de mock.

## 1. Sessão

1. O usuário roda `docgen ui`. O servidor sobe em `127.0.0.1:<porta>` e o navegador abre
   `http://127.0.0.1:<porta>/#code=<código>`.
2. A GUI lê o código **do fragmento** (`location.hash`), remove-o da barra de endereço
   (`history.replaceState`) e envia `POST /api/v1/session` com `{ "code": "<código>" }`.
3. A resposta `204` define o cookie `docgen_session` (`HttpOnly; SameSite=Strict`). O navegador o
   envia sozinho nas próximas requisições, inclusive no `EventSource`.
4. O código vale **uma vez** e por **60 segundos**. Com `401`, a GUI mostra "abra de novo com
   `docgen ui`"; não há login por senha.
5. `DELETE /api/v1/session` encerra a sessão.

A GUI **não** guarda token em `localStorage` nem em variável global: o cookie `HttpOnly` não é
legível por JavaScript, de propósito.

## 2. Desenvolvimento local

- A API não tem CORS. Em desenvolvimento, configure o servidor do frontend para fazer **proxy** de
  `/api` para `http://127.0.0.1:<porta>` e mantenha a GUI na mesma origem.
- O servidor confere `Host` e `Origin`: o proxy deve reescrever `Host` para `127.0.0.1:<porta>` e
  repassar `Origin` como `http://127.0.0.1:<porta>`. Caso contrário, o resultado é `403
  FORBIDDEN_ORIGIN`.
- Em produção, o Java serve os arquivos estáticos da GUI na mesma porta. A entrega do build (pasta e
  formato) será combinada antes da fase B9.

## 3. Cliente TypeScript

- Gere o cliente a partir de `docs/api/openapi.yaml`, com a ferramenta que preferir. O backend não
  publica um cliente pronto.
- Trate `x-status: draft` como sujeito a mudança: acompanhe o [CHANGELOG](CHANGELOG.md).
- Ignore campos desconhecidos e trate valores novos de `EventType` e de `code` de erro sem quebrar.

## 4. Erros

- Sempre `application/problem+json`; decida pelo campo **`code`**.
- `errors[]` traz erros por campo para formulários (`field` é o nome do campo JSON enviado).
- Mostre `traceId` em mensagens de erro inesperado, para o usuário poder relatar.

| `code` | O que a GUI faz |
|---|---|
| `UNAUTHENTICATED` | Pede para abrir de novo com `docgen ui` |
| `VALIDATION_FAILED` | Marca os campos de `errors[]` |
| `INVALID_STATE` | Recarrega a tarefa: o estado mudou por outra via (CLI, evento perdido) |
| `APPROVAL_OUTDATED` | Recarrega o plano e pede uma nova aprovação |
| `RESUME_CONFLICT` | Mostra o `detail` (os arquivos que mudaram). A tarefa continua `FAILED`; a saída é restaurar os arquivos ou cancelar |
| `DEPENDENCY_UNAVAILABLE` | Mostra qual componente está fora (`GET /system/status`) |
| `RATE_LIMITED` | Espera o `Retry-After` |

## 5. Eventos em tempo real (SSE)

```js
const source = new EventSource('/api/v1/events'); // ou ?taskId=<id>
source.addEventListener('task.state_changed', (e) => {
  const event = JSON.parse(e.data); // { id, type, timestamp, taskId, executionId, payload }
});
```

- O `EventSource` reconecta sozinho e envia `Last-Event-ID`; o servidor repete, em ordem, o que
  foi perdido enquanto ainda guarda os eventos (pelo menos os últimos 10 000 ids), e depois segue
  ao vivo.
- Sem `Last-Event-ID`, o stream começa no evento mais novo: só chega o que acontecer depois.
  Carregue o estado inicial pelos endpoints REST **depois** de abrir o stream, para não perder
  nada entre as duas coisas.
- Se receber **`stream.reset`**, recarregue o que está na tela pelos endpoints REST: houve eventos
  que não podem mais ser repetidos (id malformado, de outro servidor ou antigo demais). O `id` do
  reset é o do evento mais novo, então a próxima reconexão continua dali.
- O estado de verdade está nos endpoints REST; os eventos dizem **quando** recarregar ou atualizar.
- Ids têm 16 dígitos decimais (`0000000000000042`), crescem na ordem em que as mudanças foram
  gravadas e podem pular números. Compare como texto ou como número; não presuma que são
  consecutivos.
- Após 15 s sem eventos chega um comentário `: keep-alive`, que o `EventSource` ignora.
- O stream termina quando a sessão termina (`DELETE /session`) ou o servidor para. O
  `EventSource` tenta reconectar; depois de um logout, feche-o (`source.close()`).
- Cada sessão abre no máximo **4** streams. O 5º recebe `429 RATE_LIMITED`, e o `EventSource`
  dispara `error` sem reconectar. Prefira um stream geral e filtre por `taskId` no cliente;
  use `?taskId=` só numa tela dedicada a uma tarefa.
- Erros antes do primeiro byte vêm como Problem Details: `401` sem sessão, `404` para um `taskId`
  que não existe, `400` para um `taskId` que não é UUID, `406` se o `Accept` excluir
  `text/event-stream`.

### 5.1. Envelope e tipos

Todo evento tem `id`, `type`, `timestamp`, `taskId`, `executionId` e `payload`, sempre presentes;
`taskId` e `executionId` vêm `null` quando não se aplicam. Os payloads abaixo são o **mínimo
garantido**; podem ganhar campos.

**Emitidos hoje:** `stream.reset`, `task.created`, `task.state_changed`, `task.failed` e
`task.completed`. Os outros chegam com os agentes (B7); trate-os desde já, mas não espere recebê-los
antes disso.

| `type` | Quando | `payload` |
|---|---|---|
| `stream.reset` | Replay impossível | `{}` |
| `task.created` | Tarefa criada | `{ "projectId", "request" }` |
| `task.state_changed` | Toda transição | `{ "from", "to", "reason", "actor" }`; `actor` é `USER`, `AGENT` ou `SYSTEM` e `reason` pode ser `null` |
| `task.step_started` | Etapa do plano começou | `{ "index", "title" }` |
| `task.step_completed` | Etapa terminou | `{ "index", "title", "outcome": "SUCCEEDED" \| "FAILED" \| "SKIPPED" }` |
| `task.progress` | Progresso dentro de uma etapa | `{ "completedSteps", "totalSteps", "message" }` |
| `task.failed` | Tarefa foi para `FAILED` | `{ "code", "message", "recoverable" }` |
| `task.completed` | Tarefa foi para `COMPLETED` | `{ "summary" }` |
| `agent.activity` | Um agente começou ou terminou algo | `{ "agentId", "activity", "status": "STARTED" \| "FINISHED" }` |
| `tool.result` | Uma ferramenta de agente terminou | `{ "agentId", "tool", "outcome", "summary" }` |
| `execution.log` | Linha de log de uma execução | `{ "level", "message" }` |

Textos vindos de arquivos, modelos ou comandos (`summary`, `message`) são **dados não confiáveis**:
exiba sempre como texto, nunca como HTML.

## 6. Máquina de estados da tarefa

Os 11 estados e as transições estão na [arquitetura de destino §5.2](../architecture/target-architecture.md#52-estados-e-transições).
Para a GUI:

| Estado | Ações disponíveis |
|---|---|
| `WAITING_APPROVAL` | `approve` e `reject`, com o `kind` de `pendingApproval` e a `version` **do plano que o usuário leu** (`Plan.version`), nunca uma versão que ele não viu |
| Qualquer estado não final | `cancel` |
| `FAILED` com `failure.recoverable = true` | `resume` |
| `COMPLETED`, `CANCELLED`, `FAILED` sem recuperação | Nenhuma |

Não decida transições no cliente: chame a ação e use a resposta (ou `409 INVALID_STATE`).

- `cancel` responde `202` com a tarefa. Até a B7 ela já vem `CANCELLED`; depois, pode vir ainda no
  estado da etapa em andamento, e o estado final chega pelo evento `task.state_changed`. Use o
  estado da resposta, não presuma `CANCELLED`.
- `resume` devolve a tarefa no estado do último checkpoint (ou `CREATED`), não em `EXECUTING`.
- Uma tarefa que estava trabalhando quando o DocGen fechou aparece como `FAILED` com
  `failure.code = INTERRUPTED` e `recoverable = true`. Nada é retomado sozinho: mostre a ação
  `resume`.

## 7. Como as mudanças chegam até você

1. O backend altera `openapi.yaml` no mesmo PR que altera o código.
2. O [CHANGELOG](CHANGELOG.md) diz o motivo, os endpoints afetados e se a mudança é compatível.
3. Os exemplos do contrato são atualizados junto.
4. O responsável pelo Frontend é avisado antes do merge.
