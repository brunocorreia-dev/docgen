# docgen-backend

Infraestrutura Java do DocGen: regras de negócio, persistência, operações, guardião de arquivos
e gerenciamento da engine Python. Roda na mesma JVM da interface, sem servidor web (D-01).

**Status:** Fase 03 implementada no PR da branch Java, aguardando revisão. Existem a pasta de
dados por SO, o bloqueio de instância única, a inicialização do Spring sem servidor web, o log
com rotação e mascaramento de segredos, o executor de tarefas de fundo e a persistência
(EP-02): banco H2 com Flyway, projetos, configurações, operações e a política de caminhos do
repositório. Engine Python, análise e UI dos projetos ainda não existem.

## Organização

| Pacote | Conteúdo |
|---|---|
| `bootstrap` | `ApplicationLifecycle` (pasta de dados + bloqueio + contexto Spring), `DocGenBootstrap`. |
| `platform` | Resolução da pasta de dados por SO, criação segura da pasta, `SingleInstanceLock`. |
| `tasks` | `BackgroundTaskExecutor` (threads virtuais), `ThreadGuard` (proíbe I/O na thread da UI). |
| `logging` | `SensitiveDataMasker` e conversores do Logback que aplicam a máscara a mensagens e exceções. |
| `persistence` | URL do H2 a partir da pasta de dados, backup antes de migração (`MigrationBackup`), varredura de entidades e repositórios. |
| `workspace` | `ProjectService`: criar, listar, abrir, renomear, configurar e remover projetos. |
| `files` | `RepositoryPathPolicy`: o que pode ser raiz de projeto (primeira regra do guardião de arquivos). |
| `settings` | `SettingsService` e o catálogo `Settings` (configurações globais e por projeto). |
| `operations` | `OperationService` e a máquina de estados `OperationState`. |
| `shared` | Relógio da aplicação (em microssegundos, a precisão do banco). |

## Persistência (ADR 0003)

- H2 embarcado em modo arquivo em `<pasta de dados>/database/docgen.mv.db`. Sem servidor e sem
  porta; só o Java abre o banco.
- O Flyway é o único que altera o esquema (`src/main/resources/db/migration`); o JPA só valida
  (`ddl-auto: validate`). Migração aplicada nunca é editada: muda-se com uma nova.
- Antes de uma migração pendente num banco existente, o banco é copiado com `BACKUP TO` para
  `<pasta de dados>/backups/docgen-<data UTC>-v<versão>.zip`. Ficam as 5 cópias mais novas. Se o
  backup falhar, a migração não roda e a aplicação não inicia.
- V1 cria `project`, `project_setting`, `app_setting` e `operation`. Remover um projeto apaga,
  em cascata, suas configurações e seu histórico de operações. O repositório no disco nunca é
  tocado.
- Ainda não há teste de migração a partir de um arquivo de banco de versão anterior: ele entra
  com a V2 (critério 2 da Fase 03). Hoje o `MigrationBackupTest` usa uma migração só de teste.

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

A lista é uma barreira contra escolhas perigosas, não a única: a exclusão de arquivos sensíveis
e os limites de leitura vêm com o inventário (EP-05, Fase 05).

## Configurações

Só chaves do catálogo `Settings` podem ser lidas ou gravadas. Um valor só é gravado quando o
usuário o muda; até lá vale o padrão.

| Chave | Escopo | Padrão | Valores aceitos |
|---|---|---|---|
| `ui.language` | aplicação | `pt-BR` | `pt-BR`, `en` |
| `files.respect-gitignore` | projeto | `true` | `true`, `false` |
| `files.exclude-patterns` | projeto | vazio | Um padrão por linha, até 4000 caracteres, sem caracteres de controle além da quebra de linha |

Por enquanto as configurações só são guardadas. Quem as usa (a interface e o inventário de
arquivos) chega nas Fases 05 e 06.

## Operações

Estados: `PENDING` → `RUNNING` → `SUCCEEDED` | `FAILED` | `CANCELLED`; de `PENDING` também se vai
direto a `FAILED` ou `CANCELLED`. Estados finais não mudam. Ao iniciar, a aplicação marca como
`FAILED` (código `INTERRUPTED`) toda operação deixada `PENDING` ou `RUNNING` pela execução
anterior; nenhuma é retomada sozinha.

Testes: `./mvnw -pl docgen-backend verify`. Incluem a verificação de que nenhuma porta TCP é
aberta (Linux) e de que um token `Bearer` não chega ao arquivo de log.

## Responsabilidades

- Projetos, configurações e histórico (H2 + Flyway — ADR 0003). Implementado na Fase 03.
- Guardião de arquivos: caminhos, `.gitignore`, exclusões, limites, segredos, escrita autorizada.
- Operações: fila, estados, cancelamento.
- Engine: início, handshake, health check, reinício e encerramento do processo Python (ADR 0004).
- Serviços de aplicação consumidos pelo `docgen-desktop`.

## Regras

- Não depende de JavaFX (garantido pelo `pom.xml` do módulo).
- Pacote base: `io.github.brunocorreiadev.docgen.backend` (D-12).

Referências: [arquitetura geral](../docs/arquitetura/arquitetura-geral.md), [padrões](../docs/desenvolvimento/padroes.md).
