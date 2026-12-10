# Documentação do DocGen

> Status: **Fase 01 — planejamento.** Todos os documentos abaixo estão em estado **Proposto**
> e aguardam aprovação do autor. Nenhum código do produto foi implementado.

## Produto

| Documento | Conteúdo |
|---|---|
| [Visão e escopo](produto/visao-e-escopo.md) | Problema, proposta, público, princípios, escopo por módulo, fora do escopo, critérios de sucesso do MVP. |

## Arquitetura

| Documento | Conteúdo |
|---|---|
| [Arquitetura geral](arquitetura/arquitetura-geral.md) | Processos, responsabilidades, Java, persistência, engine, comunicação, IA, segurança, testes, distribuição. |
| [Diagrama de componentes](arquitetura/diagrama-componentes.md) | Contexto, componentes internos e dependências. |
| [Comunicação Java–Python](arquitetura/diagrama-comunicacao-java-python.md) | Handshake, streaming, cancelamento, escrita autorizada, falha e encerramento. |
| [Estrutura do repositório](arquitetura/estrutura-repositorio.md) | Árvore proposta e justificativas. |
| [Decisões pendentes](arquitetura/decisoes-pendentes.md) | Registro único das decisões D-01 a D-24: abertas (com recomendação) e decididas. |

## Decisões arquiteturais (ADRs)

| ADR | Título |
|---|---|
| [0001](adr/0001-arquitetura-java-e-python.md) | Arquitetura tecnológica Java e Python |
| [0002](adr/0002-desktop-javafx-com-spring-boot.md) | Aplicação desktop JavaFX com Spring Boot |
| [0003](adr/0003-persistencia-local-h2-flyway.md) | Persistência local com H2 e Flyway |
| [0004](adr/0004-python-como-servico-fastapi.md) | Python como serviço FastAPI independente |
| [0005](adr/0005-local-first-e-integracao-ollama.md) | Estratégia local-first e integração com Ollama |

Índice e ciclo de vida: [adr/README.md](adr/README.md).

## Planejamento

| Documento | Conteúdo |
|---|---|
| [Plano de implementação](planejamento/plano-de-implementacao.md) | Fases 01–08, critérios de aceitação, plano detalhado da Fase 01. |
| [Backlog inicial](planejamento/backlog.md) | Épicos, tarefas e critérios de aceitação. |
| [Matriz de riscos](planejamento/matriz-de-riscos.md) | Riscos técnicos e de segurança com mitigação. |
