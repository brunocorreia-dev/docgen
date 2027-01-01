# DocGen — Linha de comando

| Campo | Valor |
|---|---|
| Documento | Guia da CLI `docgen` |
| Status | Fase B7.3: os comandos desta página funcionam; os demais ainda não existem |
| Relacionados | [ADR 0011](../adr/0011-plataforma-cli-first-com-gui-web.md), [Decisões D-28 a D-50](../architecture/architecture-decisions.md), [Roadmap do backend](../implementation/backend-roadmap.md), [Contrato da API](../api/openapi.yaml) |

A CLI usa os mesmos serviços do Core que a API local e a interface gráfica. Os nomes de campo do JSON
seguem o contrato em `docs/api/openapi.yaml`. Um script que hoje lê a saída da CLI poderá passar
para a API sem mudar o mapeamento.

## 1. Comandos disponíveis

| Comando | O que faz | Inicia o Core | Usa a engine |
|---|---|---|---|
| `docgen --version`, `docgen --help` | Versão e ajuda | Não | Não |
| `docgen init [--guided]` | Prepara a pasta de dados, o banco criptografado e a chave dele; depois verifica a engine e o Ollama. Com `--guided`, examina tudo e pergunta o que falta (seção 15). Pode rodar de novo | Sim | Sim, para verificar |
| `docgen status` | Estado do banco, do cofre de chaves, da engine, do provedor de modelos e da memória | Sim | Sim, para verificar |
| `docgen workspace` | O que espera por você, o que parou e pode continuar, os projetos, as últimas tarefas, a memória, a engine e o Ollama | Sim | Sim, para verificar |
| `docgen doctor [--verbose] [--export=<arquivo>]` | Examina a instalação, os dados, a engine, o Ollama e a máquina, e diz o que fazer (seção 15). Funciona antes do `init` e quando o Core não abre | Se já houver dados | Sim, para verificar |
| `docgen project add [<caminho>] [--name=<nome>]` | Registra um repositório local como projeto (padrão: a pasta atual) | Sim | Não |
| `docgen project list` | Lista os projetos registrados | Sim | Não |
| `docgen project recent [--limit=<n>]` | Lista os projetos pela última mudança de uma tarefa, de uma nota ou do próprio projeto, e diz qual foi (padrão: 10) | Sim | Não |
| `docgen project summary [<projeto>]` | Um projeto numa tela: arquivos, linguagens, tecnologias, módulos, documentação, o que o DocGen pode fazer nele e as últimas tarefas. Não usa modelo | Sim | Não |
| `docgen project inspect [<projeto>]` | Mostra o que o DocGen pode ler no projeto, o que fica de fora e por quê. Lê só nomes e tamanhos de arquivo | Sim | Não |
| `docgen project search <palavras>... [--project=<projeto>] [--limit=<n>] [--max-tokens=<n>]` | Acha as partes dos arquivos que respondem à busca, a melhor primeiro, dentro de um limite de tokens (seção 11) | Sim | Não |
| `docgen project allow-writes [<projeto>]`, `docgen project deny-writes [<projeto>]` | Deixa o DocGen escrever no repositório do projeto, o que `docgen execute` exige, ou volta a só ler (seção 13) | Sim | Não |
| `docgen project command list [--project=<projeto>]` | Os comandos que o projeto deixa o DocGen rodar (seção 14) | Sim | Não |
| `docgen project command add <nome> [--verify] [--preapproved] [--timeout=<s>] [--project=<projeto>] -- <programa> [<argumento>...]` | Declara um comando, ou troca o de mesmo nome | Sim | Não |
| `docgen project command remove <nome> [--project=<projeto>]` | Remove um comando declarado | Sim | Não |
| `docgen project command enable`, `docgen project command disable` | Liga ou desliga todos os comandos do projeto (desligados por padrão) | Sim | Não |
| `docgen architecture [<projeto>] [--dependencies] [--refresh] [--summary [--model=<nome>]] [--export=<arquivo>]` | Módulos do projeto e como dependem uns dos outros, linguagens, tecnologias, pontos de entrada e documentação (seção 11) | Sim | Só com `--summary` |
| `docgen analyze [<projeto>] [--model=<nome>]` | Analisa o projeto com o modelo: resumo, arquitetura, componentes e observações. O relatório fica no histórico do projeto | Sim | Sim |
| `docgen task list [--project=<projeto>] [--state=<estados>] [--sort=created\|updated] [--order=asc\|desc] [--limit=<n>] [--cursor=<c>]` | Lista as tarefas, uma página por vez (padrão: 25, as mais novas primeiro) | Sim | Não |
| `docgen task show <tarefa>` | Estado, progresso, falha e pedido de uma tarefa, com o próximo passo possível | Sim | Não |
| `docgen task history <tarefa>` | Todas as mudanças de estado da tarefa, da mais antiga para a mais nova | Sim | Não |
| `docgen task report <tarefa> [--export=<arquivo>]` | A tarefa inteira num documento Markdown: pedido, plano, execuções, operações, revisões e histórico. Cita os arquivos, sem o conteúdo deles | Sim | Não |
| `docgen task cancel <tarefa>` | Cancela a tarefa. Pede confirmação, porque não tem volta | Sim | Não |
| `docgen task resume <tarefa> [--replan]` | Retoma uma tarefa interrompida, ou que falhou por uma causa já resolvida. Com `--replan`, pede um plano novo sobre os arquivos como estão (seções 12 e 13) | Sim | Se os agentes ainda têm trabalho |
| `docgen plan "<pedido>" [--project=<projeto>] [--model=<nome>]` | Cria uma tarefa, espera os agentes planejarem e mostra o plano (seção 12) | Sim | Sim |
| `docgen plan show <tarefa>` | Mostra a versão mais recente do plano: resumo, etapas, riscos e critérios de aceitação | Sim | Não |
| `docgen plan approve <tarefa> [--version=<n>]` | Aprova a versão do plano que você leu (seção 2.1) | Sim | Não |
| `docgen plan reject <tarefa> --comment=<texto> [--version=<n>]` | Recusa o plano, diz o que mudar e espera o plano novo | Sim | Sim |
| `docgen execute <tarefa>` | Executa o plano aprovado, mostrando cada alteração e perguntando antes de fazer. Também continua uma execução que espera decisão (seção 13) | Sim | Sim |
| `docgen operation list <tarefa>` | O que a execução mudou, rodou ou quer fazer | Sim | Não |
| `docgen operation show <tarefa> <número>` | O diff de cada arquivo, ou o comando e a saída dele | Sim | Não |
| `docgen operation approve <tarefa> <número>` | Aprova a operação que você leu e acompanha até a próxima decisão | Sim | Sim |
| `docgen operation reject <tarefa> <número> --comment=<texto>` | Recusa a operação e acompanha até a próxima decisão | Sim | Sim |
| `docgen review <tarefa> [--again]` | A última revisão do que a tarefa mudou. Sem nenhuma, ou com `--again`, pede outra (seção 13.2) | Sim | Só para pedir outra |
| `docgen debug <tarefa>` | Procura de novo por que as verificações falham e propõe uma correção (seção 13.1) | Sim | Sim |
| `docgen agent list` | Os agentes, o que cada um faz e o que pode usar | Sim | Não |
| `docgen agent status` | Em que tarefa cada agente está trabalhando | Sim | Não |
| `docgen memory status` | Vault conectado, notas ativas e propostas esperando aprovação, e onde as notas ficam | Sim | Não |
| `docgen memory connect <vault-path> [--include-folder=<pasta>]... [--export-notes]` | Conecta um vault do Obsidian, ou muda as pastas lidas do vault conectado (seção 10) | Sim | Não |
| `docgen memory disconnect` | Desconecta o vault. Os arquivos ficam; o DocGen esquece as notas lidas lá. Pede confirmação | Sim | Não |
| `docgen memory sync` | Lê o vault de novo agora | Sim | Não |
| `docgen memory search <palavras>... [--project=<projeto>] [--category=<categoria>] [--limit=<n>]` | Busca nas notas ativas, melhor resultado primeiro (padrão: 10, no máximo 50) | Sim | Não |
| `docgen memory list [--project=<projeto>] [--category=<categoria>] [--state=<estado> \| --pending] [--limit=<n>] [--cursor=<c>]` | Lista as notas, uma página por vez, a mudança mais recente primeiro (padrão: 20) | Sim | Não |
| `docgen memory show <nota>` | Uma nota: onde fica, quem escreveu, o texto e o próximo comando possível | Sim | Não |
| `docgen memory add --category=<categoria> --title=<título> (--body=<texto> \| --body-file=<arquivo>) [--project=<projeto>]` | Escreve uma nota, que vale na hora | Sim | Não |
| `docgen memory edit <nota> [--title=<título>] [--body=<texto> \| --body-file=<arquivo>] [--base-hash=<hash>]` | Muda o título ou o texto de uma nota que o DocGen escreveu, sem passar por cima de outra mudança | Sim | Não |
| `docgen memory approve <nota>` | Aprova uma nota, ou uma mudança de nota, proposta por um agente | Sim | Não |
| `docgen memory reject <nota>` | Recusa uma proposta, que é apagada. Pede confirmação | Sim | Não |
| `docgen backup create [--to=<pasta>]` | Copia tudo o que o DocGen guarda, abre a cópia e a lê inteira antes de dizer que está pronta (seção 16) | Sim | Não |
| `docgen backup list [--from=<pasta>]` | Lista as cópias, a mais nova primeiro, sem abrir nenhuma | Não | Não |
| `docgen backup verify [<cópia>]` | Confere se uma cópia está como foi escrita, abre com a chave daqui e é lida inteira (padrão: a mais nova) | Não | Não |
| `docgen backup restore <cópia> --into=<pasta nova>` | Traz a cópia de volta numa pasta de dados nova, sem tocar na que está em uso | Não | Não |
| `docgen serve [--port=<porta>]` | Roda o servidor local: a API REST em `127.0.0.1`, para a interface gráfica. Fica rodando até `Ctrl+C` (seção 9) | Sim | Não |
| `docgen serve --stop` | Pede, de outro terminal, que o servidor desta pasta de dados pare (seção 9.2) | Não | Não |

`<projeto>` aceita o id, o começo do id, o nome ou a pasta do projeto. Sem ele, vale o projeto da
pasta atual.

`<tarefa>` aceita o id completo ou o começo dele, com pelo menos 4 caracteres (as tabelas mostram os
8 primeiros). Um começo que serve para mais de uma tarefa é recusado com o código 2 e a lista das
candidatas. Só letras de `a` a `f`, dígitos e hífen são aceitos. `<nota>` segue as mesmas regras.

O comando `ui`, da visão, só aparece na ajuda quando funcionar. A fase dele está no
[roadmap](../implementation/backend-roadmap.md).

`docgen help <comando>` ou `docgen <comando> --help` mostra as opções de cada comando.

## 2. Opções globais

Valem para todos os comandos:

| Opção | Efeito |
|---|---|
| `-o json`, `--output=json` | Um documento JSON por comando na saída padrão (padrão: `text`) |
| `--no-color` | Texto sem cores. A variável `NO_COLOR` tem o mesmo efeito, e o JSON nunca tem cores |
| `-y`, `--yes` | Responde "sim" às confirmações. Nunca aprova um plano nem uma operação |
| `--non-interactive` | Nunca pergunta nada: um comando que precisa de confirmação sai com o código 6 |
| `--data-dir=<pasta>` | Usa outra pasta de dados (também `DOCGEN_DATA_DIR`) |
| `--debug` | Mostra o stack trace dos erros inesperados na saída de erro |

### 2.1. Confirmações e aprovação de plano

- `task cancel`, `memory disconnect` e `memory reject` pedem confirmação. Antes de perguntar,
  conferem se há o que fazer: sem vault conectado, ou com uma nota que não é proposta, saem com 4
  sem perguntar nada. `--yes` responde "sim" antes; `--non-interactive` sem `--yes` sai
  com o código 6 sem mudar nada. Uma resposta "não" também sai com 6 ("Not confirmed: nothing
  changed.").
- **`--yes` nunca aprova um plano** (decisão D-35). A aprovação precisa dizer qual versão foi lida:
  - `plan approve <tarefa> --version <n>` aprova a versão `n`. Se o plano mudou desde a leitura, sai
    com o código 4 e `APPROVAL_OUTDATED`, e nada é aprovado.
  - Sem `--version`, num terminal, o comando mostra o plano e pergunta. Aprova exatamente a versão
    mostrada.
  - Sem `--version`, em modo não interativo ou com `-o json`, sai com o código 6 e não aprova nada.
- **`--yes` também não aprova operações** (decisão D-48). `docgen execute` mostra e pergunta. Sem
  terminal, ou com `-o json`, sai com o código 6 e diz como aprovar pelo número (seção 13).
- `plan reject` não pede confirmação, porque não destrói nada: a tarefa volta para `PLANNING`, o
  comentário fica no histórico e vai para o Planner, que faz outro plano. Sem `--version`, recusa a
  versão que espera decisão.

## 3. Saída e códigos de saída

- A **saída padrão** tem só o resultado do comando. Avisos de progresso ("Starting the engine...")
  e erros vão para a **saída de erro**. Assim `docgen status -o json | jq` funciona.
- Com `-o json`, um erro também sai em JSON:

  ```json
  {
    "error": {
      "code": "NOT_FOUND",
      "message": "No project matches 'nope'.",
      "hint": "See the registered projects with 'docgen project list'.",
      "exitCode": 3
    }
  }
  ```

  `code` usa o vocabulário de erros da API (`VALIDATION_FAILED`, `NOT_FOUND`, `PROJECT_EXISTS`,
  `INVALID_STATE`, `APPROVAL_OUTDATED`, `RESUME_CONFLICT`, `REPOSITORY_UNAVAILABLE`,
  `MODEL_NOT_CHOSEN`, `WRITE_NOT_ALLOWED`,
  `NOTE_EXISTS`, `NOTE_CONFLICT`, `NOTE_READ_ONLY`, `VAULT_NOT_CONNECTED`, `VAULT_UNAVAILABLE`,
  `DEPENDENCY_UNAVAILABLE`, `INTERNAL_ERROR`). Outros são só da CLI: `INSTANCE_BUSY`,
  `SERVER_RUNNING`, `PORT_IN_USE`, `APPROVAL_REQUIRED`, `CANCELLED`, `FILE_EXISTS`,
  `FILE_NOT_WRITABLE`, `FILE_NOT_READABLE`, `DISK_FULL`, `BACKUP_INVALID`, `BACKUP_DAMAGED`,
  `BACKUP_KEY_MISSING` e `BACKUP_KEY_MISMATCH`. Quando uma tarefa falha, `code` é o motivo da falha da
  tarefa (seção 12).
- Texto vindo de nomes de arquivo ou do modelo passa por um filtro: caracteres de controle não chegam
  ao terminal (ameaça T-06 do [modelo de ameaças](../arquitetura/modelo-de-ameacas.md)).

| Código | Significado |
|---|---|
| 0 | Sucesso |
| 1 | Erro inesperado (detalhe no arquivo de log) |
| 2 | Argumentos inválidos |
| 3 | Não encontrado (projeto, tarefa, nota) |
| 4 | Estado inválido ou conflito (por exemplo, o DocGen já está aberto, a nota mudou desde a leitura, ou o vault não pode ser usado agora) |
| 5 | Dependência indisponível (engine, Ollama, ou o `docgen serve` que parou de responder) |
| 6 | Confirmação necessária em modo não interativo, ou recusada no terminal |
| 130 | Interrompido (`Ctrl+C`) |

`docgen status` e `docgen init` saem com 0 quando o estado geral é `UP` ou `DEGRADED`, e com 5
quando é `DOWN`, o que só acontece se o banco ou o cofre de chaves não funcionar. Com o Ollama
desligado, o estado é `DEGRADED`, e `docgen status && …` continua. `docgen doctor` segue a mesma
regra: 0 quando o DocGen funciona, mesmo sem uma parte, e 5 quando não funciona (`ERROR`).

### Exportar para um arquivo (`--export`)

`doctor`, `architecture` e `task report` aceitam `--export=<arquivo>`, que grava o que o comando mostra
num arquivo novo: Markdown se o nome terminar em `.md`, para ler, ou JSON se terminar em `.json`, para um
programa. O comando nunca escreve por cima de um arquivo que já existe (`FILE_EXISTS`, código 4). O que
parece senha, token ou chave sai como `[REDACTED]`. Mesmo assim, leia o arquivo antes de mandar para
alguém: ele traz nomes de arquivos do projeto e textos seus e do modelo. Só o do `doctor` é feito para
não ter nada disso (seção 15.1).

### Formatos JSON

`project add` devolve um projeto. `project list` devolve uma página com `items` e `nextCursor`:

```json
{
  "items": [ {
    "id": "1e2aedd8-fea7-48a5-8a47-8b591f1d82aa",
    "name": "sample",
    "repositoryPath": "/home/ana/sample",
    "repositoryWriteAllowed": false,
    "createdAt": "2026-12-19T12:57:33.560229Z",
    "updatedAt": "2026-12-19T12:57:33.560229Z"
  } ],
  "nextCursor": null
}
```

`status` (o `init` devolve o mesmo objeto em `status`, além de `dataDirectory`, `created` e
`keyProtection`):

```json
{
  "overall": "DEGRADED",
  "components": [
    { "name": "database", "state": "UP", "detail": null },
    { "name": "keyVault", "state": "UP", "detail": null },
    { "name": "engine", "state": "UP", "detail": "version 0.1.0" },
    { "name": "modelProvider", "state": "DOWN", "detail": "not reachable at 127.0.0.1:11434" },
    { "name": "memory", "state": "DISABLED", "detail": "No vault connected; notes are stored in the local database." }
  ],
  "projects": 1,
  "activeTasks": 0,
  "checkedAt": "2026-12-19T12:57:52.163034Z"
}
```

`project inspect`:

```json
{
  "projectId": "1e2aedd8-fea7-48a5-8a47-8b591f1d82aa",
  "repositoryStatus": "AVAILABLE",
  "includedFiles": 2,
  "includedBytes": 48,
  "truncated": false,
  "excluded": { "total": 1, "byReason": { "SENSITIVE_FILE": 1 } },
  "extensions": [ { "extension": "js", "files": 1 }, { "extension": "json", "files": 1 } ],
  "inspectedAt": "2026-12-19T12:57:45.463511Z"
}
```

Esses três seguem os schemas `Project`, `ProjectPage`, `SystemStatus` e `ProjectInspection` do
contrato.

`project recent` devolve uma lista, a mudança mais nova primeiro. Cada item tem `project` (schema
`Project`) e `latestChange`: `kind` (`TASK`, `NOTE`, `PROJECT_CHANGED` ou `PROJECT_REGISTERED`), `at`,
`id` e `title`, os dois últimos `null` quando a mudança foi do próprio projeto. O DocGen não registra
quando um projeto é aberto, então nenhuma dessas datas é de uso.

`project summary` junta cinco documentos do contrato: `project`, `inspection`, `architecture` (`null` se
o repositório não está lá e o DocGen nunca fez um mapa dele), `commands` e `lastTasks` (até 5 tarefas, a
mudança mais nova primeiro).

`workspace` junta `status` (schema `SystemStatus`), `projects` (os 5 primeiros de `project recent`),
`waiting` (tarefas que esperam uma decisão, ou com um plano aprovado para executar), `resumable`
(tarefas que `task resume` pode retomar), `lastTasks` (até 5) e `memory` (schema `MemoryStatus`). Os
códigos de saída são os de `status`: 0, ou 5 se o DocGen não puder trabalhar.

`analyze` devolve o relatório: `narrative` (resumo, arquitetura, componentes, observações), `facts`
(linguagens, manifestos, tecnologias), `analyzedFiles` e `context`. `context.included` traz `path`,
`bytes` e `redactions` de cada arquivo enviado ao modelo, e `context.excluded` traz `path` e
`reason` de cada arquivo deixado de fora. É o schema `AnalysisReport` do contrato.

`architecture` devolve o schema `Architecture`, com o resumo da última análise em `analysis` (`null`
se não houve nenhuma); com `--dependencies`, o schema `DependencyList`. `project search` devolve
`SnippetResult`.

`task show`, `task cancel` e `task resume` devolvem uma tarefa (schema `Task`). `pendingApproval`,
`failure`, `totalSteps` e `currentStep` saem como `null` quando não se aplicam:

```json
{
  "id": "4f0c8a1e-6b1d-4c39-9d7e-1f2a3b4c5d6e",
  "projectId": "1e2aedd8-fea7-48a5-8a47-8b591f1d82aa",
  "request": "Add a health endpoint",
  "state": "WAITING_APPROVAL",
  "pendingApproval": { "kind": "PLAN", "version": 1, "requestedAt": "2026-12-19T13:02:10.118204Z" },
  "progress": { "completedSteps": 0, "totalSteps": 2, "currentStep": null },
  "failure": null,
  "createdAt": "2026-12-19T13:01:58.400311Z",
  "updatedAt": "2026-12-19T13:02:10.118204Z"
}
```

`task list` devolve uma página com `items` (tarefas) e `nextCursor` (schema `TaskPage`). `task
history` devolve uma lista de transições (schema `TaskTransition`), da mais antiga para a mais nova:

```json
[
  { "from": null, "to": "CREATED", "reason": null, "actor": "USER", "at": "2026-12-19T13:01:58.400311Z" },
  { "from": "CREATED", "to": "ANALYZING", "reason": null, "actor": "SYSTEM", "at": "2026-12-19T13:01:59.012744Z" }
]
```

`task report` junta os documentos da tarefa: `project` (o nome), `task`, `plan` (`null` antes do
primeiro), `executions`, `operations` (sem os diffs), `reviews` e `history`. Aqui também o que parece
segredo sai como `[REDACTED]`.

`plan show` devolve o plano (schema `Plan`): `taskId`, `version`, `summary`, `steps` (cada uma com
`index`, `title`, `description` e `files`), `risks`, `acceptanceCriteria` e `createdAt`. `plan
approve` devolve a tarefa depois da decisão. `plan "<pedido>"`, `plan reject` e `task resume`
devolvem a tarefa quando os agentes param, também se ela falhou (o erro sai na saída de erro). `agent
list` e `agent status` devolvem a mesma lista de agentes (schema `Agent`).

`execute`, `operation approve` e `operation reject` também devolvem a tarefa quando os agentes param.
`operation list` devolve uma lista de operações (schema `Operation`), e `operation show`, a operação
com os diffs ou a saída do comando (`OperationDetail`). `project allow-writes` e `deny-writes` devolvem o
projeto. `project command list`, `remove`, `enable` e `disable` devolvem `CommandPolicy`, e `add`, o
comando declarado (`Command`).

Os comandos `memory` devolvem os schemas da tag Memory do contrato:

| Comando | Schema |
|---|---|
| `memory status`, `memory disconnect` | `MemoryStatus` |
| `memory connect` | `VaultConnected` (o estado, a leitura feita e quantas notas foram exportadas) |
| `memory sync` | `SyncReport` |
| `memory search` | `SearchResult` |
| `memory list` | `NotePage` |
| `memory show`, `memory add`, `memory edit`, `memory approve` | `NoteDetail` |
| `memory reject` | `{"id": "<id>", "rejected": true}`: a API responde 204 sem corpo, e a CLI devolve o id recusado |

## 4. Engine e modelo

`status`, `doctor`, `init`, `analyze` e `architecture --summary` iniciam a engine Python
(`docgen-ai`) e a encerram quando o comando termina. Nenhum processo fica rodando depois. Com um `docgen serve` ligado,
quem inicia e encerra a engine é o servidor.

- **Instalado:** a engine vem no pacote e é encontrada sozinha.
- **A partir do código:** aponte para o ambiente do `uv`, como no
  [guia para rodar hoje](../usuario/rodar-hoje.md):

  ```bash
  export DOCGEN_ENGINE_COMMAND="$PWD/docgen-ai/.venv/bin/python,-m,docgen_ai"
  ```

  A lista é separada por vírgulas. A propriedade `-Ddocgen.engine.command=…` tem o mesmo efeito.
  Prefira um caminho absoluto: um relativo parte da pasta em que você está ao rodar o `docgen`.

As configurações do DocGen vêm só do pacote, de variáveis de ambiente e de propriedades de sistema.
Um `application.yml` ou `application.properties` na pasta em que você está é do seu projeto, e o
DocGen não o lê. A engine também não roda nessa pasta: ela roda na pasta de dados do DocGen.

`analyze` precisa do Ollama em `127.0.0.1:11434` com o modelo escolhido. Sem `--model`, vale o
modelo configurado nas preferências, que se escolhe em `docgen init --guided` ou no aplicativo.

## 5. Cancelamento com `Ctrl+C`

`Ctrl+C` escreve "Cancelling..." na saída de erro, pede o cancelamento da etapa em andamento (a
análise, a partida da engine), encerra a engine e fecha o banco. O comando sai com 130. Se não
terminar em 15 segundos, o DocGen fecha mesmo assim.

Detalhes que valem para scripts:

- A engine ignora o `SIGINT` do terminal: quem a encerra é o Java, na ordem certa.
- Com um `docgen serve` ligado, `Ctrl+C` em `analyze`, `architecture --summary` e `review` só deixa de
  esperar: o servidor continua o trabalho, e o resultado fica guardado.
- Em `plan "<pedido>"`, `plan reject`, `task resume`, `execute`, `operation approve` e `operation
  reject`, `Ctrl+C` não perde o pedido (seção 12).
- Numa pergunta, `Ctrl+C` encerra na hora e não conta como resposta: nada é aprovado nem recusado.
- Em `docgen serve`, `Ctrl+C` é o jeito normal de parar: o aviso é "Stopping the server...", as
  requisições em andamento terminam, os streams de eventos fecham e o comando sai com 130. De outro
  terminal, `docgen serve --stop` pede o mesmo (seção 9.2).
- Um comando iniciado em segundo plano (`&`) num shell não interativo ignora o `SIGINT`, como
  qualquer programa. Para cancelar, use `kill -TERM <pid>`, que segue o mesmo caminho e sai com
  143 (128 + 15, como `SIGTERM`). É assim que o teste de fumaça do pacote para o `docgen serve`.

## 6. Uma instância por vez, pasta de dados e logs

- Só um processo abre o banco por vez. Se o aplicativo desktop ou outro comando `docgen` estiver
  usando a mesma pasta de dados, o comando sai com 4 (`INSTANCE_BUSY`). Se quem está usando é um
  `docgen serve`, os outros comandos enviam o trabalho para ele (seção 9.1). Os que precisam abrir o
  banco no próprio processo (`init`, `backup create` e outro `serve`) saem com 4 (`SERVER_RUNNING`), e
  a mensagem diz o endereço e o PID do servidor.
- A pasta de dados é a mesma do aplicativo desktop (veja a
  [seção 6 da instalação](../usuario/instalacao.md)). `--data-dir` ou `DOCGEN_DATA_DIR` escolhem outra.
- O log fica em `<pasta de dados>/logs/docgen.log`. Segredos são mascarados antes de chegar ao log (ameaça T-09).
- `--version` e `--help` não iniciam o Core e não criam nada na pasta de dados.

## 7. Instalação: o comando `docgen` no `PATH`

O instalador do DocGen traz dois lançadores: `DocGen`, o aplicativo, e `docgen-cli`, a linha de
comando (D-43). O segundo não se chama `docgen` porque macOS e Windows não diferenciam maiúsculas
de minúsculas no nome de arquivo: na mesma pasta, um `docgen` sobrescreveria o `DocGen`. O
instalador não muda o seu `PATH`.

No Linux e no macOS, crie um link com o nome `docgen` numa pasta do seu `PATH`.

**Linux (deb):**

```bash
sudo ln -sf /opt/docgen/bin/docgen-cli /usr/local/bin/docgen
```

**macOS:**

```bash
sudo mkdir -p /usr/local/bin
sudo ln -sf /Applications/DocGen.app/Contents/MacOS/docgen-cli /usr/local/bin/docgen
```

Se o app estiver em `~/Applications`, troque o caminho de origem.

**Windows:** a pasta `bin`, dentro da pasta de instalação (por padrão
`%LOCALAPPDATA%\DocGen-App\bin`), tem o mesmo lançador com o nome `docgen.exe`. Coloque essa pasta no
`PATH`, e não a de cima: lá o Windows acharia `DocGen.exe`, o aplicativo. Para esta janela do
PowerShell:

```powershell
$env:Path = "$env:LOCALAPPDATA\DocGen-App\bin;$env:Path"
docgen --version
```

Para todas as janelas, use o `Set-DocGenPath.ps1` do kit de uso pessoal, que também desfaz
([guia](../usuario/instalacao.md#windows-msi)).

O Windows PowerShell 5.1 tira as aspas duplas de dentro de um argumento antes de chamar qualquer
programa. Dentro de um pedido, use aspas simples: `docgen plan "Mude o título para 'Minha horta'"`.
Ele também junta a barra do fim de um caminho com a aspa que a segue: escreva `"C:\Meus Projetos"`, sem
a última barra.

**A partir do código** (depois de `./mvnw install`):

```bash
java -jar docgen-cli/target/docgen-cli-0.1.0.jar --help
```

O jar acha as dependências em `docgen-cli/target/lib`.

Avisos da própria JVM vão para a saída de erro, nunca para a saída padrão. No lançador instalado,
isso é feito com `-Xlog:disable -Xlog:all=warning:stderr`.

## 8. Tempo de partida

Medido com o lançador do app-image de Linux, num contêiner de 4 núcleos Xeon a 2,1 GHz, com mediana
de 7 execuções (B4, 2026-12-21):

| Comando | Sem servidor | Com `docgen serve` ativo |
|---|---|---|
| `--version`, `--help` | 0,5 s | 0,5 s |
| `project list` | 5,9 s | 1,0 s |
| `task list` | — | 1,1 s |
| `status` | 7,1 s (inclui partida e parada da engine) | 1,0 s |

Sem servidor, os comandos que abrem o Core passam da meta de ~2 s da D-43. Com um `docgen serve`
rodando, eles só falam com ele (seção 9.1) e ficam dentro da meta. As técnicas avaliadas para a
partida sem servidor e a medição completa estão na
[D-44](../architecture/architecture-decisions.md#d-44). Um computador de desenvolvimento comum
costuma ser mais rápido que esse contêiner, mas isso ainda não foi medido.

## 9. Servidor local (`docgen serve`)

`docgen serve` abre o Core e serve a API REST do [contrato](../api/openapi.yaml) até `Ctrl+C`
(ADR 0013). A interface gráfica conversa com esse servidor.

```text
$ docgen serve
DocGen server running at http://127.0.0.1:7311
API:           http://127.0.0.1:7311/api/v1 (contract 0.7.0-draft)
PID:           48213
Data:          /home/ana/.local/share/docgen
Log:           /home/ana/.local/share/docgen/logs/docgen.log

Other docgen commands on this data directory now send their work to this server.
Press Ctrl+C to stop it, or run 'docgen serve --stop' in another terminal.
```

- **Endereço:** só `127.0.0.1`, nunca a rede (D-31). A porta padrão é 7311; `--port` escolhe outra,
  e `--port 0` deixa o sistema escolher uma livre. Uma porta ocupada por outro programa sai com 4
  (`PORT_IN_USE`) e não deixa nada aberto.
- **Um servidor por pasta de dados.** Um segundo `docgen serve` na mesma pasta sai com 4
  (`SERVER_RUNNING`) e mostra o endereço do primeiro.
- **Arquivo de descoberta.** Pronto para receber requisições, o servidor grava
  `<pasta de dados>/runtime/server.json` com o endereço, a porta, o PID, a versão e o token de acesso
  da API. A pasta `runtime` só é legível pelo seu usuário (permissões 700 e 600 em Linux e macOS),
  porque o token dá acesso à API. O servidor apaga o arquivo ao parar. Se o processo morrer sem
  apagar, o arquivo fica para trás, e quem o lê confere se o PID ainda existe.
- **O token nunca aparece na saída**, nem em texto nem em JSON. Quem precisa dele lê o arquivo de
  descoberta.
- Com `-o json`, o comando escreve **uma linha** com um documento JSON assim que o servidor fica
  pronto, e nada mais na saída padrão. Um script pode ler essa linha e seguir:

  ```json
  {"url":"http://127.0.0.1:7311","port":7311,"pid":48213,"dataDirectory":"/home/ana/.local/share/docgen","version":"0.1.0","apiContract":"0.7.0-draft"}
  ```

- O log da API (requisições recusadas, falhas) vai para o mesmo `logs/docgen.log`; o terminal só
  mostra o aviso de partida e de parada.

### 9.1. Os outros comandos com o servidor ligado (modo cliente)

Com um `docgen serve` rodando na mesma pasta de dados, os comandos `project`, `architecture`, `analyze`,
`task`, `plan`, `execute`, `operation`, `review`, `debug`, `agent`, `memory`, `workspace` e `status` mandam o
trabalho para ele pela API, em vez de abrir o banco (D-30, ADR 0013). Não há opção para isso: a escolha é
automática, a cada comando.

- **Mesma saída.** Texto, JSON, mensagens de erro e códigos de saída são os mesmos nos dois modos.
  Um teste roda os mesmos comandos contra o servidor e no próprio processo e compara as saídas
  (`ClientModeTest`).
- **Mais rápido.** O comando não inicia o Spring nem abre o banco: só faz requisições HTTP ao
  servidor que já está aberto.
- **Como a CLI decide.** Ela lê `runtime/server.json`, confere se o PID ainda existe e pergunta a
  versão ao servidor (`GET /api/v1/system/version`, com o token, esperando no máximo 5 segundos).
  Se o arquivo não existe, o PID morreu ou o endereço não responde, o comando roda no próprio
  processo. Ao abrir o banco, ele apaga o arquivo que um servidor encerrado à força deixou para trás.
- **Outra versão.** Se o servidor fala outra versão do contrato da API, o comando sai com 4
  (`SERVER_RUNNING`) e diz as duas versões. Use o `docgen` da mesma instalação do servidor.
- **`status`** mostra a linha `Server` com o endereço e o estado visto pelo servidor. A engine é a
  do servidor; este processo não inicia outra.
- **`Ctrl+C`** para de esperar a resposta na hora e sai com 130. O servidor termina o que estava
  fazendo: cada mudança é uma transação, que acontece inteira ou não acontece. Confira o resultado
  com `docgen task show`.
- **Servidor sem resposta.** Se ele para de responder, ou leva mais de 2 minutos numa resposta, o
  comando sai com 5 (`DEPENDENCY_UNAVAILABLE`) e sugere olhar o terminal do `docgen serve`.
- **Limite de requisições.** Se o servidor responder 429 (`RATE_LIMITED`), a CLI espera o tempo
  pedido em `Retry-After` (no máximo 5 segundos) e tenta mais uma vez.
- **Rede.** A CLI ignora configurações de proxy para falar com o servidor local e nunca segue um
  redirecionamento: o token só vai para o endereço do arquivo de descoberta.
- `init` prepara a pasta de dados, o que um servidor ligado já fez: com ele, sai com 4
  (`SERVER_RUNNING`).
- **Uma análise por projeto de cada vez.** Se o servidor já está analisando o projeto, `analyze` sai com
  4 (`INVALID_STATE`).

### 9.2. Parar o servidor de outro terminal (`docgen serve --stop`)

```text
$ docgen serve --stop
Stopped the server at http://127.0.0.1:7311 (PID 48213).
```

- **Nenhum processo é encerrado de fora.** O comando deixa um pedido na pasta `runtime`, que só o seu
  usuário lê, e o servidor para sozinho, como faz com `Ctrl+C`. Ele termina com 0, e não com 130: foi
  o próprio usuário que pediu.
- **Só o servidor certo.** Antes do pedido, o endereço do arquivo de descoberta precisa responder com
  o token daquele servidor. Se ninguém responde, o comando sai com 5 e não para nada: o PID que um
  servidor encerrado à força deixou pode já ser o de outro programa. O pedido vale só para aquela
  execução do servidor.
- **Tarefa em andamento.** Com um agente trabalhando no servidor, o comando pergunta antes. A tarefa
  para e pode continuar depois com `docgen task resume`. `--yes` confirma de antemão.
- O comando só termina quando a pasta de dados está livre, no máximo 30 segundos depois.
- Sem servidor ligado, ele diz isso e sai com 0.
- Com `-o json`: `{"stopped": true, "url": "http://127.0.0.1:7311", "pid": 48213}`; sem servidor,
  `stopped` é `false`, e os outros campos são nulos.

## 10. Memória (`docgen memory`)

A memória guarda o que vale lembrar entre uma tarefa e outra: preferências, convenções, decisões,
contexto de cada projeto. Funciona sem Obsidian e sem vault (decisões D-38 a D-41 e D-45).

**Onde as notas ficam.**

- Sem vault, as notas ficam no banco criptografado do DocGen.
- Com um vault conectado, as notas novas do DocGen viram arquivos Markdown em `DocGen/` dentro do
  vault: `Global/` para as categorias globais, `Projects/<projeto>/` para as de projeto (as decisões
  em `Projects/<projeto>/Decisions/`), `Sessions/` para progresso, problemas e sessões, e `Agents/`. As notas que já
  estavam no banco só vão para o vault com `--export-notes`, porque lá elas ficam em texto puro.
- `--include-folder <pasta>` deixa o DocGen ler e buscar notas de uma pasta do vault fora de
  `DocGen/`. Essas notas são **só leitura**: o DocGen nunca muda um arquivo fora de `DocGen/`.
  `memory edit` numa delas sai com 4 (`NOTE_READ_ONLY`).
- O Obsidian não precisa estar aberto: o DocGen lê e escreve os arquivos direto. Uma nota mudada no
  Obsidian é lida de novo no `memory sync`, e também antes de `memory search`, `memory list` e
  `memory status` quando a última leitura tem mais de 10 segundos (`docgen.memory.sync-after`).
- `memory disconnect` não apaga nenhum arquivo. O DocGen esquece as notas que leu no vault e as
  propostas de mudança feitas a elas.

**Categorias.** `PREFERENCE`, `PRINCIPLE` e `CONVENTION` são globais e não aceitam `--project`.
`OBJECTIVE`, `STACK`, `ARCHITECTURE`, `CONTEXT` e `DECISION` são de um projeto: sem `--project`,
vale o projeto da pasta atual. `PROGRESS`, `PROBLEM` e `SESSION` aceitam projeto ou não; sem
`--project`, a nota é global. Uma nota com a mesma categoria, projeto e título de outra é recusada
com 4 (`NOTE_EXISTS`), e a mensagem diz o id da que já existe.

**Quem escreve.** O que você escreve com `memory add` e `memory edit` vale na hora. O que um agente
escreve fica como **proposta** (`PROPOSED`) até você decidir com `memory approve` ou
`memory reject`; a exceção são as categorias automáticas (por padrão, só `SESSION`). Propostas não
aparecem na busca. `memory list --pending` mostra as que esperam decisão.

**Mudar sem perder outra mudança.** `memory show` imprime o `Content hash`, o SHA-256 do texto da
nota. `memory edit` aplica a mudança só se o texto ainda for aquele: com `--base-hash`, o da versão
que você leu; sem ele, o da versão lida no começo do comando. Se o texto mudou no meio (no Obsidian,
na interface gráfica, por outro comando), sai com 4 (`NOTE_CONFLICT`) e nada muda. O hash cobre só
o texto: duas mudanças de título ao mesmo tempo não são detectadas, e vale a última.

**Texto de arquivo.** `--body-file` lê um arquivo em UTF-8 de até 100.000 caracteres. Um arquivo em
outra codificação é recusado com 2, em vez de virar caracteres trocados. A marca de ordem de bytes
(BOM), que alguns editores põem no começo, é tirada.

**Acentos no Linux.** A JVM lê os argumentos e os nomes de arquivo no locale em que o processo
começou, e um contêiner, um `cron` ou um serviço muitas vezes começa sem nenhum. Sem um locale
UTF-8:

- um argumento com acento chegaria trocado, então o comando é recusado com 2 antes de gravar ou
  buscar qualquer coisa. Isso vale para todos os comandos, não só para `memory`;
- o vault conta como indisponível: a busca responde com a última leitura, e `connect`, `sync` e as
  escritas no vault saem com 4 (`VAULT_UNAVAILABLE`). O DocGen não relê o vault nesse estado porque
  tomaria cada nome com acento por outro arquivo e esqueceria as notas;
- o texto na tela mostra `?` no lugar do que o terminal não representa, mas `-o json` sai com
  escapes `\uXXXX` e não perde nada.

A solução é começar o DocGen com um locale UTF-8, por exemplo `LC_ALL=C.UTF-8`. Para o
`docgen serve`, vale o locale de quem o iniciou. Windows e macOS não têm esse problema com nomes de
arquivo.

**Acentos no Windows.** O texto sai na página de código do console, também quando passa por `|` ou vai
para um arquivo com `>`: é nela que o PowerShell lê a saída de um programa. O que ela não representa
vira `?`. `-o json` sai com escapes `\uXXXX` e não perde nada.

**Busca.** `memory search` é lexical: acha as notas pelas palavras, com o ranking BM25, sem modelo e
sem embeddings. Cada resultado mostra o id curto, a categoria, o título, a pontuação e um trecho. Uma
nota lida de um arquivo sem o cabeçalho do DocGen não tem categoria e aparece com `-`.

## 11. Arquitetura e busca no projeto

`docgen architecture` lê os manifestos do projeto (Maven, Gradle, npm e Python) e mostra do que ele é
feito. Não usa a engine nem um modelo, e **não executa nada do projeto**: nem `mvn`, nem `gradle`, nem
`npm`.

```bash
docgen architecture
```

- **O mapa fica guardado.** A pasta é percorrida a cada chamada, mas os arquivos só são lidos de novo
  quando algum mudou de tamanho ou de data. `--refresh` refaz o mapa assim mesmo.
- **Repositório fora do lugar** (disco desconectado, pasta movida): o comando mostra o último mapa, com
  um aviso na saída de erro. Se nunca houve um, sai com 4 (`REPOSITORY_UNAVAILABLE`).
- **Coluna EXTERNAL:** quantas dependências de fora do projeto o manifesto declara. Um `+` depois do
  número diz que o build pode acrescentar outras (comum em Gradle). `--dependencies` lista todas, com
  versão e escopo. Só entram as declaradas: descobrir as transitivas exigiria executar o build.
- **Resumo com IA:** o comando mostra a última análise do `docgen analyze`, com a data e o modelo.
  `--summary` roda uma análise nova antes; precisa da engine e do Ollama.
- As tabelas mostram as 30 primeiras linhas; `-o json` traz tudo.

`docgen project search` responde "que partes do código interessam a este pedido?", com a mesma busca
que os agentes usam:

```bash
docgen project search "validação de caminhos do repositório" --max-tokens 2000
```

- A busca é lexical (BM25), sem diferença entre maiúsculas e minúsculas nem de acentos, e entende as
  palavras dentro dos nomes: `path policy` acha `RepositoryPathPolicy`. Ela não traduz: um pedido em
  português acha os documentos em português, não o código em inglês.
- Cada resultado traz o arquivo, as linhas e o trecho. No máximo 3 trechos de um mesmo arquivo.
- `--max-tokens` limita o total (100 a 32000, padrão 4000), estimado em 4 caracteres por token.
- Arquivos ignorados e sensíveis não são pesquisados, e segredos aparecem como `[REDACTED]`.

## 12. Pedir um plano (`docgen plan "<pedido>"`)

```bash
cd meu-projeto
docgen plan "Adicionar um endpoint de saúde que devolve a versão" --model qwen3:8b
```

O comando cria uma tarefa, mostra o que os agentes fazem (na saída de erro) e termina com o plano:
resumo, etapas com os arquivos, riscos, critérios de aceitação e os comandos para aprovar ou recusar.

- **Planejar só lê.** O Planner pode listar e ler arquivos do projeto, buscar trechos e buscar na
  memória. Ele não escreve, não roda comandos e não vê arquivos ignorados ou sensíveis. Os segredos
  aparecem para ele como `[REDACTED]`. O pedido e os trechos lidos vão para o modelo no Ollama local.
- **Modelo.** `--model` vale para a tarefa inteira, também quando ela é retomada. Sem ele, vale o modelo
  das preferências; sem nenhum dos dois, o comando sai com 2 (`MODEL_NOT_CHOSEN`) e não cria tarefa.
- **Pedido.** Uma frase entre aspas, até 8000 caracteres. Uma palavra só é recusada, para um subcomando
  digitado errado (`docgen plan aprove`) não virar tarefa.
- **Tempo.** Com um modelo local, um plano pode levar alguns minutos. Depois de 30 segundos sem novidade,
  o comando avisa que continua trabalhando.
- **Riscos.** Os que começam com `[DocGen]` foram conferidos pelo DocGen, sem modelo. Os outros foram
  escritos pelo modelo: leia o plano antes de aprovar.

**Quem faz o trabalho.** Sem servidor, os agentes rodam dentro deste comando, que por isso só termina
quando eles param. Com um `docgen serve` ligado, eles rodam no servidor, e o comando acompanha.

| `Ctrl+C` | O que acontece com a tarefa |
|---|---|
| Sem servidor | Para e fica como `FAILED (INTERRUPTED)`. `docgen task resume <tarefa>` continua depois |
| Com servidor | Continua no servidor; só este comando para de acompanhar. `docgen task cancel <tarefa>` a cancela |

**Quando a tarefa falha**, o comando sai com o código abaixo e diz como continuar. O pedido não se
perde: resolvida a causa, `docgen task resume <tarefa>` tenta de novo.

| `code` | Causa | Código de saída |
|---|---|---|
| `ENGINE_UNAVAILABLE` | A engine não está instalada ou não iniciou | 5 |
| `PROVIDER_UNAVAILABLE` | O Ollama não responde | 5 |
| `TIMEOUT` | A engine não respondeu a tempo | 5 |
| `MODEL_NOT_FOUND` | O modelo não está no Ollama | 3 |
| `REPOSITORY_UNAVAILABLE` | A pasta do projeto não está no lugar | 4 |
| `CONTEXT_TOO_SMALL` | O pedido não cabe na janela de contexto do modelo; peça menos numa tarefa nova | 1 |
| `STEP_LIMIT` | O modelo pediu ferramentas até acabar o limite de passos, sem chegar a um plano | 1 |
| `OUTPUT_INVALID` | As respostas do modelo não formaram um plano válido | 1 |

## 13. Executar um plano (`docgen execute`)

```bash
docgen project allow-writes        # uma vez por projeto
docgen plan approve 4f0c8a1e --version 1
docgen execute 4f0c8a1e
```

Aprovar o plano não muda nada: executar é outra decisão sua. O Executor segue o plano etapa por etapa.
Para cada etapa ele propõe as alterações, o comando mostra o diff e pergunta:

```text
Operation 1 of task 4f0c8a1e: change 1 file (WAITING_APPROVAL)
For step 1

What the model says it does
  Adds the health endpoint.

[DocGen] Changes how the project is built or what it depends on: pom.xml

modify pom.xml (+1 -0)
@@ -12,3 +12,4 @@
...
Write 1 file as shown (operation 1)? [y/N]
```

- **O que vale é o diff.** O resumo foi escrito pelo modelo e pode não corresponder à alteração. As
  linhas `[DocGen]` foram conferidas pelo DocGen, sem modelo. O diff mostra o arquivo como ele é,
  também com segredos, se houver: cuidado ao copiar a saída.
- **"Não".** O comando pergunta o motivo. Com um motivo, uma alteração recusada volta ao Executor, que
  propõe outra; uma remoção ou um comando recusado fica de fora, e a execução segue. Sem motivo, nada é
  decidido: o comando sai com 6 e a tarefa espera. `docgen execute <tarefa>` volta à mesma pergunta.
- **Apagar arquivos** é sempre uma operação separada, com a própria pergunta.
- **Se um arquivo mudar** entre a pergunta e a escrita, nada é escrito, e o Executor propõe de novo
  sobre o arquivo atual.
- **Documentação.** Depois da última etapa do plano, se o projeto tem documentação e o código mudou, um
  agente propõe atualizá-la, com o mesmo diff e a mesma pergunta. Ele só pode mudar arquivos de
  documentação. Recusada duas vezes, fica de fora.
- **Verificações.** Depois rodam os comandos declarados com `--verify` (seção 14). Se um falhar, um
  agente procura a causa (seção 13.1).
- **Revisão e memória.** No fim, um agente revisa o que mudou (seção 13.2). O DocGen grava um relatório
  da tarefa na memória, e um agente pode propor até 3 notas, que esperam o seu `docgen memory approve`.
  Uma tarefa cancelada ou interrompida não deixa nenhum dos dois. Se o vault não puder ser alcançado na
  hora, o relatório fica no banco do DocGen e vai para o vault na próxima leitura dele.
  Se um desses passos falhar, a tarefa termina assim mesmo, e o histórico diz o que faltou.
- **Git.** O DocGen só escreve nos arquivos: não faz commit nem cria branch. Comece com a árvore limpa,
  e `git diff` mostra o que a execução mudou.

**Sem terminal** (scripts, CI, `--non-interactive`, `-o json`), nada é aprovado. O comando sai com 6 e
mostra como decidir pelo número, que é a prova do que foi lido:

```bash
docgen operation show 4f0c8a1e 1
docgen operation approve 4f0c8a1e 1
```

Se outra operação tomou o lugar daquela, a aprovação sai com 4 (`APPROVAL_OUTDATED`).

**Arquivos mudados por fora.** Se a execução parou no meio e um arquivo que ela já tinha mudado foi
editado depois, `task resume` sai com 4 (`RESUME_CONFLICT`) e lista os arquivos. Restaure-os, ou use
`docgen task resume <tarefa> --replan` para pedir um plano novo sobre os arquivos como estão.

| `code` da falha | Causa | Código de saída |
|---|---|---|
| `VALIDATION_FAILED` | Uma verificação falhou. Num erro com código de saída 2, o mesmo nome quer dizer argumento inválido | 1 |
| `WRITE_NOT_ALLOWED` | O projeto deixou de permitir escrita no meio da execução | 4 |
| `WRITE_FAILED` | Um arquivo não pôde ser escrito; os escritos antes dele voltaram ao que eram | 1 |
| `ROLLBACK_INCOMPLETE` | Uma alteração parou no meio e **nem tudo voltou ao que era**. A mensagem diz quais arquivos continuam mudados, e `docgen operation show` guarda a lista. `docgen task resume <tarefa>` termina a escrita; com `--replan`, o plano novo parte dos arquivos como estão | 1 |
| `ITERATION_LIMIT` | As verificações ainda falham depois de todas as correções permitidas (3 por padrão) | 1 |

As falhas da seção 12 também valem aqui.

### 13.1. Quando uma verificação falha (`docgen debug`)

O agente lê a saída do comando que falhou e os arquivos, e o comando mostra o que ele concluiu:

```text
Operation 4 of task 4f0c8a1e: correct what made a verification fail (WAITING_APPROVAL)

What is wrong, as the model sees it
  The test expects the version field, which the endpoint does not return.

The step it would add
  Return the version
  Add the version to the answer of the health endpoint.

Files:         src/Health.java

Yes changes no file: each change of the step is shown and asked, as the others.
No stops the task as FAILED, which you can resume after solving it yourself.

Go on with this correction (operation 4)? [y/N]
```

- **"Sim"** só acrescenta uma etapa. Cada alteração dela ainda aparece como diff e é pedida, e as
  verificações rodam de novo no fim.
- **"Não"** para a tarefa em `FAILED (VALIDATION_FAILED)` e o comando sai com 1. Leia a saída com
  `docgen operation show`, corrija você mesmo e rode `docgen task resume <tarefa>`, que repete só as
  verificações.
- **`docgen debug <tarefa>`** faz o mesmo que retomar e devolve todas as rodadas de correção. Use quando
  quiser que o agente tente de novo, ou depois de `ITERATION_LIMIT`.
- O agente também pode concluir que mudar os arquivos não resolve, como quando falta um programa. A
  tarefa para, e a causa que ele aponta fica no log da execução.

### 13.2. Revisão (`docgen review`)

A revisão compara os arquivos de antes da execução com os que estão no disco. O comando `execute` mostra
o resultado no fim, e `docgen review <tarefa>` mostra de novo:

```text
Review 1 of task 4f0c8a1e, by qwen3:8b
It asks for changes.
  The endpoint works, but anyone can call it.

HIGH SECURITY src/Health.java
  The endpoint tells the version to anyone.
  Suggestion: Ask for the session first.

MEDIUM TESTS (a rule of DocGen)
  [DocGen] No verification ran on this result.
```

- **O veredito vem dos achados.** Um achado `HIGH` do modelo pede mudanças, e o comando pergunta se você
  quer a correção, como na seção 13.1. Aqui, "não" termina a tarefa em `COMPLETED`, com os achados
  abertos.
- **"Nothing serious was found" não é garantia.** Um modelo deixa passar problemas e aponta outros que
  não existem. Os achados marcados `(a rule of DocGen)` não vieram do modelo.
- **`--again`** revisa os arquivos como estão agora, por exemplo depois de uma correção sua. Só vale para
  uma tarefa que terminou e mudou arquivos, e não muda a tarefa.
- **Um teste que passou só vale para os arquivos em que rodou.** Se algum arquivo do projeto mudou
  depois, por você ou por um comando, o resultado antigo deixa de contar e a revisão diz isso:

  ```text
  [DocGen] No verification is known to have run on the files as they are now. Earlier results do not count for them: check.
  ```

  `--again` não roda as verificações: rode os testes você mesmo. Se a mensagem aparece sem você ter
  mudado nada, a própria verificação escreve no projeto. O log da execução diz quais arquivos; se são
  gerados, ponha-os no `.gitignore`. Uma mudança em arquivo ignorado ou em `.env` não é percebida,
  porque o DocGen não lê esses arquivos.
- **Em scripts:** o código de saída diz se há uma revisão, não o que ela achou. Leia `verdict` com
  `-o json`.

## 14. Comandos do projeto (`docgen project command`)

O DocGen não roda nada que você não tenha declarado. Um agente pede um comando pelo nome e não pode
mudar o programa nem os argumentos.

```bash
docgen project command add test --verify -- ./mvnw -q test
docgen project command enable
```

- **Depois de `--`** vem o programa e os argumentos, exatamente como vão rodar, na pasta do projeto. Não
  há shell: `|`, `&&`, `*` e `$VAR` não funcionam. Para isso, declare um script do projeto. O `--` é
  obrigatório; sem ele, uma opção como `--debug` seria do DocGen, e não do programa.
- **Sem pasta no nome**, como em `python`, o programa é procurado só no `PATH`. Um programa do projeto
  leva a pasta: `./mvnw`.
- **No Windows**, escreva a extensão de um script: `.\mvnw.cmd`, e não `./mvnw`, que é o script de Linux
  e macOS. Só a extensão `.exe` pode ficar de fora.
- **`--verify`** também roda o comando depois da última etapa de cada plano.
- **`--preapproved`** roda sem perguntar. Sem essa opção, cada execução pede aprovação.
- **`--timeout`** vai de 1 a 3600 segundos (padrão: 600).
- **Mudar uma declaração** vale também para o que ainda não rodou. Se você troca o programa ou os
  argumentos, retira a pré-aprovação ou desliga os comandos, o que dependia disso não roda, e o DocGen
  pergunta de novo se ainda precisar do comando. Um tempo-limite menor passa a valer na hora; um maior,
  só a partir do próximo pedido. Um comando que já está rodando não é afetado: para pará-lo, cancele a
  tarefa.
- **Desligados por padrão.** `enable` liga todos os comandos do projeto, e `disable` desliga sem apagar as
  declarações. Um projeto tem no máximo 10.
- **Segredos.** Um argumento que parece um segredo é recusado, porque a declaração é guardada e mostrada.
  O comando recebe só parte das variáveis de ambiente (`PATH`, idioma, pastas do usuário e das
  ferramentas de build): um `GITHUB_TOKEN` do seu terminal não chega a ele.

> **O DocGen não é um sandbox.** Um comando roda com as suas permissões. Rodar os testes executa o
> código do projeto, inclusive o que o agente escreveu e você aprovou no diff. Com um comando
> pré-aprovado, aprovar o diff é também aprovar que esse código rode.

## 15. Primeiro uso e diagnóstico (`docgen init --guided`, `docgen doctor`)

**`docgen init --guided`** é o primeiro comando de quem acabou de instalar. Ele prepara o DocGen como o
`init`, mostra o mesmo exame do `doctor` e pergunta só o que falta:

1. **O modelo padrão**, entre os que o Ollama já tem, quando nenhum foi escolhido ou o escolhido não
   está mais lá. O DocGen não baixa modelos.
2. **A pasta do primeiro projeto**, quando nenhum foi registrado.

`Enter` deixa a pergunta para depois. O comando não troca uma escolha sem perguntar, não deixa o
DocGen escrever em nenhum projeto e não roda nada do projeto. Rodar de novo num DocGen já configurado
não pergunta nada. Sem terminal, com `--non-interactive` ou com `-o json`, ele só mostra o exame e os
próximos comandos.

**`docgen doctor`** responde "o que está errado aqui?". O `status` para quando o Core não abre; o
`doctor` relata essa falha e segue com o que ainda dá para examinar:

| Grupo | O que examina |
|---|---|
| Aplicação | Versão, arquivos do pacote (comparados com a lista de SHA-256 gravada na montagem), o que o nome `docgen` abre no terminal, plataforma, pasta de dados, espaço em disco |
| Core | Se abre, se outro processo está com a pasta de dados, servidor local, banco e migrações, cofre de chaves, memória |
| IA | Engine, Ollama, modelos instalados e modelo padrão |
| Máquina | Processador, memória e placas de vídeo, só como o sistema informa |

Cada item sai como `OK`, `WARNING` (o DocGen funciona, uma parte não), `ERROR` (o DocGen não funciona
até resolver) ou `UNKNOWN` (não deu para saber, e o DocGen não adivinha). Depois vêm o que dá para fazer
agora, com e sem IA, e a próxima ação. `--verbose` mostra também as versões, os modelos e todas as
ações.

O que ele **não** faz: não cria a pasta de dados, não conserta nada, não baixa nem roda modelo, não
liga nem desliga o Ollama. Ele só pergunta ao Ollama a versão e a lista de modelos. Como em qualquer
comando, abrir o banco de uma versão anterior o atualiza, depois de uma cópia.

Com um `docgen serve` ligado, quem responde pelo Core é o servidor. O modelo padrão e a lista de
modelos ficam `UNKNOWN`, porque a API ainda não os oferece. Com o aplicativo desktop aberto, os itens
do Core ficam `UNKNOWN`: feche-o para examinar tudo.

Com `-o json`, o documento tem `generatedAt`, `overall`, `versions`, `machine`, `checks` (`id`, `group`,
`label`, `state`, `detail`, `action`), `capabilities` (`id`, `label`, `state`, `reason`), `models`,
`projects` e `nextAction`. O que não se soube vem como `null`. O `init --guided` devolve
`dataDirectory`, `created`, `keyProtection`, esse documento em `environment` e `nextSteps` (`command`,
`purpose`), o recomendado primeiro.

```bash
docgen doctor -o json | jq -r '.checks[] | select(.state == "ERROR") | .action'
```

### 15.1. Relatório para pedir ajuda (`docgen doctor --export=<arquivo>`)

Grava o mesmo exame num arquivo novo: Markdown se o nome terminar em `.md`, JSON se terminar em
`.json`. O DocGen não troca um arquivo que já existe, não cria a pasta e não envia o arquivo a ninguém.

O arquivo é escrito para poder sair da máquina. Ele leva versões, sistema, estado de cada item, códigos
de erro, o que fazer, os modelos do Ollama e **quantos** projetos existem. Não leva caminhos, nomes de
projetos, conteúdo de arquivos, prompts, respostas de modelos, memórias, chaves nem variáveis de
ambiente. Cada item tem um texto para a tela e outro para o arquivo; por garantia, um texto que ainda
cite uma pasta da máquina é trocado por um aviso, e o nome da sua conta, por `<user>`. Leia o arquivo
antes de enviar.

## 16. Cópia de segurança (`docgen backup`)

Tudo o que o DocGen guarda está num banco só, cifrado: projetos, tarefas e o histórico delas, planos,
aprovações, execuções, relatórios, documentos, configurações, auditoria e memórias.

**`docgen backup create`** copia esse banco. O DocGen não copia os arquivos de um banco aberto, porque
a cópia poderia ficar com meia alteração: quem escreve a cópia é o próprio H2. Depois o DocGen abre a
cópia com a chave, lê todas as linhas e só então dá ao arquivo o nome final, como
`backup-docgen-20261229-141607692-v14.zip`. O arquivo fica em `backups/`, na pasta de dados, ou na
pasta de `--to`.

O `.zip` tem o banco, **ainda cifrado**, e `docgen-backup.json`, com data, versões, contagens, tamanho e
SHA-256. A chave não vai na cópia. O DocGen nunca apaga uma cópia que você pediu. Ele também copia o
banco antes de atualizá-lo e guarda as cinco últimas dessas cópias; o `list` mostra os dois tipos.

| Situação | A cópia resolve? |
|---|---|
| O banco estragou ou foi apagado, na mesma conta do mesmo computador, e a pasta `keys` está lá | Sim, com `docgen backup restore` |
| Voltar ao que o DocGen guardava num dia anterior | Sim, numa pasta nova. Os repositórios não voltam: para isso há o Git |
| Levar os dados para outro computador ou outra conta | **Não.** A chave só abre na conta em que nasceu (ADR 0009) |
| A pasta `keys` ou o item do cofre do sistema se perdeu | **Não.** Ninguém abre a cópia, nem o DocGen |
| Ter os dados num formato aberto | **Não.** Para ler as notas fora do DocGen há `docgen memory connect --export-notes`; o resto sai com `-o json`, comando por comando |

No Linux e no macOS, se a chave estava num arquivo e passou para o cofre do sistema, as cópias
anteriores não abrem mais: peça outra.

**`docgen backup verify [<cópia>]`** confere se o arquivo é o que foi escrito, se abre com a chave desta
pasta de dados e se todas as linhas são lidas. Não muda nada. `<cópia>` é um nome do `list` ou o caminho
de um arquivo.

**`docgen backup restore <cópia> --into=<pasta nova>`** cria uma pasta de dados com o banco da cópia e a
mesma chave. Funciona também quando o banco em uso não abre mais. Ele não escreve por cima de nada e
não muda a pasta em uso, nem passa a usar a nova sozinho:

1. Veja o que voltou: `docgen --data-dir "<pasta nova>" project list`.
2. Para continuar com ela, feche o aplicativo e o `docgen serve`, renomeie a pasta de dados atual e dê o
   nome dela à nova. Guarde a antiga até ter certeza. As outras cópias também abrem com a pasta nova.

As permissões de escrita e os comandos declarados voltam como eram no dia da cópia. O `restore` avisa
quando há projeto em que o DocGen pode escrever: confira antes de rodar uma tarefa.

Com `-o json`, `create` devolve a cópia (`file`, `kind`, `createdAt`, `bytes`, `schemaVersion`,
`application`, `projects`, `tasks`, `notes`) e `list`, uma lista delas; o que uma cópia de antes de uma
atualização não diz vem como `null`. `verify` e `restore` devolvem o que leram (`file`, `schemaVersion`,
`newer`, `projects`, `writableProjects`, `tasks`, `notes`, `rows`, `restoredTo`).
