# DocGen — Linha de comando

| Campo | Valor |
|---|---|
| Documento | Guia da CLI `docgen` |
| Status | Fase B4 em andamento: os comandos desta página funcionam; os demais ainda não existem |
| Relacionados | [ADR 0011](../adr/0011-plataforma-cli-first-com-gui-web.md), [Decisões D-28 a D-44](../architecture/architecture-decisions.md), [Roadmap do backend](../implementation/backend-roadmap.md), [Contrato da API](../api/openapi.yaml) |

A CLI usa os mesmos serviços do Core que a API local e a interface gráfica. Os nomes de campo do JSON
seguem o contrato em `docs/api/openapi.yaml`. Um script que hoje lê a saída da CLI poderá passar
para a API sem mudar o mapeamento.

## 1. Comandos disponíveis

| Comando | O que faz | Inicia o Core | Usa a engine |
|---|---|---|---|
| `docgen --version`, `docgen --help` | Versão e ajuda | Não | Não |
| `docgen init` | Prepara a pasta de dados, o banco criptografado e a chave dele; depois verifica a engine e o Ollama. Pode rodar de novo | Sim | Sim, para verificar |
| `docgen status` | Estado do banco, do cofre de chaves, da engine, do provedor de modelos e da memória | Sim | Sim, para verificar |
| `docgen project add [<caminho>] [--name=<nome>]` | Registra um repositório local como projeto (padrão: a pasta atual) | Sim | Não |
| `docgen project list` | Lista os projetos registrados | Sim | Não |
| `docgen project inspect [<projeto>]` | Mostra o que o DocGen pode ler no projeto, o que fica de fora e por quê. Lê só nomes e tamanhos de arquivo | Sim | Não |
| `docgen analyze [<projeto>] [--model=<nome>]` | Analisa o projeto com o modelo: resumo, arquitetura, componentes e observações. O relatório fica no histórico do projeto | Sim | Sim |
| `docgen task list [--project=<projeto>] [--state=<estados>] [--sort=created\|updated] [--order=asc\|desc] [--limit=<n>] [--cursor=<c>]` | Lista as tarefas, uma página por vez (padrão: 25, as mais novas primeiro) | Sim | Não |
| `docgen task show <tarefa>` | Estado, progresso, falha e pedido de uma tarefa, com o próximo passo possível | Sim | Não |
| `docgen task history <tarefa>` | Todas as mudanças de estado da tarefa, da mais antiga para a mais nova | Sim | Não |
| `docgen task cancel <tarefa>` | Cancela a tarefa. Pede confirmação, porque não tem volta | Sim | Não |
| `docgen task resume <tarefa>` | Retoma uma tarefa interrompida a partir do último ponto salvo | Sim | Não |
| `docgen plan show <tarefa>` | Mostra a versão mais recente do plano: resumo, etapas, riscos e critérios de aceitação | Sim | Não |
| `docgen plan approve <tarefa> [--version=<n>]` | Aprova a versão do plano que você leu (seção 2.1) | Sim | Não |
| `docgen plan reject <tarefa> --comment=<texto> [--version=<n>]` | Recusa o plano e diz o que mudar; a tarefa volta para `PLANNING` | Sim | Não |
| `docgen serve [--port=<porta>]` | Roda o servidor local: a API REST em `127.0.0.1`, para a interface gráfica. Fica rodando até `Ctrl+C` (seção 9) | Sim | Não |

`<projeto>` aceita o id, o começo do id, o nome ou a pasta do projeto. Sem ele, vale o projeto da
pasta atual.

`<tarefa>` aceita o id completo ou o começo dele, com pelo menos 4 caracteres (as tabelas mostram os
8 primeiros). Um começo que serve para mais de uma tarefa é recusado com o código 2 e a lista das
candidatas. Só letras de `a` a `f`, dígitos e hífen são aceitos.

**Nenhum comando cria tarefas ainda.** Os comandos `task` e `plan` funcionam sobre o estado salvo no
banco, mas a tarefa nasce de `docgen plan "<pedido>"`, que chega na fase B7 com o Planner. Até lá, os
testes criam tarefas pelo serviço do Core.

Os outros comandos da visão (`plan "<pedido>"`, `execute`, `review`, `debug`, `memory`, `agent`,
`architecture`, `ui`) só aparecem na ajuda quando funcionarem. A fase de cada um está no
[roadmap](../implementation/backend-roadmap.md).

`docgen help <comando>` ou `docgen <comando> --help` mostra as opções de cada comando.

## 2. Opções globais

Valem para todos os comandos:

| Opção | Efeito |
|---|---|
| `-o json`, `--output=json` | Um documento JSON por comando na saída padrão (padrão: `text`) |
| `--no-color` | Texto sem cores. A variável `NO_COLOR` tem o mesmo efeito, e o JSON nunca tem cores |
| `-y`, `--yes` | Responde "sim" às confirmações. Nunca pula a aprovação de um plano |
| `--non-interactive` | Nunca pergunta nada: um comando que precisa de confirmação sai com o código 6 |
| `--data-dir=<pasta>` | Usa outra pasta de dados (também `DOCGEN_DATA_DIR`) |
| `--debug` | Mostra o stack trace dos erros inesperados na saída de erro |

### 2.1. Confirmações e aprovação de plano

- `task cancel` pede confirmação. `--yes` responde "sim" antes; `--non-interactive` sem `--yes` sai
  com o código 6 sem mudar nada. Uma resposta "não" também sai com 6 ("Not confirmed: nothing
  changed.").
- **`--yes` nunca aprova um plano** (decisão D-35). A aprovação precisa dizer qual versão foi lida:
  - `plan approve <tarefa> --version <n>` aprova a versão `n`. Se o plano mudou desde a leitura, sai
    com o código 4 e `APPROVAL_OUTDATED`, e nada é aprovado.
  - Sem `--version`, num terminal, o comando mostra o plano e pergunta. Aprova exatamente a versão
    mostrada.
  - Sem `--version`, em modo não interativo ou com `-o json`, sai com o código 6 e não aprova nada.
- `plan reject` não pede confirmação, porque não destrói nada: a tarefa volta para `PLANNING` e o
  comentário fica no histórico. Sem `--version`, recusa a versão que espera decisão.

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
  `DEPENDENCY_UNAVAILABLE`, `INTERNAL_ERROR`). Cinco códigos são só da CLI: `INSTANCE_BUSY`,
  `SERVER_RUNNING`, `PORT_IN_USE`, `APPROVAL_REQUIRED` e `CANCELLED`.
- Texto vindo de nomes de arquivo ou do modelo passa por um filtro: caracteres de controle não chegam
  ao terminal (ameaça T-06 do [modelo de ameaças](../arquitetura/modelo-de-ameacas.md)).

| Código | Significado |
|---|---|
| 0 | Sucesso |
| 1 | Erro inesperado (detalhe no arquivo de log) |
| 2 | Argumentos inválidos |
| 3 | Não encontrado (projeto, tarefa, nota) |
| 4 | Estado inválido ou conflito (por exemplo, o DocGen já está aberto) |
| 5 | Dependência indisponível (engine, Ollama, vault, ou o `docgen serve` que parou de responder) |
| 6 | Confirmação necessária em modo não interativo, ou recusada no terminal |
| 130 | Interrompido (`Ctrl+C`) |

`docgen status` e `docgen init` saem com 0 quando o estado geral é `UP` ou `DEGRADED`, e com 5
quando é `DOWN`, o que só acontece se o banco ou o cofre de chaves não funcionar. Com o Ollama
desligado, o estado é `DEGRADED`, e `docgen status && …` continua.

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
    { "name": "memory", "state": "DISABLED", "detail": "No vault connected." }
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

`analyze` devolve o relatório: `narrative` (resumo, arquitetura, componentes, observações), `facts`
(linguagens, manifestos, tecnologias), `analyzedFiles` e `context`. `context.included` traz `path`,
`bytes` e `redactions` de cada arquivo enviado ao modelo, e `context.excluded` traz `path` e
`reason` de cada arquivo deixado de fora. **Este formato é provisório:** o relatório de análise
entra no contrato na fase B4, e pode mudar até lá.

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

`plan show` devolve o plano (schema `Plan`): `taskId`, `version`, `summary`, `steps` (cada uma com
`index`, `title`, `description` e `files`), `risks`, `acceptanceCriteria` e `createdAt`. `plan
approve` e `plan reject` devolvem a tarefa depois da decisão.

## 4. Engine e modelo

`status`, `init` e `analyze` iniciam a engine Python (`docgen-ai`) e a encerram quando o comando
termina. Nenhum processo fica rodando depois.

- **Instalado:** a engine vem no pacote e é encontrada sozinha.
- **A partir do código:** aponte para o ambiente do `uv`, como no
  [guia para rodar hoje](../usuario/rodar-hoje.md):

  ```bash
  export DOCGEN_ENGINE_COMMAND="$PWD/docgen-ai/.venv/bin/python,-m,docgen_ai"
  ```

  A lista é separada por vírgulas. A propriedade `-Ddocgen.engine.command=…` tem o mesmo efeito.

`analyze` precisa do Ollama em `127.0.0.1:11434` com o modelo escolhido. Sem `--model`, vale o
modelo configurado nas preferências.

## 5. Cancelamento com `Ctrl+C`

`Ctrl+C` escreve "Cancelling..." na saída de erro, pede o cancelamento da etapa em andamento (a
análise, a partida da engine), encerra a engine e fecha o banco. O comando sai com 130. Se não
terminar em 15 segundos, o DocGen fecha mesmo assim.

Detalhes que valem para scripts:

- A engine ignora o `SIGINT` do terminal: quem a encerra é o Java, na ordem certa.
- Em `docgen serve`, `Ctrl+C` é o jeito normal de parar: o aviso é "Stopping the server...", as
  requisições em andamento terminam, os streams de eventos fecham e o comando sai com 130.
- Um comando iniciado em segundo plano (`&`) num shell não interativo ignora o `SIGINT`, como
  qualquer programa. Para cancelar, use `kill -TERM <pid>`, que segue o mesmo caminho e sai com
  143 (128 + 15, como `SIGTERM`). É assim que o teste de fumaça do pacote para o `docgen serve`.

## 6. Uma instância por vez, pasta de dados e logs

- Só um processo abre o banco por vez. Se o aplicativo desktop ou outro comando `docgen` estiver
  usando a mesma pasta de dados, o comando sai com 4 (`INSTANCE_BUSY`). Se quem está usando é um
  `docgen serve`, os comandos de projeto, tarefa e plano e o `status` enviam o trabalho para ele
  (seção 9.1). Os que precisam abrir o banco no próprio processo (`init`, `analyze`, outro
  `serve`) saem com 4 (`SERVER_RUNNING`), e a mensagem diz o endereço e o PID do servidor.
- A pasta de dados é a mesma do aplicativo desktop (veja a
  [seção 6 da instalação](../usuario/instalacao.md)). `--data-dir` ou `DOCGEN_DATA_DIR` escolhem outra.
- O log fica em `<pasta de dados>/logs/docgen.log`. Segredos são mascarados antes de chegar ao log (ameaça T-09).
- `--version` e `--help` não iniciam o Core e não criam nada na pasta de dados.

## 7. Instalação: o comando `docgen` no `PATH`

O instalador do DocGen traz dois lançadores: `DocGen`, o aplicativo, e `docgen-cli`, a linha de
comando (D-43). O segundo não se chama `docgen` porque macOS e Windows não diferenciam maiúsculas
de minúsculas no nome de arquivo: um `docgen` sobrescreveria o `DocGen`. Crie um link com o nome
`docgen` numa pasta do seu `PATH`:

**Linux (deb):**

```bash
mkdir -p ~/.local/bin && ln -sf /opt/docgen/bin/docgen-cli ~/.local/bin/docgen
```

**macOS:**

```bash
sudo ln -sf /Applications/DocGen.app/Contents/MacOS/docgen-cli /usr/local/bin/docgen
```

Se o app estiver em `~/Applications`, troque o caminho de origem.

**Windows:** use `docgen-cli.exe`, na pasta de instalação (por padrão
`%LOCALAPPDATA%\DocGen-App`). Colocar essa pasta no `PATH` **não** dá o comando `docgen`: o Windows
não diferencia maiúsculas de minúsculas e acharia `DocGen.exe`, o aplicativo. O instalador ainda não
registra a CLI no `PATH` (pendência da B2-T11).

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
API:           http://127.0.0.1:7311/api/v1 (contract 0.2.0-draft)
PID:           48213
Data:          /home/ana/.local/share/DocGen
Log:           /home/ana/.local/share/DocGen/logs/docgen.log

Other docgen commands on this data directory now send their work to this server.
Press Ctrl+C to stop it.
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
  {"url":"http://127.0.0.1:7311","port":7311,"pid":48213,"dataDirectory":"/home/ana/.local/share/DocGen","version":"0.1.0","apiContract":"0.2.0-draft"}
  ```

- O log da API (requisições recusadas, falhas) vai para o mesmo `logs/docgen.log`; o terminal só
  mostra o aviso de partida e de parada.

### 9.1. Os outros comandos com o servidor ligado (modo cliente)

Com um `docgen serve` rodando na mesma pasta de dados, os comandos `project`, `task`, `plan` e
`status` mandam o trabalho para ele pela API, em vez de abrir o banco (D-30, ADR 0013). Não há
opção para isso: a escolha é automática, a cada comando.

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
- `init` e `analyze` ainda precisam do banco no próprio processo e, com o servidor ligado, saem com 4
  (`SERVER_RUNNING`). A análise passa a rodar no servidor quando os agentes chegarem (B7).
