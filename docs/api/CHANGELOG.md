# Changelog do contrato da API local

Formato: cada versão lista o motivo, os endpoints afetados e se a mudança é compatível
([convenções §1](api-conventions.md#1-versão-e-compatibilidade)). Toda entrada é avisada ao
responsável pelo Frontend antes do merge.

## 0.7.0-draft — 2026-12-22 (fase B7, terceira entrega)

Vale a partir da mesclagem da `backend` na `main` (PR da B7.3). **Compatível:** acrescenta operações,
schemas, campos e valores de enum. Nenhum campo que já existia mudou de formato ou de nome.

**Motivo:** a B7.3 completa o fluxo de engenharia (D-49). O resultado de uma execução passa a ser
revisado, uma verificação que falha passa a ser investigada, e a correção só acontece se o usuário
aceitar. Entra também a análise com IA iniciada pelo servidor, que faltava desde a B6.

**Operações novas (todas `x-status: draft`):**

| Operação | O que faz |
|---|---|
| `GET /tasks/{taskId}/reviews` e `/reviews/{number}` | Revisões do que a tarefa mudou (`Review`), com os achados |
| `POST /tasks/{taskId}/reviews` | Pede outra revisão de uma tarefa terminada (`201`, com `Location`). A tarefa não muda |
| `POST /projects/{projectId}/analyses` | Pede a análise do projeto, a mesma do `docgen analyze` (`201`, com `Location`). A resposta não espera o modelo |
| `GET /projects/{projectId}/analyses` e `/analyses/{analysisId}` | As 20 análises mais novas, sem o relatório, e uma análise com progresso, falha e relatório (`Analysis`) |
| `POST /projects/{projectId}/analyses/{analysisId}/cancel` | Cancela a análise (`202`) |
| `POST /tasks/{taskId}/debug` | Volta a uma tarefa parada em `VALIDATION_FAILED` ou `ITERATION_LIMIT`, com todas as rodadas de correção de volta |

**O que muda no que já existia:**

| Onde | O que muda |
|---|---|
| `Operation.kind` | Valor novo `CORRECTION`: propõe mais uma etapa. O campo novo `correction` traz origem, causa, título, descrição e arquivos; é `null` nos outros tipos |
| `POST /tasks/{taskId}/approve` e `/reject` | Aceitar uma `CORRECTION` só acrescenta a etapa: cada alteração dela ainda é pedida. Recusar encerra a tarefa, em `FAILED` se veio de uma verificação e em `COMPLETED` se veio da revisão |
| `ExecutionStep` | Campos novos `origin` (`PLAN`, `DOCUMENTATION`, `CORRECTION`), `description` e `files` |
| `Task.progress.totalSteps` | Pode **crescer** durante a execução, porque etapas são acrescentadas |
| `GET /agents` | Sete agentes, com as capacidades novas `REVIEW_CHANGES`, `DIAGNOSE_FAILURES` e `PROPOSE_NOTES` |
| `GET /events` | Tipos novos `review.finished`, `analysis.state_changed`, `memory.note_changed` e `memory.status_changed` |
| `failure.code` | Valor novo `ITERATION_LIMIT`, recuperável: ainda falha depois de todas as correções permitidas |

**Pontos que o cliente precisa saber:**

- **Trate `CORRECTION` antes de atualizar o servidor.** Um cliente que só conhece os três tipos
  anteriores mostraria uma pergunta sem diff e sem comando.
- `verdict: APPROVED` quer dizer "nada grave foi achado", não "está certo". O veredito é calculado pelo
  DocGen a partir dos achados do modelo, que pode errar.
- Um projeto tem uma análise de cada vez: pedir outra é `409 INVALID_STATE`. O que falha depois do
  pedido, como um modelo que não está instalado, vem em `Analysis.failure`, não como erro HTTP.
- `AnalysisSummary.id` (em `Architecture.analysis`) é o id do **relatório**, que é
  `Analysis.report.id`, e não o id da análise.
- Um achado `source: DOCGEN` veio de uma regra, sem modelo, e só informa.
- Uma tarefa pode terminar em `COMPLETED` com achados abertos ou sem revisão. O motivo está na última
  transição (`GET /tasks/{taskId}/transitions`) e os achados, na última `Review`.

## 0.6.0-draft — 2026-12-22 (fase B7, segunda entrega)

Vale a partir da mesclagem da `backend` na `main` (PR da B7.2). **Compatível:** acrescenta operações,
schemas e dois códigos de erro. Nenhum campo que já existia mudou de formato.

**Motivo:** a B7.2 implementa o Executor (D-48). Um plano aprovado passa a poder ser executado: cada
alteração de arquivo, remoção e comando espera a aprovação do usuário antes de acontecer.

**Operações novas (todas `x-status: draft`):**

| Operação | O que faz |
|---|---|
| `POST /tasks/{taskId}/execute` | Começa a executar o plano aprovado (`201`, com `Location` e a `Execution`). Aprovar o plano não o executa |
| `GET /tasks/{taskId}/executions` | Execuções da tarefa. Só há mais de uma depois de replanejar |
| `GET /executions/{executionId}` e `/log` | A execução com suas etapas, e o log dela (`after` e `limit`, de 1 a 500) |
| `GET /tasks/{taskId}/operations` | O que os agentes mudaram, rodaram ou querem fazer (`Operation`), sem os diffs |
| `GET /tasks/{taskId}/operations/{number}` | Uma operação com os diffs dos arquivos ou a saída do comando (`OperationDetail`): é o que o usuário lê antes de decidir |
| `POST /tasks/{taskId}/replan` | Novo plano para uma tarefa que falhou. É a saída para `RESUME_CONFLICT` |
| `GET /projects/{projectId}/commands` | Comandos que o projeto deixa o DocGen rodar (`CommandPolicy`) |
| `PATCH /projects/{projectId}/commands`, `PUT` e `DELETE .../commands/{name}` | Ligar, declarar e remover comandos. **Só pela CLI, com o token do servidor** |

**O que muda no que já existia:**

| Operação | O que muda |
|---|---|
| `POST /tasks/{taskId}/approve` e `/reject` | `kind: OPERATION` passa a acontecer. `version` é o **número da operação**. Recusar um `CHANGE_SET` faz o Executor propor outro com o comentário; recusar uma `DELETION` ou um `COMMAND` deixa aquilo de fora e a tarefa segue |
| `POST /tasks/{taskId}/resume` | Com todas as etapas feitas, só faltam as verificações: arquivos alterados não causam mais `RESUME_CONFLICT` |
| `GET /agents` | Aparece o agente `executor`, com as capacidades novas `PROPOSE_CHANGES` e `RUN_COMMANDS` |
| `GET /events` | Passam a ser emitidos `task.step_started`, `task.step_completed`, `task.progress` e `execution.log`, com os payloads já combinados e `executionId` preenchido |

**Pontos que o cliente precisa saber:**

- Novo código `409 WRITE_NOT_ALLOWED`: o projeto não permite escrita (`repositoryWriteAllowed`). Nada
  começa.
- Novo código `403 TOKEN_REQUIRED`: o navegador não pode declarar, remover nem ligar comandos, nem com
  o token que o proxy de desenvolvimento acrescenta. É intencional (D-48): uma sessão roubada ou um
  script na página não podem escolher o que roda no computador. O proxy precisa manter `Origin` e
  `Sec-Fetch-*` na requisição; ele já faz isso. **Não
  faça tela para isso**; mostre os comandos e o comando da CLI que os altera.
- Novos valores de `failure.code`: `VALIDATION_FAILED` (um comando de verificação falhou; não é o
  código HTTP de mesmo nome), `WRITE_FAILED`, `WRITE_NOT_ALLOWED` e outros motivos de escrita recusada.
  Todos com `recoverable: true`.
- `ROLLBACK_INCOMPLETE` é outro valor novo de `failure.code`, também recuperável: uma escrita parou no
  meio e nem todos os arquivos voltaram ao que eram. `message` diz quais. **Não mostre como "nada foi
  alterado"**. `Operation.comment` guarda a lista completa, também quando a tarefa foi cancelada.
- `OperationDetail.diffs` mostra o arquivo como ele é, **com segredos, se houver**: o usuário precisa
  ver o que aprova. Não registre em log nem guarde.
- `summary` é texto do modelo; `warnings` são avisos do próprio DocGen e devem aparecer junto do diff.

## 0.5.0-draft — 2026-12-22 (fase B7, primeira entrega)

Vale a partir da mesclagem da `backend` na `main` (PR da B7.1). **Compatível:** acrescenta operações,
um campo e um código de erro. Um código HTTP muda: `POST /tasks` e `GET /agents`, que respondiam `405`
e `404` por ainda não existirem, agora funcionam.

**Motivo:** a B7.1 implementa o Orchestrator e o Planner (D-47). Uma tarefa pode ser criada por pedido
e chega sozinha até um plano esperando aprovação. Nesta entrega os agentes só leem o projeto: nenhum
plano aprovado é executado antes da B7.2, e a tarefa fica em `APPROVED`.

**Operações:**

| Operação | O que muda |
|---|---|
| `POST /tasks` | De `planned` para `draft`. Cria a tarefa (`201`, com `Location`) e não espera: o trabalho segue em segundo plano. Novo campo opcional `model` em `TaskCreate`; sem ele, vale o modelo das configurações |
| `GET /agents` | De `planned` para `draft`. Lista só os agentes que já trabalham: `orchestrator` e `planner` |
| `GET /tasks/{taskId}/activity` | **Nova.** O que os agentes fizeram na tarefa, da linha mais antiga para a mais nova (`AgentActivity`). `after` (a última `sequence` recebida) e `limit` (1 a 200, padrão 100) |
| `POST /tasks/{taskId}/cancel` | Só a descrição: a resposta já vem `CANCELLED`, como antes. O agente pode levar um instante para parar, sem efeito na tarefa |
| `POST /tasks/{taskId}/resume` e `/reject` | Mesmo formato. Agora há quem continue o trabalho: a tarefa volta a andar sozinha depois da resposta |

**Pontos que o cliente precisa saber:**

- `Task.model` é novo e está sempre presente: o modelo da tarefa, ou `null` numa tarefa criada antes
  dos agentes.
- Novo código `409 MODEL_NOT_CHOSEN`: nem o pedido nem as configurações dizem o modelo. Nenhuma tarefa
  é criada.
- Os eventos `agent.activity` e `tool.result` passam a ser emitidos, com os payloads já combinados.
- Uma tarefa que ficou em `CREATED` quando o DocGen fechou também vira `FAILED` com `INTERRUPTED`.
- Códigos mais comuns em `failure.code` nesta entrega, todos com `recoverable: true`:
  `INTERRUPTED`, `ENGINE_UNAVAILABLE`, `PROVIDER_UNAVAILABLE`, `MODEL_NOT_FOUND`, `MODEL_NOT_CHOSEN`,
  `TIMEOUT`, `CONTEXT_TOO_SMALL`, `STEP_LIMIT`, `OUTPUT_INVALID`, `REPOSITORY_UNAVAILABLE` e
  `INTERNAL_ERROR`. Trate um código desconhecido como falha genérica e mostre `failure.message`.
- `AgentActivity.summary` e `tool` podem ter texto escrito pelo modelo: são **dados não confiáveis**.
- Riscos do plano que começam com `[DocGen]` foram conferidos pelo Java, não escritos pelo modelo.

## 0.4.0-draft — 2026-12-22 (fase B6)

Vale a partir da mesclagem da `backend` na `main` (PR da B6). **Compatível:** só acrescenta
operações e schemas. Nenhum código de erro novo, e nada que já existia mudou de formato.

**Motivo:** a fase B6 implementa o Knowledge Engine (D-46): o mapa do projeto, feito sem modelo, e a
recuperação dos trechos que interessam a um pedido, sem mandar o repositório inteiro a um modelo.

**Novas operações (tag `Architecture`, todas `x-status: draft`):**

| Operação | O que faz |
|---|---|
| `GET /projects/{projectId}/architecture` | Módulos e as ligações entre eles, linguagens, tecnologias, pontos de entrada, documentação e o resumo da última análise com IA (`Architecture`). `refresh=true` refaz o mapa mesmo sem mudança aparente |
| `GET /projects/{projectId}/architecture/dependencies` | Todas as dependências que os manifestos declaram, ou só as de um módulo (`module=<manifesto>`) (`DependencyList`) |
| `GET /projects/{projectId}/snippets` | Trechos dos arquivos que respondem a uma busca, dentro de um limite de tokens: `q` (1 a 1000 caracteres), `limit` (1 a 50, padrão 10), `maxTokens` (100 a 32000, padrão 4000) (`SnippetResult`) |

**Pontos que o cliente precisa saber:**

- `Module.manifest` identifica o módulo dentro do projeto. `parent`, `internalDependencies`,
  `EntryPoint.module`, `Dependency.module` e `Dependency.target` apontam para ele.
- `generatedAt` é quando o mapa foi calculado, não a hora da resposta. O servidor só recalcula
  quando algum arquivo mudou.
- Com o repositório fora do lugar, a resposta é o último mapa com `stale: true`. Sem mapa guardado, é
  `409 REPOSITORY_UNAVAILABLE`. A busca de trechos precisa do repositório e responde sempre `409`.
- `analysis` é `null` até a primeira análise. Ela ainda só é feita por `docgen analyze`; o endpoint
  que a inicia chegou na `0.7.0-draft`.
- `Module.error` preenchido é um manifesto que o DocGen não conseguiu ler; os outros módulos continuam
  valendo. `partial: true` é um manifesto com partes que só o build resolveria (comum em Gradle).
- Nomes, títulos, trechos e o texto da análise são **dados não confiáveis**: exiba como texto.

## 0.3.0-draft — 2026-12-21 (fase B5)

Vale a partir da mesclagem da `backend` na `main` (PR da B5). **Compatível:** só acrescenta
operações, schemas e códigos de erro, e muda descrições. Nada que já existia mudou de formato.

**Motivo:** a fase B5 implementa o Memory Engine (D-38 a D-41, D-45): notas no banco ou num vault
do Obsidian, busca lexical e escrita controlada, com propostas dos agentes esperando aprovação.

**Novas operações (tag `Memory`, todas `x-status: draft`):**

| Operação | O que faz |
|---|---|
| `GET /memory` | Estado: o vault conectado (ou `null`) e a contagem de notas (`MemoryStatus`) |
| `PUT /memory/vault` | Conecta um vault, ou muda as pastas lidas do vault conectado (`VaultConnect` → `VaultConnected`) |
| `DELETE /memory/vault` | Desconecta o vault; nenhum arquivo é apagado (`MemoryStatus`) |
| `POST /memory/vault/sync` | Lê o vault de novo (`SyncReport`) |
| `GET /memory/search` | Busca lexical (BM25) nas notas ativas: `q` (1 a 500 caracteres), `projectId`, `category`, `limit` (1 a 50, padrão 10) |
| `GET /memory/notes` | Lista paginada, a mudança mais recente primeiro: `projectId`, `category`, `state`, `idPrefix`, `limit` (1 a 100, padrão 20), `cursor` |
| `POST /memory/notes` | Cria uma nota do usuário, ativa na hora (`NoteCreate` → `201` `NoteDetail`) |
| `GET /memory/notes/{noteId}` | Uma nota com o texto (`NoteDetail`) |
| `PATCH /memory/notes/{noteId}` | Muda título ou texto contra a versão lida: `baseHash` é obrigatório (`NoteUpdate`) |
| `POST /memory/notes/{noteId}/approve` | Aprova uma proposta de um agente; uma revisão é aplicada à nota que ela revisa |
| `POST /memory/notes/{noteId}/reject` | Recusa e apaga uma proposta (`204`) |

**Pontos que o cliente precisa saber:**

- `Note.contentHash` é o SHA-256 do **texto** da nota, sem o título. Mande-o como `baseHash` no
  `PATCH`; se o texto mudou desde a leitura (no Obsidian, por outro cliente), a resposta é
  `409 NOTE_CONFLICT` e nada muda. Duas mudanças só de título ao mesmo tempo não são detectadas.
- `idPrefix` em `GET /memory/notes` acha uma nota pelo começo do id, sem diferença entre maiúsculas
  e minúsculas, como o parâmetro de mesmo nome em `GET /tasks`.
- Uma nota lida de uma pasta do vault fora de `DocGen/` tem `managed: false` e `category: null`
  quando o arquivo não tem o cabeçalho do DocGen. O `PATCH` nela responde `409 NOTE_READ_ONLY`.
- Propostas (`state: PROPOSED`) não aparecem na busca. Uma proposta de mudança tem `revisionOf` com o
  id da nota que ela muda.

**Novos códigos de erro, todos `409`:** `NOTE_EXISTS` (mesma categoria, projeto e título de outra
nota), `NOTE_CONFLICT`, `NOTE_READ_ONLY`, `VAULT_NOT_CONNECTED` e `VAULT_UNAVAILABLE` (o
vault não pode ser usado agora; o `detail` diz o motivo). Um caminho de vault recusado é `400 VALIDATION_FAILED`, com o campo
`path` ou `includedFolders`. O vault indisponível é `409`, não `503`: ver
[convenções §3](api-conventions.md#3-métodos-e-códigos-http).

**Mudanças de descrição em operações que já existiam:**

- `DELETE /projects/{projectId}`: também apaga as notas do projeto no catálogo da memória. Os
  arquivos do vault ficam; a próxima leitura do vault os lista de novo, sem projeto.
- `GET /system/status`: o componente `memory` deixa de ser sempre `DISABLED`. Sem vault, continua
  `DISABLED` ("No vault connected; notes are stored in the local database."), o que não é falha e
  não baixa o estado geral. Com vault, é `UP`; com o vault inacessível, `DEGRADED`. O schema não
  mudou.
- Resposta `Conflict`: lista os cinco códigos novos.

**Sem mudança no contrato:** os records Java dos corpos de `PATCH /projects/{projectId}` e
`PATCH /memory/notes/{noteId}` geravam um campo `empty` a mais e `null` nos campos ausentes, que o
servidor recusa. Foi corrigido antes de algum comando da CLI usar esses corpos, e o Frontend não é
afetado. O teste de conformidade agora confere também os corpos de requisição.

**Ainda não:** mudanças na memória não geram eventos SSE. Os eventos `memory.*` entram na B7, com o
Memory Agent; até lá, a GUI atualiza a memória lendo de novo depois de cada ação.

**Para o Frontend:** gerar de novo o cliente TypeScript; incluir os cinco códigos novos no
tratamento de `409`; tratar `memory: DISABLED` como estado normal, não como alerta.

## 0.2.0-draft — 2026-12-21 (fase B4)

Vale a partir da mesclagem da `backend` na `main` (PR da B4).

**Motivo:** a fase B4 implementa a API. Os endpoints de System, Projects e Tasks já respondem, e
a implementação mostrou pontos que o rascunho deixava errados ou em aberto.

**Endpoints e schemas afetados:**

- Parâmetro `cursor` (todas as listas): `maxLength` passa de 200 para 1024. O cursor de projetos
  guarda o nome do último projeto da página, e um nome de 100 caracteres pode ocupar 300 bytes em
  UTF-8. Um cursor só vale com o mesmo `sort` e `order` em que foi gerado; com outro, a resposta é
  `400 VALIDATION_FAILED`.
- `VersionInfo.engineContract`: é a versão MAJOR do contrato do engine que esta versão do DocGen
  fala (`"1"`), não a versão informada pelo engine em execução. Assim `/system/version` responde
  sem esperar o engine; se o engine está no ar, quem diz é o componente `engine` de
  `/system/status`. O exemplo dizia `"1.4"`.
- `GET /tasks`: novo parâmetro opcional `idPrefix` (1 a 36 caracteres hexadecimais ou hífens,
  sem diferença entre maiúsculas e minúsculas). Filtra as tarefas cujo id começa com esse texto. É
  como a CLI vai achar a tarefa pelo id curto que imprime, quando falar com o servidor.
- Novo valor `x-status: planned`: a operação está descrita, mas o servidor ainda não a atende.
  `POST /tasks` e `GET /agents` passam de `draft` para `planned` até a fase B7, quando os agentes
  existirem; até lá respondem `405 METHOD_NOT_ALLOWED` e `404 NOT_FOUND`.
- `ApprovalDecision.version`: um número com fração (`1.5`) é recusado com `400`, não arredondado.
- `RejectionDecision.comment`: não pode ser só espaços; quebras de linha e tabulações ficam,
  outros caracteres de controle e de formatação invisível (como os de direção bidi) são recusados
  com `400`.
- Cabeçalho do contrato: qualquer operação pode responder `400 VALIDATION_FAILED` quando um id no
  caminho não é UUID (o campo do erro é o nome do parâmetro), além dos erros que não dependem da
  operação (`403`, `413`, `429`, `500`).
- `GET /events` (SSE), agora implementado:
  - o id do evento tem 16 dígitos decimais (`0000000000000042`, padrão `^[0-9]{16}$`), cresce na
    ordem dos commits e pode pular números; o exemplo usava um ULID;
  - o `stream.reset` tem o id do evento mais novo, então a reconexão seguinte continua dali, e
    `payload` `{}`;
  - sem `Last-Event-ID`, o stream começa no evento mais novo;
  - `Event` passa a exigir `taskId` e `executionId`, que sempre vêm, `null` quando não se aplicam;
  - `task.state_changed` ganha `actor` (`USER`, `AGENT`, `SYSTEM`) no payload, e `reason` pode
    ser `null`;
  - novas respostas documentadas: `400` (`taskId` que não é UUID), `404` (tarefa desconhecida),
    `406` (`Accept` sem `text/event-stream`) e `429` (quinto stream do mesmo cliente);
  - o stream termina quando a sessão que o abriu termina (`DELETE /session`) ou o servidor para;
  - por enquanto só saem `stream.reset`, `task.created`, `task.state_changed`, `task.failed` e
    `task.completed`; os demais tipos chegam com os agentes (B7).
- Já implementados, com o comportamento descrito no contrato: `GET /system/version`,
  `GET /system/status`, `GET|POST /projects`, `GET|PATCH|DELETE /projects/{projectId}`,
  `GET /projects/{projectId}/inspection`, `GET /tasks`, `GET /tasks/{taskId}`,
  `GET /tasks/{taskId}/transitions`, `GET /tasks/{taskId}/plan` e
  `POST /tasks/{taskId}/approve|reject|cancel|resume`, `GET /events` e
  `POST|DELETE /session`. Quem emite o código de `POST /session` é o `docgen ui`, que chega na B9.
- Fora do contrato, sem mudança nele: a CLI passa a usar o servidor quando ele está rodando (modo
  cliente, ADR 0013), pelos mesmos endpoints que a GUI usa.

**Compatibilidade:** compatível (MINOR). Para o Frontend:

- trate `nextCursor` como texto opaco de até 1024 caracteres;
- `POST /projects` sem `name` usa o nome da pasta do repositório;
- `DELETE /projects/{projectId}` responde `409 TASK_ACTIVE` enquanto o projeto tiver tarefa que
  não terminou; cancele a tarefa antes;
- `GET /projects/{projectId}/inspection` de um repositório que sumiu responde `200` com
  `repositoryStatus` `MISSING` ou `NOT_READABLE`, não um erro;
- não ofereça criar tarefa nem listar agentes antes da B7: as operações `planned` ainda não
  respondem;
- `POST /tasks/{taskId}/cancel` responde `202` com a tarefa no corpo: trate `202` como sucesso;
- envie `version` como inteiro, exatamente o que o usuário leu;
- abra o stream de eventos antes de carregar o estado pelo REST, recarregue ao receber
  `stream.reset`, feche o `EventSource` depois do logout e não abra mais de 4 streams por sessão;
- o servidor real roda com `docgen serve`, na porta 7311. Até a B9 não há quem emita o código de
  sessão: em desenvolvimento, use a sessão provisória do
  [guia de integração §2.1](frontend-integration.md#21-sessão-de-desenvolvimento-provisória-até-a-b9),
  com o token só no proxy.

## 0.1.2-draft — 2026-12-19

**Motivo:** a fase B3 implementou as tarefas no Core (máquina de estados, aprovações, cancelamento,
retomada) e fixou regras que o rascunho deixava em aberto. Só descrições mudaram; nenhum campo,
tipo, código HTTP ou valor de enum.

**Endpoints e schemas afetados:**

- `POST /tasks/{taskId}/approve`: um plano aprovado vai para `APPROVED`; uma operação aprovada
  volta para `EXECUTING`.
- `POST /tasks/{taskId}/reject`: uma operação recusada volta para `EXECUTING`, que segue sem ela.
  Recusar uma versão que não é a pendente dá `409 APPROVAL_OUTDATED`.
- `POST /tasks/{taskId}/cancel`: sem etapa em andamento, a resposta já traz `CANCELLED`, e até a
  B7 é sempre assim. Uma aprovação pendente é retirada.
- `POST /tasks/{taskId}/resume`: a tarefa volta ao estado e à contagem de etapas do último
  checkpoint, ou a `CREATED` se não houver nenhum. Um `409 RESUME_CONFLICT` cita os arquivos em
  `detail` e não muda a tarefa. Nada é retomado automaticamente.
- `TaskState`: as três saídas de `WAITING_APPROVAL` e quais estados são finais.

**Compatibilidade:** compatível (PATCH). Para o Frontend:

- aprove a `version` do plano que o usuário leu (`Plan.version`), não uma versão que ele não viu;
- use o estado devolvido por `cancel` em vez de presumir `CANCELLED`;
- trate `RESUME_CONFLICT` mostrando `detail`.

O [guia de integração](frontend-integration.md) §4 e §6 traz esses pontos.

## 0.1.1-draft — 2026-12-19

**Motivo:** a implementação de `SystemStatusService` e `ProjectInspectionService` (fase B2) fixou
regras que o rascunho não dizia. Só descrições mudaram; nenhum campo, tipo ou valor de enum.

**Schemas afetados:**

- `SystemStatus.overall`: a regra de cálculo. `DOWN` só quando `database` ou `keyVault` está
  `DOWN`; `DEGRADED` quando qualquer componente está `DOWN` ou `DEGRADED`; componentes `DISABLED`
  não rebaixam o estado.
- `ComponentState`: o significado de cada valor; `DISABLED` não é falha.
- `ProjectInspection.excluded`: a contagem é de caminhos, não de arquivos. Uma pasta excluída
  (`node_modules`, `.git`) conta uma vez.

**Endpoints afetados:** `GET /system/status`, `GET /projects/{projectId}/inspection`.

**Compatibilidade:** compatível (PATCH). Para o Frontend: o engine `DISABLED` sozinho não torna o
estado geral `DEGRADED`, então a tela não deve tratá-lo como alerta. Os mesmos documentos saem de
`docgen status -o json` e `docgen project inspect -o json`.

## 0.1.0-draft — 2026-12-19

**Motivo:** primeiro rascunho, publicado antes da implementação para o Frontend trabalhar com mocks
em paralelo (roadmap do backend, tarefa B1-T5).

**Endpoints:**

- System: `GET /system/health`, `GET /system/version`, `GET /system/status`, `POST /session`,
  `DELETE /session`.
- Projects: `GET /projects`, `POST /projects`, `GET /projects/{projectId}`,
  `PATCH /projects/{projectId}`, `DELETE /projects/{projectId}`,
  `GET /projects/{projectId}/inspection`.
- Tasks: `GET /tasks`, `POST /tasks`, `GET /tasks/{taskId}`, `GET /tasks/{taskId}/transitions`,
  `GET /tasks/{taskId}/plan`, `POST /tasks/{taskId}/approve`, `POST /tasks/{taskId}/reject`,
  `POST /tasks/{taskId}/cancel`, `POST /tasks/{taskId}/resume`.
- Agents: `GET /agents`.
- Events: `GET /events` (SSE).

**Compatibilidade:** não se aplica (primeira versão). Todas as operações são `x-status: draft`.
