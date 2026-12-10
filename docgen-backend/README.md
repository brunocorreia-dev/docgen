# docgen-backend

Infraestrutura Java do DocGen: regras de negócio, persistência, operações, guardião de arquivos
e gerenciamento da engine Python. Roda na mesma JVM da interface, sem servidor web (D-01).

**Status:** vazio. A implementação começa na Fase 02 (EP-01) e na Fase 03 (EP-02).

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
