# Architecture Decision Records (ADRs)

Registro das decisões arquiteturais do DocGen, no formato de Michael Nygard adaptado.

## Ciclo de vida

| Status | Significado |
|---|---|
| **Proposto** | Redigido, aguardando aprovação do autor. Não deve ser tratado como decisão tomada. |
| **Aceito** | Aprovado pelo autor; a implementação deve segui-lo. |
| **Substituído por NNNN** | Mantido para histórico; a decisão vigente está no ADR indicado. |
| **Rejeitado** | Avaliado e descartado; mantido para registrar o motivo. |

Regras:

- ADRs aceitos não são reescritos; mudanças de decisão geram um novo ADR que substitui o anterior.
- Sub-decisões ainda abertas ficam em [decisoes-pendentes.md](../arquitetura/decisoes-pendentes.md)
  e são citadas pelo ID (D-xx).
- Novos ADRs usam o [modelo](template.md) e o próximo número livre.

## Índice

| ADR | Título | Status |
|---|---|---|
| [0001](0001-arquitetura-java-e-python.md) | Arquitetura tecnológica Java e Python | Aceito (2026-12-10) |
| [0002](0002-desktop-javafx-com-spring-boot.md) | Aplicação desktop JavaFX com Spring Boot | Substituído por 0011 (2026-12-19) |
| [0003](0003-persistencia-local-h2-flyway.md) | Persistência local com H2 e Flyway | Aceito (2026-12-10) |
| [0004](0004-python-como-servico-fastapi.md) | Python como serviço FastAPI independente | Aceito (2026-12-10) |
| [0005](0005-local-first-e-integracao-ollama.md) | Estratégia local-first e integração com Ollama | Aceito (2026-12-10) |
| [0006](0006-versoes-da-fundacao-java.md) | Versões fixadas da fundação Java (Fase 02) | Aceito |
| [0007](0007-versoes-da-engine-python.md) | Versões fixadas da engine Python (Fase 04) | Proposto |
| [0008](0008-criptografia-em-repouso.md) | Criptografia dos dados em repouso | Proposto |
| [0009](0009-cofre-de-chaves-macos-linux.md) | Chave do banco no cofre do sistema no macOS e no Linux | Aceito (2026-12-17) |
| [0010](0010-arquivo-substituido-como-versao.md) | Arquivo substituído guardado como versão do documento | Aceito (2026-12-17) |
| [0011](0011-plataforma-cli-first-com-gui-web.md) | Plataforma CLI-first com GUI Web complementar | Aceito (2026-12-19) |
| [0012](0012-api-rest-local.md) | API REST local com Spring Web MVC | Aceito (2026-12-19) |
| [0013](0013-modelo-de-processo-cli-e-servidor.md) | Modelo de processo da CLI e do servidor | Aceito (2026-12-19) |
| [0014](0014-agent-engine-no-java.md) | Agent Engine: laço no Java e escrita por conjuntos de alterações | Aceito (2026-12-19) |
| [0015](0015-execucao-de-comandos-permitidos.md) | Execução de comandos declarados pelo usuário | Aceito (2026-12-19) |
| [0016](0016-memory-engine-markdown-e-bm25.md) | Memory Engine com Markdown, H2 e busca BM25 | Aceito (2026-12-19) |
