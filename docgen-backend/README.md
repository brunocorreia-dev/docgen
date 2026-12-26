# docgen-backend

Infraestrutura Java do DocGen: regras de negócio, persistência, operações, guardião de arquivos
e gerenciamento da engine Python. Roda na mesma JVM da interface, sem servidor web (D-01).

**Status:** Fases 02 a 04 concluídas. A parte Java da Fase 05 está no PR #21, aguardando
revisão: guardião de arquivos (inventário, `.gitignore`, exclusões, limites, filtro de segredos,
escrita autorizada), cliente do contrato 1.2, fila de inferência, gerenciamento de modelos,
hardware, análise de código, documentos com versões e chat. As telas que usam esses serviços
chegam na Fase 06.

## Organização

| Pacote | Conteúdo |
|---|---|
| `bootstrap` | `ApplicationLifecycle` (pasta de dados + bloqueio + contexto Spring), `DocGenBootstrap`. |
| `platform` | Resolução da pasta de dados por SO, criação segura da pasta, `SingleInstanceLock`. |
| `tasks` | `BackgroundTaskExecutor` (threads virtuais), `ThreadGuard` (proíbe I/O na thread da UI). |
| `logging` | `SensitiveDataMasker` e conversores do Logback que aplicam a máscara a mensagens e exceções. |
| `persistence` | URL do H2 a partir da pasta de dados, backup antes de migração (`MigrationBackup`), cifra do banco (`DatabaseEncryption`) e chave selada pelo cofre do sistema (`DatabaseKeyStore`, `KeyProtector`, `SecretVault`), varredura de entidades e repositórios. |
| `workspace` | `ProjectService`: criar, listar, abrir, renomear, configurar e remover projetos. |
| `files` | Guardião de arquivos: `RepositoryPathPolicy` (raiz de projeto), `FileGuardian` (inventário e pacote de contexto), `SecretRedactor`, `SensitiveFiles`, `AuthorizedWriter` (única escrita em pasta do usuário). |
| `ai` | `AiOperations` (fila de operações de IA, D-24), `ModelService`, `HardwareService` (OSHI, D-15), `ProjectContext` (modelo, janela de contexto e pacote de contexto de um pedido). |
| `analysis` | `AnalysisService`: análise de código e relatórios guardados. |
| `documents` | `DocumentService`: geração, edição, versões, diferença (`LineDiff`), aplicação no repositório, exportação e reimportação. |
| `chat` | `ChatService`: conversas, mensagens e respostas em streaming. |
| `settings` | `SettingsService` e o catálogo `Settings` (configurações globais e por projeto). |
| `operations` | `OperationService` e a máquina de estados `OperationState`. |
| `engine` | `EngineProcessManager` (processo da engine), `EngineClient` (HTTP do contrato), `EngineContract` (modelos JSON), `EngineDiagnostics` (eco ponta a ponta registrado como operação). |
| `shared` | Relógio da aplicação: em microssegundos, a precisão do banco, e sem repetir um instante, para que os registros voltem na ordem em que foram feitos. |

## Persistência (ADR 0003)

- H2 embarcado em modo arquivo em `<pasta de dados>/database/docgen.mv.db`. Sem servidor e sem
  porta; só o Java abre o banco.
- O Flyway é o único que altera o esquema (`src/main/resources/db/migration`); o JPA só valida
  (`ddl-auto: validate`). Migração aplicada nunca é editada: muda-se com uma nova.
- Antes de uma migração pendente num banco existente, o banco é copiado com `BACKUP TO` para
  `<pasta de dados>/backups/docgen-<data UTC>-v<versão>.zip`. Ficam as 5 cópias mais novas. Se o
  backup falhar, a migração não roda e a aplicação não inicia.
- V1 cria `project`, `project_setting`, `app_setting` e `operation`. V2 (Fase 05) cria
  `analysis_report`, `document`, `document_version`, `conversation` e `chat_message`. Remover um
  projeto apaga, em cascata, suas configurações, operações, relatórios, documentos e conversas.
  O repositório no disco nunca é tocado.
- Conteúdos (relatórios, versões de documentos, mensagens) ficam no banco, que está na pasta de
  dados (D-19).
- `UpgradeFromV1Test` cria um banco no esquema V1 com dados, inicia a aplicação atual e confere
  o backup, os dados mantidos e as tabelas novas (critério 2 da Fase 03). O `MigrationBackupTest`
  usa uma migração só de teste para simular "a próxima versão".
- O banco é cifrado com AES (ADR 0008). A chave fica em `<pasta de dados>/keys/database.key`,
  selada pelo DPAPI no Windows e, no macOS e no Linux, com AES-256-GCM por uma chave guardada no
  Keychain ou no Secret Service, chamados pela JNA (ADR 0009). Sem cofre utilizável, vale o
  protetor `file`, com aviso.
- Os testes rodam com `docgen.key-vault=none` (definido no `pom.xml` raiz), então nenhuma build
  escreve no Keychain ou no chaveiro de quem desenvolve; os testes do envelope e da promoção usam
  um cofre falso. O `SystemVaultTest` testa o cofre real só com `DOCGEN_VAULT_TESTS=1`.
  `infrastructure/scripts/with-test-vault.sh` roda um comando com um chaveiro descartável e essa
  variável: no Linux, um GNOME Keyring numa sessão D-Bus própria, sem tocar no chaveiro do
  usuário; no macOS, um keychain temporário, só no CI.

## Raiz de projeto (`RepositoryPathPolicy`)

O caminho precisa ser absoluto, sem segmentos `..`, de um diretório existente que o usuário
consegue listar. É guardado como caminho real (links simbólicos resolvidos), e as regras abaixo
valem para onde ele realmente leva. São recusados como raiz:

- a raiz do sistema de arquivos e a pasta pessoal do usuário (exatamente ela);
- qualquer caminho que contenha a pasta de dados do DocGen ou esteja dentro dela;
- pastas de credenciais na pasta pessoal e tudo dentro delas: `.ssh`, `.gnupg`, `.aws`,
  `.azure`, `.kube`, `.docker`, `.password-store` e, no macOS, `Library/Keychains`;
- pastas de sistema e tudo dentro delas: no Linux `/etc`, `/proc`, `/sys`, `/dev`, `/boot`,
  `/bin`, `/sbin`, `/lib*`, `/usr/bin`, `/usr/sbin`, `/usr/lib`, `/usr/libexec` e `/run`; no
  macOS `/System`, `/Library`, `/bin`, `/sbin`, `/usr/bin`, `/usr/sbin`, `/usr/lib`,
  `/private/etc`, `/private/var/db` e `/dev`; no Windows `%SystemRoot%`, `%ProgramFiles%`,
  `%ProgramFiles(x86)%` e `%ProgramData%`.

A lista é uma barreira contra escolhas perigosas, não a única: o guardião abaixo decide o que é
lido dentro da raiz.

## Guardião de arquivos (EP-05)

A engine nunca lê o disco (D-05): o Java monta o **pacote de contexto** e o envia no pedido.

**Inventário** (`FileGuardian.inventory`): percorre o repositório sem seguir links simbólicos e
registra cada exclusão com o motivo (`ExclusionReason`), nesta ordem:

1. links simbólicos e arquivos especiais (nunca seguidos nem lidos);
2. pastas padrão: `.git`, `.hg`, `.svn`, `node_modules`, `.venv`, `venv`, `__pycache__`, caches
   de ferramentas, `.idea`, `.vscode`, `target`, `build`, `dist`, `out` e semelhantes;
3. arquivos sensíveis (`SensitiveFiles`, não pode ser desligado): `.env` e `.env.*` (exceto
   `.env.example`, `.sample`, `.template`), `.netrc`, `.npmrc`, `.pypirc`, `.pgpass`,
   `.git-credentials`, arquivos de credenciais e segredos (`credentials*`, `secrets.*`,
   `*.secret(s).*`, `client_secret.json`, `service-account.json`), chaves SSH, `known_hosts`,
   `authorized_keys`, estado e variáveis do Terraform, e as extensões `pem`, `key`, `p8`, `p12`,
   `pfx`, `jks`, `keystore`, `truststore`, `ppk`, `asc`, `gpg`, `pgp`, `kdbx`, `ovpn`, `der`,
   `crt`, `cer`, `csr`; e tudo dentro de `.ssh`, `.gnupg`, `.aws` e `.azure`;
4. `.gitignore` de cada pasta (JGit, D-14), se `files.respect-gitignore` for `true`;
   `.git/info/exclude` e o `.gitignore` global não são lidos;
5. regras do projeto (`files.exclude-patterns`, mesma sintaxe do `.gitignore`);
6. limites: profundidade e número de entradas.

**Pacote de contexto** (`FileGuardian.contextPackage`): lê os arquivos permitidos em ordem de
prioridade (README da raiz, manifestos, outros documentos, depois os mais rasos), sem seguir
links (o arquivo é aberto com `NOFOLLOW_LINKS`, então um arquivo trocado por link depois do
inventário não é lido), só texto UTF-8 sem byte nulo, e substitui segredos por `[REDACTED]`
(`SecretRedactor`: blocos de chave privada, chaves AWS, tokens do GitHub, GitLab, Slack, Google,
Stripe, npm, `sk-`, JWT, `Bearer`/`Basic`, credenciais em URL e atribuições a nomes como
`password`, `token`, `secret`; referências como `${VAR}` ou `os.environ[...]` são mantidas). O
relatório (`ContextPackage.Report`) lista incluídos, excluídos com motivo, bytes, redações e se
algum limite cortou arquivos; ele é mostrado ao usuário e guardado com a análise.

| Limite (`FileLimits.DEFAULT`) | Valor |
|---|---|
| Entradas percorridas | 50.000 |
| Profundidade | 32 |
| Tamanho por arquivo | 256 KiB |
| Pacote (custo em JSON) | 700.000 caracteres (o contrato aceita até 900.000) |
| Arquivos no pacote | 2.000 |

**Escrita autorizada** (`AuthorizedWriter`): a única forma de escrever numa pasta do usuário
(EP05-T07). Exige confirmação explícita e, no repositório, a permissão de escrita do projeto;
recusa caminhos absolutos, `..`, nomes inválidos e qualquer link no caminho; confere o SHA-256
do arquivo que o usuário revisou (um arquivo mudado no meio do caminho não é sobrescrito); escreve
num temporário e troca de forma atômica. Não copia nada para a pasta de dados: antes de aplicar uma
versão, o `DocumentService` guarda o arquivo que vai ser substituído como versão `IMPORTED` do
documento, no banco cifrado, e recusa substituir um arquivo que não pode guardar (ADR 0010). A exportação recusa pastas que contêm a pasta de dados ou estão dentro dela.

## Configurações

Só chaves do catálogo `Settings` podem ser lidas ou gravadas. Um valor só é gravado quando o
usuário o muda; até lá vale o padrão.

| Chave | Escopo | Padrão | Valores aceitos |
|---|---|---|---|
| `ui.language` | aplicação | `pt-BR` | `pt-BR`, `en` |
| `files.respect-gitignore` | projeto | `true` | `true`, `false` |
| `files.exclude-patterns` | projeto | vazio | Um padrão por linha, até 4000 caracteres, sem caracteres de controle além da quebra de linha |
| `ai.model` | aplicação | vazio | Nome de modelo do contrato (`[A-Za-z0-9][A-Za-z0-9._:/-]{0,199}`); vazio = nenhum escolhido |
| `ai.context-window` | aplicação | `8192` | Inteiro de 1024 a 1.048.576 (tokens enviados como `num_ctx`) |

As de arquivos são lidas pelo guardião a cada inventário; as de IA, a cada pedido. A tela de
configurações chega na Fase 06.

## Operações

Estados: `PENDING` → `RUNNING` → `SUCCEEDED` | `FAILED` | `CANCELLED`; de `PENDING` também se vai
direto a `FAILED` ou `CANCELLED`. Estados finais não mudam. Ao iniciar, a aplicação marca como
`FAILED` (código `INTERRUPTED`) toda operação deixada `PENDING` ou `RUNNING` pela execução
anterior; nenhuma é retomada sozinha.

Testes: `./mvnw -pl docgen-backend verify`. Incluem a verificação de que nenhuma porta TCP é
aberta (Linux) e de que um token `Bearer` não chega ao arquivo de log.

## IA (EP-04, EP-06 a EP-08)

**Fila (`AiOperations`, D-24):** cada operação de IA é registrada como `PENDING` ao entrar na
fila e roda quando chega sua vez, uma por vez em cada faixa (`Lane`): `INFERENCE` (análise,
documentos, chat, teste de inferência) e `DOWNLOAD` (download de modelos, que não disputa o
modelo). Inventário, edição e o resto da aplicação continuam concorrentes. `queue(lane)` mostra a
fila (a que roda primeiro); `cancel(id)` cancela na hora uma operação na fila ou pede à engine
que pare a que está rodando. O resultado chega por um `AiTicket` (`CompletableFuture`); erros da
engine mantêm o código do contrato, e a engine fora do ar vira `ENGINE_UNAVAILABLE`.

**Modelos (`ModelService`):** status do Ollama (D-17: só detecta; `UNAVAILABLE` quando a engine
roda mas o Ollama não responde), instalados, detalhes, download e remoção (os dois exigem
confirmação e viram operações) e teste de inferência.

**Hardware (`HardwareService`, D-15):** CPU, memória total e disponível, GPUs e espaço livre na
pasta de dados, lidos com OSHI. A VRAM vem como o sistema informa; quando não informa, fica vazia
("não foi possível detectar"). `ModelFit` estima se um modelo cabe (GPU, memória disponível,
memória total ou grande demais) com uma margem heurística, mostrada como estimativa.

**Análise, documentos e chat:** cada pedido lê o projeto pelo guardião naquele momento
(`ProjectContext`), usa o modelo escolhido (`ai.model`, ou outro por pedido) e guarda o
resultado com o modelo e a versão de prompt que o produziram. Documentos nunca vão para o
repositório sem `previewApply` (diferença e hash atuais) seguido de `apply` com confirmação; a
exportação vai para uma pasta escolhida. O chat guarda a mensagem do usuário na hora e a resposta
só quando termina; uma resposta cancelada ou com erro não é guardada.

## Engine (ADR 0004, contrato `engine-api` 1.2)

O `EngineProcessManager` inicia a engine em segundo plano quando a aplicação sobe (se
`docgen.engine.autostart` for `true`) e:

1. gera um token novo (32 bytes de `SecureRandom`) a cada início e o envia pela entrada padrão,
   nunca por argumento ou variável de ambiente; o token não aparece no log;
2. inicia o processo na pasta de dados, e não na pasta em que o DocGen foi iniciado (um Python com
   `-m` procura módulos primeiro ali), e remove do ambiente dele as variáveis `PYTHON*` (carregariam
   outro código no interpretador) e `OTEL_*`/`FASTAPI_*` (configuram exportação de telemetria);
3. lê a linha de handshake (até 4096 bytes, com prazo), confere a versão MAJOR do contrato e faz
   um health check antes de marcar a engine como `AVAILABLE`;
4. se a engine cai, reinicia com espera crescente até `max-restarts` vezes; depois fica `FAILED`
   até o próximo início da aplicação;
5. ao encerrar, pede `shutdown`, fecha a entrada padrão, espera `shutdown-grace` e só então mata o
   processo e seus descendentes.

O `EngineClient` usa o `HttpClient` do JDK só para `127.0.0.1`, sem proxy e sem redirecionamento,
com o token no cabeçalho `Authorization`. No streaming NDJSON, confere a ordem (`seq`) e o id da
operação, e encerra a leitura após `stream-inactivity-timeout` sem eventos.

Com a engine indisponível, todo o resto (projetos, configurações, histórico) continua
funcionando; quem chama a engine recebe `EngineUnavailableException`.

| Propriedade (`docgen.engine.*`) | Padrão | Efeito |
|---|---|---|
| `command` | — | Comando da engine, separado por vírgulas (desenvolvimento). Tem precedência sobre `directory`. Um caminho relativo parte da pasta em que o DocGen foi iniciado. Um nome simples, como `python`, é procurado só no `PATH`; no Windows, com as extensões do `PATHEXT` e sem as entradas vazias ou relativas. |
| `directory` | — | Pasta com o executável `docgen-engine(.exe)`. O app empacotado a define como `$APPDIR/engine`. |
| `autostart` | `true` | Inicia a engine junto com a aplicação. |
| `handshake-timeout` | `30s` | Prazo para a linha de handshake. |
| `connect-timeout` / `request-timeout` | `2s` / `10s` | Prazos do cliente HTTP. |
| `stream-inactivity-timeout` | `60s` | Prazo máximo sem eventos num streaming. |
| `shutdown-grace` | `5s` | Espera pelo encerramento voluntário antes de matar o processo. |
| `max-restarts` / `restart-backoff` | `3` / `1s` | Reinícios após queda e a espera inicial (dobra a cada tentativa). |
| `ollama-url` | `http://127.0.0.1:11434` | Endereço do Ollama, enviado no handshake. Só loopback (`127.0.0.1`, `localhost`, `[::1]`); outro valor impede a aplicação de iniciar (D-23). |

Sem `command` nem `directory`, o estado é `NOT_CONFIGURED`. Os testes de ciclo de vida usam a
engine real de `docgen-ai/.venv`; com `DOCGEN_REQUIRE_ENGINE=true` (no CI), a falta dela reprova
o build em vez de pular os testes.

## Responsabilidades

- Projetos, configurações e histórico (H2 + Flyway — ADR 0003). Implementado na Fase 03.
- Guardião de arquivos: caminhos, `.gitignore`, exclusões, limites, segredos, escrita autorizada.
  Implementado na Fase 05.
- Operações: fila, estados, cancelamento. Fila de IA na Fase 05.
- Engine: início, handshake, health check, reinício e encerramento do processo Python (ADR 0004).
  Implementado na Fase 04.
- Serviços de aplicação consumidos pelo `docgen-desktop`.

## Regras

- Não depende de JavaFX (garantido pelo `pom.xml` do módulo).
- Pacote base: `io.github.brunocorreiadev.docgen.backend` (D-12).

Referências: [arquitetura geral](../docs/arquitetura/arquitetura-geral.md), [padrões](../docs/desenvolvimento/padroes.md).
