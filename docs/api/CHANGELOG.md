# Changelog do contrato da API local

Formato: cada versão lista o motivo, os endpoints afetados e se a mudança é compatível
([convenções §1](api-conventions.md#1-versão-e-compatibilidade)). Toda entrada é avisada ao
responsável pelo Frontend antes do merge.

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
