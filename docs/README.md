# Documentação do DocGen

> Status: **em desenvolvimento, primeira versão (0.1) em preparação.** As fases 01 a 08 estão
> implementadas e mescladas na `main`. Antes da versão, falta o teste completo com o Ollama numa
> máquina limpa de cada sistema operacional. O andamento de cada fase está no
> [plano de implementação](planejamento/plano-de-implementacao.md).

## Usuário

| Documento | Conteúdo |
|---|---|
| [Primeiros passos](usuario/primeiros-passos.md) | **Comece por aqui.** Do download ao primeiro projeto, com os comandos de cada sistema. |
| [Instalação](usuario/instalacao.md) | Instaladores, conferência do download, pasta de dados, atualização e desinstalação. |
| [IA com o Ollama](usuario/configuracao-ollama.md) | O que precisa de um modelo, como escolher um e a primeira análise. |
| [Fluxo de trabalho](usuario/fluxo-de-trabalho.md) | O dia a dia: pedir um plano, aprovar, executar, revisar e retomar. |
| [Memória e Obsidian](usuario/memoria-e-obsidian.md) | Escrever e achar notas, o que os agentes propõem e como ligar um vault. |
| [Permissões e segurança](usuario/permissoes-e-seguranca.md) | O que o DocGen pode fazer, o que depende de você e como começar sem risco. |
| [Backup e recuperação](usuario/backup-e-recuperacao.md) | Cópias de segurança, tarefas interrompidas e um banco que não abre. |
| [Solução de problemas](usuario/solucao-de-problemas.md) | O diagnóstico com `docgen doctor` e o que fazer com cada mensagem. |
| [Limitações conhecidas](usuario/limitacoes-conhecidas.md) | O que ainda não funciona, ou funciona com ressalvas. |
| [Notas da versão 0.1.0](releases/0.1.0.pt-BR.md) ([em inglês](releases/0.1.0.md)) | O que ela faz, os requisitos, os limites e como dar retorno. |
| [Changelog](../CHANGELOG.md) | O que muda em cada versão. |
| [Rodar a partir do código](usuario/rodar-hoje.md) | Para quem quer rodar o código, e o que acontece com os dados na primeira execução. |
| [Linha de comando](cli/README.md) | Comandos `docgen` disponíveis, saída JSON, códigos de saída, cancelamento, instalação no `PATH` e tempo de partida. |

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
| [Modelo de ameaças](arquitetura/modelo-de-ameacas.md) | Ativos, fronteiras de confiança, ameaças STRIDE com controle e teste. |
| [Decisões pendentes](arquitetura/decisoes-pendentes.md) | Registro único das decisões D-01 a D-43: abertas (com recomendação) e decididas. |

## Transformação CLI-first (aprovada em 2026-12-19)

Auditoria e plano para levar o DocGen de aplicativo desktop JavaFX a plataforma CLI-first com
API local, agentes e memória. As decisões viraram os ADRs 0011 a 0016. As fases B0 a B7 estão
prontas; o estado de cada uma está no roadmap do backend.

| Documento | Conteúdo |
|---|---|
| [Arquitetura de destino](architecture/target-architecture.md) | Processos, módulos, fluxo e máquina de estados, agentes, memória, conhecimento, API, segurança e distribuição. |
| [Decisões da transformação CLI-first](architecture/architecture-decisions.md) | D-28 a D-50, cada uma com contexto, opções, recomendação e impacto. |
| [Roadmap do backend](implementation/backend-roadmap.md) | Fases B0 a B10, tarefas, critérios de aceitação e mapa dos comandos. |
| [Plano da avaliação com modelos reais](implementation/b8-evaluation-plan.md) | Fase B8: o que medir, com que casos, regras e isolamento, e quando parar. |
| [Resultados da B8.1](implementation/b8-results.md) | O que já foi medido, como foi conferido e o que ainda falta. |
| [Análise da GUI Web para a B9](implementation/b9-web-gui-analysis.md) | O que falta no backend para o futuro `docgen ui`, com o que foi medido. Análise, sem decisão. |
| [Plano de migração](implementation/migration-plan.md) | Inventário do que se reaproveita, incompatibilidades, estratégia, dependências e riscos. |
| [Contrato da API local](api/openapi.yaml) | OpenAPI 3.1 da API `/api/v1` (rascunho), fonte da verdade entre backend e GUI Web. |
| [Convenções da API](api/api-conventions.md) | Versões, nomes, códigos HTTP, erros, paginação, limites e segurança. |
| [Integração com o Frontend](api/frontend-integration.md) | Sessão da GUI, proxy em desenvolvimento, eventos SSE, estados da tarefa e aviso de mudanças. |
| [Changelog do contrato](api/CHANGELOG.md) | Histórico de versões do contrato da API local. |

## Decisões arquiteturais (ADRs)

| ADR | Título |
|---|---|
| [0001](adr/0001-arquitetura-java-e-python.md) | Arquitetura tecnológica Java e Python |
| [0002](adr/0002-desktop-javafx-com-spring-boot.md) | Aplicação desktop JavaFX com Spring Boot |
| [0003](adr/0003-persistencia-local-h2-flyway.md) | Persistência local com H2 e Flyway |
| [0004](adr/0004-python-como-servico-fastapi.md) | Python como serviço FastAPI independente |
| [0005](adr/0005-local-first-e-integracao-ollama.md) | Estratégia local-first e integração com Ollama |
| [0006](adr/0006-versoes-da-fundacao-java.md) | Versões da fundação Java |
| [0007](adr/0007-versoes-da-engine-python.md) | Versões da engine Python |
| [0008](adr/0008-criptografia-em-repouso.md) | Criptografia dos dados em repouso |
| [0009](adr/0009-cofre-de-chaves-macos-linux.md) | Chave do banco no cofre do sistema no macOS e no Linux |
| [0010](adr/0010-arquivo-substituido-como-versao.md) | Arquivo substituído guardado como versão do documento |
| [0011](adr/0011-plataforma-cli-first-com-gui-web.md) | Plataforma CLI-first com GUI Web complementar (substitui 0002) |
| [0012](adr/0012-api-rest-local.md) | API REST local com Spring Web MVC |
| [0013](adr/0013-modelo-de-processo-cli-e-servidor.md) | Modelo de processo da CLI e do servidor |
| [0014](adr/0014-agent-engine-no-java.md) | Agent Engine: laço no Java e escrita por conjuntos de alterações |
| [0015](adr/0015-execucao-de-comandos-permitidos.md) | Execução de comandos declarados pelo usuário |
| [0016](adr/0016-memory-engine-markdown-e-bm25.md) | Memory Engine com Markdown, H2 e busca BM25 |

Índice e ciclo de vida: [adr/README.md](adr/README.md).

## Desenvolvimento

| Documento | Conteúdo |
|---|---|
| [Padrões de desenvolvimento](desenvolvimento/padroes.md) | Branches, commits, PRs, padrões Java/Python, ferramentas de qualidade, dependências, versionamento. |
| [Como publicar uma release](desenvolvimento/release.md) | Passo a passo de uma versão: preparação, candidata, teste de ponta a ponta, publicação e o que fazer se algo falhar. |
| [Spike de empacotamento desktop](desenvolvimento/spike-empacotamento-desktop.md) | Resultado do `jlink`/`jpackage` nos três SOs (EP01-T08), problemas encontrados e pendências. |
| [Spike do Ollama](desenvolvimento/spike-ollama.md) | API do Ollama verificada para a Fase 05: rotas, saída estruturada, cancelamento e ausência de catálogo. |
| [Roteiro de usabilidade](desenvolvimento/roteiro-usabilidade.md) | Roteiro de validação pré-release (5–8 devs) e coleta voluntária do relatório anônimo. |
| [Contrato engine-api v1](../contracts/engine-api/v1/) | OpenAPI, handshake e exemplos da comunicação Java–Python. |

## Planejamento

| Documento | Conteúdo |
|---|---|
| [Plano de implementação](planejamento/plano-de-implementacao.md) | Fases 01–08, critérios de aceitação, plano detalhado da Fase 01. |
| [Backlog inicial](planejamento/backlog.md) | Épicos, tarefas e critérios de aceitação. |
| [Matriz de riscos](planejamento/matriz-de-riscos.md) | Riscos técnicos e de segurança com mitigação. |
