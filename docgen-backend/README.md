# docgen-backend

Infraestrutura Java do DocGen: regras de negócio, persistência, operações, guardião de arquivos
e gerenciamento da engine Python. Roda na mesma JVM da interface, sem servidor web (D-01).

**Status:** Fase 02 em andamento. Existem a pasta de dados por SO, o bloqueio de instância única,
a inicialização do Spring sem servidor web, o log com rotação e mascaramento de segredos e o
executor de tarefas de fundo. Persistência vem na Fase 03 (EP-02).

## Organização

| Pacote | Conteúdo |
|---|---|
| `bootstrap` | `ApplicationLifecycle` (pasta de dados + bloqueio + contexto Spring), `DocGenBootstrap`. |
| `platform` | Resolução da pasta de dados por SO, criação segura da pasta, `SingleInstanceLock`. |
| `tasks` | `BackgroundTaskExecutor` (threads virtuais), `ThreadGuard` (proíbe I/O na thread da UI). |
| `logging` | `SensitiveDataMasker` e conversores do Logback que aplicam a máscara a mensagens e exceções. |

Testes: `./mvnw -pl docgen-backend verify`. Incluem a verificação de que nenhuma porta TCP é
aberta (Linux) e de que um token `Bearer` não chega ao arquivo de log.

## Responsabilidades

- Projetos, configurações e histórico (H2 + Flyway — ADR 0003).
- Guardião de arquivos: caminhos, `.gitignore`, exclusões, limites, segredos, escrita autorizada.
- Operações: fila, estados, cancelamento.
- Engine: início, handshake, health check, reinício e encerramento do processo Python (ADR 0004).
- Serviços de aplicação consumidos pelo `docgen-desktop`.

## Regras

- Não depende de JavaFX (garantido pelo `pom.xml` do módulo).
- Pacote base: `io.github.brunocorreiadev.docgen.backend` (D-12).

Referências: [arquitetura geral](../docs/arquitetura/arquitetura-geral.md), [padrões](../docs/desenvolvimento/padroes.md).
