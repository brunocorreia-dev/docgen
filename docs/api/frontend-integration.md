# DocGen — Guia de integração para o Frontend

| Campo | Valor |
|---|---|
| Documento | Como a GUI Web consome a API local |
| Status | **Rascunho** (contrato `0.7.0-draft`) |
| Data | 2026-12-22 |
| Público | Responsável pelo Frontend (Antigravity) |
| Relacionados | [openapi.yaml](openapi.yaml), [Convenções](api-conventions.md), [Changelog do contrato](CHANGELOG.md), [Arquitetura de destino](../architecture/target-architecture.md) |

## 0. O que já existe e o que ainda não existe

| Parte | Estado |
|---|---|
| Contrato `openapi.yaml` (System, Projects, Tasks, Executions, Reviews, Agents, Events, Memory, Architecture) | **Rascunho** publicado; pode mudar até ser marcado como estável |
| Servidor `docgen serve` | **Implementado (B4 a B7.3).** Serve System, Session, Projects, Tasks, Executions, Reviews, Agents, Events (SSE), Memory e Architecture em `http://127.0.0.1:7311` |
| Agents | **Implementado (B7.3).** Os sete agentes: `GET /agents` e `GET /tasks/{taskId}/activity` (seção 10) |
| Executions e Reviews | **Implementado (B7.3).** Executar um plano, decidir sobre cada alteração e correção, acompanhar (seção 11) e ler a revisão (seção 12) |
| `docgen ui` (abre o navegador com o código de sessão) e a GUI servida pelo Java | Ainda não implementado (B9). Até lá, use a sessão de desenvolvimento da seção 2.1 |
| Regras das tarefas (estados, aprovação, cancelamento, retomada) | Implementadas no Core (B3) e servidas pelos endpoints de Tasks com os mesmos códigos de erro. `POST /tasks` cria a tarefa e os agentes a levam até um plano (B7.1). Um plano aprovado fica em `APPROVED` até alguém chamar `POST /tasks/{taskId}/execute` (B7.2) |
| Memory | **Implementado (B5).** Estado, vault, busca, notas e propostas (seção 8), com eventos SSE desde a B7.3 |
| Architecture | **Implementado (B6).** Mapa do projeto, dependências e busca de trechos (seção 9). Análise com IA iniciada pela API desde a B7.3 |
| Models | Ainda não está no contrato; entra na fase B8 |

Os testes de conformidade do backend conferem cada resposta do servidor contra o `openapi.yaml`.
Os exemplos do contrato continuam servindo de dados de mock para os testes da GUI.

## 1. Sessão

Este é o fluxo da GUI entregue. O `docgen ui` chega na B9; até lá, use a sessão de
desenvolvimento da [seção 2.1](#21-sessão-de-desenvolvimento-provisória-até-a-b9).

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

- Rode o servidor com `docgen serve` (porta padrão `7311`; `--port <n>` escolhe outra, e
  `--port 0` deixa o sistema escolher). Ele imprime o endereço quando está pronto e para com
  `Ctrl+C` (ou `kill <PID>`).
- O servidor grava `<pasta de dados>/runtime/server.json` (permissão `0600`) com endereço, porta,
  PID, versão do contrato e o **token** de acesso. O arquivo some quando o servidor para. A pasta de
  dados padrão é `~/.local/share/docgen` no Linux, `~/Library/Application Support/DocGen` no macOS e
  `%LOCALAPPDATA%\DocGen` no Windows; `--data-dir` ou `DOCGEN_DATA_DIR` escolhem outra.
- A API não tem CORS. Em desenvolvimento, configure o servidor do frontend para fazer **proxy** de
  `/api` para `http://127.0.0.1:<porta>` e mantenha a GUI na mesma origem.
- O servidor confere `Host` e `Origin`: o proxy deve reescrever `Host` para `127.0.0.1:<porta>` e
  repassar `Origin` como `http://127.0.0.1:<porta>`. Caso contrário, o resultado é `403
  FORBIDDEN_ORIGIN`. O proxy deve repassar `Sec-Fetch-Site` sem alterar: é essa conferência que
  recusa um site de fora que tente usar o proxy.
- Em produção, o Java serve os arquivos estáticos da GUI na mesma porta. A entrega do build (pasta e
  formato) será combinada antes da fase B9.

### 2.1. Sessão de desenvolvimento (provisória, até a B9)

Quem emite o código de sessão da seção 1 é o `docgen ui`, que chega na B9. Até lá, o navegador não
consegue uma sessão no servidor real. A saída provisória fica **só no proxy de desenvolvimento**:

1. O proxy lê `token` de `runtime/server.json` a cada requisição (o token muda a cada `serve`).
2. O proxy acrescenta `Authorization: Bearer <token>` à requisição que repassa para `/api`.
3. O token fica no processo do servidor de desenvolvimento. Ele **não** vai para o código do
   navegador, para o `localStorage` nem para o bundle.

Condições para usar essa saída:

- O servidor de desenvolvimento escuta só em `127.0.0.1` e recusa `Host` desconhecido (proteção
  contra DNS rebinding). Com o token no proxy, qualquer página servida por ele fala com a API.
- Ela não existe no build de produção. O fluxo da seção 1 continua sendo o da GUI entregue.
- O servidor não registra o token em log, e o proxy também não deve registrar.

**O token do proxy não dá mais poder que a sessão real:** declarar, remover e ligar comandos do projeto
responde `403 TOKEN_REQUIRED` também por aqui (seção 11). O servidor reconhece o navegador por `Origin`
e pelos cabeçalhos `Sec-Fetch-*`, que uma página não consegue mudar. Por isso o proxy **não pode
removê-los**: reescrever `Origin`, como a seção 2 pede, está certo.

Com o token, `POST /api/v1/session` não é necessário. O `EventSource` passa pelo proxy e recebe o
mesmo cabeçalho.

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
| `APPROVAL_OUTDATED` | Recarrega o plano ou a operação e pede uma nova aprovação |
| `RESUME_CONFLICT` | Mostra o `detail` (os arquivos que mudaram). A tarefa continua `FAILED`; a saída é restaurar os arquivos e chamar `resume`, ou chamar `replan` |
| `MODEL_NOT_CHOSEN` | Pede um modelo e repete `POST /tasks` com `model` |
| `WRITE_NOT_ALLOWED` | Explica que o projeto não permite escrita e oferece ligar (`PATCH /projects/{projectId}` com `repositoryWriteAllowed`) |
| `TOKEN_REQUIRED` | Mostra o comando da CLI: a ação não existe na GUI |
| `DEPENDENCY_UNAVAILABLE` | Mostra qual componente está fora (`GET /system/status`) |
| `RATE_LIMITED` | Espera o `Retry-After` |
| `NOTE_EXISTS` | Já existe nota com a mesma categoria, projeto e título: oferece abrir a existente (o id está no `detail`) |
| `NOTE_CONFLICT` | O texto da nota mudou desde a leitura: recarrega a nota e mostra a versão nova antes de deixar salvar de novo |
| `NOTE_READ_ONLY` | A nota é do usuário, fora de `DocGen/` no vault: desabilita a edição dela |
| `VAULT_NOT_CONNECTED` | Oferece conectar um vault |
| `VAULT_UNAVAILABLE` | Mostra que o vault não pode ser usado agora e o motivo, que vem no `detail`; a busca continua funcionando com a última leitura |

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

**Emitidos hoje:** todos os da tabela. `executionId` vem preenchido nos eventos de uma execução
(`task.step_started`, `task.step_completed`, `task.progress`, `execution.log` e `review.finished`).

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
| `review.finished` | Uma revisão terminou | `{ "review", "state": "DONE" \| "FAILED", "verdict", "findings" }`; `review` é o número, `findings` é a quantidade e `verdict` só vem com `DONE` |
| `analysis.state_changed` | Uma análise com IA entrou na fila ou mudou de estado | `{ "projectId", "analysisId", "state", "failureCode" }`; `failureCode` só vem preenchido com `FAILED` |
| `memory.note_changed` | O DocGen criou, mudou ou decidiu uma nota | `{ "noteId", "projectId", "change": "CREATED" \| "UPDATED" \| "PROPOSED" \| "APPROVED" \| "REJECTED" }`; `taskId` vem no envelope quando a nota é de uma tarefa |
| `memory.status_changed` | O vault foi conectado ou desconectado, ou uma varredura achou mudanças | `{ "connected" }` |

Textos vindos de arquivos, modelos ou comandos (`summary`, `message`) são **dados não confiáveis**:
exiba sempre como texto, nunca como HTML.

## 6. Máquina de estados da tarefa

Os 11 estados e as transições estão na [arquitetura de destino §5.2](../architecture/target-architecture.md#52-estados-e-transições).
Para a GUI:

| Estado | Ações disponíveis |
|---|---|
| `WAITING_APPROVAL` | `approve` e `reject`, com o `kind` de `pendingApproval` e a `version` **do que o usuário leu** (`Plan.version` ou `Operation.number`), nunca uma versão que ele não viu |
| `APPROVED` | `execute` |
| Qualquer estado não final | `cancel` |
| `FAILED` com `failure.recoverable = true` | `resume`; `replan`, se já houve um plano |
| `COMPLETED`, `CANCELLED`, `FAILED` sem recuperação | Nenhuma |

Não decida transições no cliente: chame a ação e use a resposta (ou `409 INVALID_STATE`).

- `cancel` responde `202` com a tarefa já em `CANCELLED`. O agente pode levar um instante para parar
  e ainda aparecer `BUSY` em `GET /agents`; nada que ele faça depois muda a tarefa.
- `resume` devolve a tarefa no estado do último checkpoint: `CREATED` ou `PLANNING` antes de executar,
  `EXECUTING` depois. Não presuma qual: use a resposta.
- Uma tarefa que estava trabalhando, ou esperando a vez, quando o DocGen fechou aparece como `FAILED` com
  `failure.code = INTERRUPTED` e `recoverable = true`. Nada é retomado sozinho: mostre a ação
  `resume`.

## 7. Como as mudanças chegam até você

1. O backend altera `openapi.yaml` no mesmo PR que altera o código.
2. O [CHANGELOG](CHANGELOG.md) diz o motivo, os endpoints afetados e se a mudança é compatível.
3. Os exemplos do contrato são atualizados junto.
4. O responsável pelo Frontend é avisado antes do merge.

## 8. Memória

A memória funciona sem vault: as notas ficam no banco do DocGen. Com um vault do Obsidian
conectado, as notas do DocGen viram arquivos em `DocGen/` no vault, e as pastas incluídas pelo
usuário são lidas sem nunca serem mudadas.

- **Estado.** `GET /memory` diz se há vault (`vault: null` quando não há), se a pasta está
  acessível (`vault.available`) e quantas notas há (`notes.active`, `notes.proposed` e onde ficam).
  `memory: DISABLED` em `GET /system/status` é o estado normal sem vault, não um alerta.
- **Editar sem perder mudança.** Leia a nota com `GET /memory/notes/{noteId}` e mande o
  `contentHash` lido como `baseHash` no `PATCH`. Se o usuário mudou a nota no Obsidian nesse meio
  tempo, a resposta é `409 NOTE_CONFLICT` e nada muda. O hash cobre só o texto, não o título.
- **Só leitura.** Uma nota com `managed: false` não pode ser editada pelo DocGen; o `PATCH` nela
  responde `409 NOTE_READ_ONLY`. `editedOutside: true` diz que o usuário mudou no Obsidian uma nota
  que o DocGen escreveu: ela continua editável.
- **Propostas.** O que um agente escreve chega como `state: PROPOSED` e espera o usuário decidir com
  `POST .../approve` ou `POST .../reject` (este apaga a proposta). `GET /memory/notes?state=PROPOSED`
  lista as pendentes. Uma proposta com `revisionOf` muda a nota indicada; ao ser aprovada, quem fica é
  a nota original, com o texto novo.
- **Busca.** `GET /memory/search?q=...` acha só notas ativas, pelas palavras. `snippet` e `body` são
  texto do usuário ou do modelo: **dados não confiáveis**, exiba como texto, nunca como HTML ou
  Markdown renderizado sem sanitização.
- **Atualização da tela.** `memory.note_changed` avisa que uma nota mudou pelo DocGen, e
  `memory.status_changed`, que o vault foi conectado, desconectado ou mudou por fora. Nenhum traz o
  texto da nota: leia de novo o que está na tela. Quem edita um arquivo no Obsidian só gera evento na
  próxima varredura do vault.
- **Notas de uma tarefa.** Quando uma tarefa termina, o DocGen guarda um relatório dela (categoria
  `SESSION`, `origin: TASK`), e o Memory Agent pode propor até 3 notas, que esperam em `PROPOSED`.
  Elas passam a existir junto com `COMPLETED`: antes disso não há o que mostrar, e uma tarefa cancelada
  ou que falhou não tem nenhuma. Com um vault conectado, o relatório é criado com `store: INTERNAL` e
  passa a `VAULT` em seguida, com um `memory.note_changed` de `change: UPDATED`.

## 9. Arquitetura do projeto

O mapa é calculado sem modelo: funciona com a engine e o Ollama desligados.

- **Uma chamada para a tela.** `GET /projects/{projectId}/architecture` traz os módulos com as
  ligações entre eles, as linguagens, as tecnologias, os pontos de entrada, a documentação e o resumo
  da última análise com IA. Dá para desenhar o grafo só com ela: `Module.manifest` é o id do nó,
  `internalDependencies` são as arestas e `parent` é o agrupamento. Um grafo pode ter ciclos.
- **Lista de dependências.** Só quando o usuário abrir um módulo:
  `GET .../architecture/dependencies?module=<manifest>`. O valor é um caminho: use
  `encodeURIComponent`.
- **Quando recarregar.** O servidor refaz o mapa sozinho quando um arquivo mudou; basta repetir o
  `GET`. Não há evento SSE de arquivo mudado. `refresh=true` é para um botão "refazer", não para
  todo carregamento. Num repositório grande, a primeira chamada pode levar alguns segundos.
- **Estados da tela.** `stale: true`: mostre o mapa com um aviso de que a pasta do projeto não está
  acessível. `409 REPOSITORY_UNAVAILABLE`: não há mapa guardado. `modules: []`: projeto sem
  manifesto conhecido, o que não é erro. `Module.error`: só aquele manifesto não pôde ser lido.
  `Module.partial`: o build pode acrescentar dependências que o DocGen não vê.
- **Resumo da IA.** `analysis: null` é "ainda sem análise". Quando existe, mostre `createdAt` e
  `model`: a análise tem data própria e pode ser mais antiga que o mapa.
- **Pedir uma análise.** `POST /projects/{projectId}/analyses` com `{ "model" }`, ou `{}` para usar o
  modelo das configurações. A resposta vem na hora, com a análise em `PENDING`; um modelo local leva
  minutos. Acompanhe por `analysis.state_changed` e, para mostrar o progresso, repita o
  `GET .../analyses/{analysisId}` a cada um ou dois segundos: o progresso não vira evento.
  - `SUCCEEDED`: o `report` está na análise, e o mapa passa a trazer o resumo dela.
  - `FAILED`: mostre `failure.message`. `ENGINE_UNAVAILABLE` e `PROVIDER_UNAVAILABLE` pedem para
    olhar a engine e o Ollama; `MODEL_NOT_FOUND`, para instalar o modelo.
  - Ao recarregar a página, `GET .../analyses` acha a que ainda está em andamento.
  - `409 INVALID_STATE` no `POST`: já há uma em andamento. Leve o usuário até ela.
  - `report.context` lista o que foi enviado ao modelo e o que ficou de fora, com o motivo. Vale
    mostrar: é como o usuário confere que nada sensível saiu.
- **Busca de trechos.** `GET .../snippets?q=...` mostra o que um agente receberia para o mesmo
  pedido. `text` é código do repositório: **dado não confiável**, exiba como texto. Segredos já vêm
  como `[REDACTED]`. `partial: true` avisa que o repositório é grande demais para a busca cobrir tudo.

## 10. Agentes

Criar uma tarefa põe os agentes para trabalhar; não há outra chamada para "iniciar".

1. Abra o stream de eventos e chame `POST /tasks` com `projectId`, `request` e, se o usuário
   escolheu, `model`. A resposta é imediata, com a tarefa em `CREATED`.
2. Acompanhe por `task.state_changed`. Sem erro, o caminho é `ANALYZING`, `PLANNING` e
   `WAITING_APPROVAL`. Com um modelo local isso leva de segundos a vários minutos: mostre progresso, não
   um tempo limite.
3. Em `WAITING_APPROVAL`, leia `GET /tasks/{taskId}/plan` e ofereça aprovar ou recusar. A recusa com
   comentário faz o Planner tentar de novo e gera uma nova `version`.

- **Uma tarefa por vez.** Os agentes trabalham em fila. Uma segunda tarefa fica em `CREATED` até a
  primeira parar; isso não é erro.
- **Atividade.** Ao abrir uma tarefa, leia `GET /tasks/{taskId}/activity`; depois siga os eventos
  `agent.activity` e `tool.result`. Eles não trazem `sequence`: para não repetir nem perder linhas,
  use o evento como aviso e leia de novo com `after` igual à última `sequence` recebida.
- **Ferramentas.** `outcome: REFUSED` quer dizer que o modelo pediu algo que o agente não pode usar, e
  nada foi executado. `FAILED` rodou sem resultado (por exemplo, um arquivo que não existe). Os dois são
  normais: o agente segue trabalhando.
- **Falha.** `failure.message` diz o motivo e `resume` tenta de novo com o mesmo pedido e o mesmo modelo.
  Os códigos mais comuns estão no [CHANGELOG](CHANGELOG.md), na versão `0.5.0-draft`.
- **Riscos.** Os itens de `Plan.risks` que começam com `[DocGen]` foram conferidos pelo Java. Os outros
  foram escritos pelo modelo e podem estar errados ou faltando.

## 11. Execução

Aprovar o plano não muda nada no projeto. Executar é outra decisão, e cada coisa que o Executor quer
fazer é mais uma.

1. Com a tarefa em `APPROVED`, chame `POST /tasks/{taskId}/execute`. Se vier `409 WRITE_NOT_ALLOWED`,
   explique que o projeto não permite escrita e ofereça ligar.
2. Quando a tarefa entrar em `WAITING_APPROVAL` com `pendingApproval.kind = OPERATION`, leia
   `GET /tasks/{taskId}/operations/{version}` e mostre o que está sendo pedido.
3. Decida com `approve` ou `reject`, com `kind: OPERATION` e o número da operação lida.
4. Repita até `COMPLETED` ou `FAILED`.

- **Tipos de operação.** `CHANGE_SET` cria e modifica arquivos. `DELETION` só remove e é sempre pedida
  à parte: deixe claro que apaga. `COMMAND` roda um comando declarado: mostre `command.line` inteiro.
  `CORRECTION` pergunta se o usuário quer mais uma etapa: mostre `correction.cause` e o que ela fará.
- **Correção.** Aceitar não muda nenhum arquivo: a etapa entra na execução e cada alteração dela é
  pedida como as outras. Recusar encerra a tarefa. Diga isso ao lado do botão, porque nos outros tipos
  recusar não encerra nada.
- **Etapas que aparecem.** `steps` pode crescer: `DOCUMENTATION` antes das verificações e `CORRECTION`
  depois de aceita. A barra de progresso precisa aceitar um total que aumenta.
- **O que mostrar.** `diffs` está na ordem de `files`, em formato unificado. `warnings` são avisos do
  DocGen e devem ficar junto do diff. `summary` foi escrito pelo modelo e pode não corresponder à
  alteração: o que vale é o diff.
- **Dado não confiável e sensível.** Diffs, saídas e resumos são texto: nunca HTML. O diff mostra o
  arquivo como ele é, com segredos se houver: não registre em log nem guarde no navegador.
- **Recusar.** Um `CHANGE_SET` recusado volta ao Executor com o comentário e chega outro, com número
  novo. Uma `DELETION` ou um `COMMAND` recusado fica de fora e a tarefa segue. Para parar tudo, use
  `cancel`.
- **`OUTDATED`.** Um arquivo mudou entre a aprovação e a escrita, ou o comando mudou: outra declaração,
  comandos desligados ou pré-aprovação retirada. Nada foi feito, `comment` diz o motivo, e o que ainda
  for necessário é pedido de novo com outro número.
- **Reversão incompleta.** `failure.code = ROLLBACK_INCOMPLETE` é a única falha de escrita que deixa
  arquivos mudados. Mostre `failure.message` inteira, com destaque: ela diz quais são. `resume` termina
  a escrita e `replan` parte do que está no disco. Se a tarefa foi cancelada no meio, não há `failure`:
  a lista fica em `comment` da operação, que termina em `FAILED`.
- **`comment`.** Só são palavras do usuário quando `status` é `REJECTED`; nos outros casos quem fala é o
  DocGen.
- **Verificações.** Comandos com `verification: true` rodam depois da última etapa; a operação tem
  `stepIndex: null`. Se um falhar, o Debugger investiga e pode propor uma `CORRECTION`. Sem correção,
  ou recusada, a tarefa vai para `FAILED` com `VALIDATION_FAILED`; depois de todas as rodadas, com
  `ITERATION_LIMIT`. O usuário corrige o arquivo e chama `resume`, que só repete as verificações, ou
  chama `debug`, que faz o mesmo e devolve as rodadas de correção.
- **Um resultado é do momento em que rodou.** Uma operação `COMMAND` com `exitCode: 0` diz que a
  verificação passou naquela hora, não que vale para os arquivos de agora: o usuário pode ter editado
  algo depois. Não derive dela um selo de "verificado"; quem compara com o disco é a revisão, nos
  achados com `source: DOCGEN` e `category: TESTS`.
- **Comandos do projeto.** `GET /projects/{projectId}/commands` serve para mostrar. Declarar, remover e
  ligar só pela CLI (`403 TOKEN_REQUIRED` para qualquer navegador): não faça tela para isso.
- **Acompanhar.** Use os eventos da seção 5.1 como aviso e leia de novo `GET /executions/{executionId}`.
  O log completo está em `GET /executions/{executionId}/log`, com `after` como na atividade.

## 12. Revisão

No fim de cada execução que mudou algo, o Reviewer compara os arquivos de antes com os de agora. Não há
chamada para isso: a tarefa passa por `REVIEWING` e `review.finished` avisa que acabou.

- **Ler.** `GET /tasks/{taskId}/reviews` traz todas, da mais antiga para a mais nova. Mostre a última.
  Lista vazia: a tarefa não chegou lá ou não mudou nada.
- **Veredito.** `APPROVED` é "nada grave foi achado". Não mostre como garantia: um modelo pode deixar
  passar um erro e apontar um que não existe.
- **Achados.** Já vêm na ordem do que resolver primeiro. `source: DOCGEN` veio de uma regra do DocGen e
  só informa; `MODEL` foi escrito pelo modelo. `path` do modelo pode não existir: não transforme em
  link sem conferir.
- **Revisão que falhou.** `state: FAILED` traz `failure` com o motivo e não derruba a tarefa, que
  termina sem revisão. Mostre "não foi revisado", nunca "aprovado".
- **Pedir outra.** `POST /tasks/{taskId}/reviews` só vale para tarefa terminada que mudou arquivos. A
  resposta vem em `RUNNING`. O resultado não altera a tarefa, nem quando pede mudanças: para corrigir,
  o usuário cria outra tarefa.
- **Dado não confiável.** `summary`, `message`, `suggestion` e `correction` são texto de modelo: exiba
  como texto, nunca como HTML.
