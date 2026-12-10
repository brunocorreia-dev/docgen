# DocGen — Backlog Inicial

| Campo | Valor |
|---|---|
| Status | **Proposto** — aguardando aprovação do autor |
| Relacionados | [Plano de implementação](plano-de-implementacao.md), [Decisões pendentes](../arquitetura/decisoes-pendentes.md), [Matriz de riscos](matriz-de-riscos.md) |

## Como ler

- **Épico (EP)** agrupa tarefas de um mesmo objetivo; **tarefa (T)** é uma unidade entregável em
  um PR pequeno.
- **Fase** indica onde a tarefa entra no [plano](plano-de-implementacao.md).
- **Escopo**: `MVP` ou `Pós-MVP` conforme a proposta de [D-03](../arquitetura/decisoes-pendentes.md#d-03).
- Épicos das fases iniciais estão detalhados; épicos posteriores estão em nível de tarefa macro e
  serão refinados no início da sua fase — detalhá-los agora seria inventar requisitos.
- Toda tarefa segue a Definição de Pronto do plano (testes, segurança, documentação, PR).
- Tarefas marcadas **[D-04]** foram incluídas pela decisão D-04 (2026-12-10) e são obrigatórias.
- As tarefas da Fase 01 estão no [plano detalhado](plano-de-implementacao.md#3-fase-01--arquitetura-e-documentação-plano-detalhado) (F01-T01 a F01-T10) e não são repetidas aqui.

## Visão dos épicos

| Épico | Nome | Fase | Escopo |
|---|---|---|---|
| EP-01 | Fundação Java | F02 | MVP |
| EP-02 | Persistência e projetos | F03 | MVP |
| EP-03 | Engine Python e comunicação | F04 | MVP |
| EP-04 | Provedores de IA e gerenciamento de modelos | F05 | MVP |
| EP-05 | Guardião de arquivos e contexto | F03/F05 | MVP |
| EP-06 | Análise de código | F05 | MVP |
| EP-07 | Documentação | F05/F06 | MVP |
| EP-08 | Chat | F05/F06 | MVP (sem ferramentas) |
| EP-09 | Interface e workspace | F06 | MVP |
| EP-10 | Qualidade e CI | F02→F08 | MVP |
| EP-11 | Auditoria de segurança | F07 | MVP |
| EP-12 | Distribuição | F02/F04 (spikes), F08 | MVP |
| EP-13 | Engenharia de requisitos | — | Pós-MVP (v0.2) |
| EP-14 | Planejamento arquitetural e ADRs | — | Pós-MVP (v0.3) |
| EP-15 | Chat com ferramentas e anexos | — | Pós-MVP |

---

## EP-01 — Fundação Java (F02)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP01-T01 | POM pai, módulos `docgen-backend` e `docgen-desktop`, Maven Wrapper, versões fixadas (D-11, D-12) | `./mvnw verify` passa; backend sem dependência JavaFX (verificado por `dependency:tree` em teste ou revisão); versões registradas em ADR. |
| EP01-T02 | Inicialização do Spring Boot sem servidor web (D-01) | Teste de contexto Spring sobe; teste confirma ausência de porta aberta; sem dependências de Spring Web/Security no `dependency:tree`. |
| EP01-T03 | Launcher JavaFX integrado ao ciclo de vida Spring (ADR 0002) | App abre janela; `stop()` fecha o contexto; teste de ciclo de vida sem UI dos componentes de integração. |
| EP01-T04 | Pasta de dados por SO + bloqueio de instância única | Testes para resolução de caminho por SO (parametrizados); segunda instância recusada com mensagem. |
| EP01-T05 | Logging com rotação e filtro de dados sensíveis | Teste: padrão de token (`Bearer ...`) não aparece no arquivo de log. |
| EP01-T06 | Shell da UI: janela principal, navegação esqueleto, i18n pt-BR/en, CSS base | Troca de idioma por configuração; textos vindos de `ResourceBundle` (nenhum texto fixo na view). |
| EP01-T07 | Executor de tarefas de fundo e utilitário de retorno à thread JavaFX | Teste do executor; verificação de que a thread JavaFX não executa I/O no modo de desenvolvimento. |
| EP01-T08 | [D-04] Spike `jpackage` + `jlink` (D-10) nos três SOs | Instalador gerado no CI para os três SOs; app abre; relatório do spike em `docs/`. |

## EP-02 — Persistência e projetos (F03)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP02-T01 | H2 em arquivo + Flyway + `ddl-auto=validate` | Banco criado do zero no primeiro uso; teste com banco em diretório temporário. |
| EP02-T02 | Backup automático antes de migração pendente | Teste: migração pendente gera backup; retenção limitada respeitada. |
| EP02-T03 | Migração V1: `project`, `project_setting`, `app_setting`, `operation` | Esquema validado pelo JPA; testes de repositório. |
| EP02-T04 | Serviço de projetos: criar, listar, abrir, renomear, configurar, remover | Testes de serviço; remover não toca o disco do repositório (teste com diretório monitorado). |
| EP02-T05 | Validação do caminho do repositório (política básica do guardião) | Testes: `..`, symlink, inexistente, sem permissão, raiz de sistema; caminho armazenado normalizado. |
| EP02-T06 | Configurações globais e por projeto | Valores padrão documentados; teste de leitura/escrita. |
| EP02-T07 | Modelo de operação: estados e transições | Teste de máquina de estados: transições inválidas rejeitadas; operações `RUNNING` viram `FAILED` ao reiniciar a aplicação. |

## EP-03 — Engine Python e comunicação (F04)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP03-T01 | Projeto `docgen-ai` (D-08), layout `src/`, Pytest, lockfile | `pytest` roda no CI nos três SOs. |
| EP03-T02 | Modelos Pydantic do contrato v1 + testes com `contracts/.../examples` | Todos os exemplos validam; teste de divergência entre OpenAPI gerado e contrato. |
| EP03-T03 | Runtime: leitura do token no stdin, bind em `127.0.0.1:0`, linha de handshake no stdout | Teste: handshake com porta real; token nunca aparece em log. |
| EP03-T04 | Segurança da API: token (comparação em tempo constante), validação de `Host`, sem CORS | Testes: sem token, token inválido, `Host` inválido. |
| EP03-T05 | Rotas health, shutdown, cancelamento; registro de operações em memória | Testes unitários e de integração. |
| EP03-T06 | Vigia de EOF no stdin (morte do processo pai) | Teste: fechar stdin encerra o processo dentro do prazo. |
| EP03-T07 | Java: gerenciador do processo (início, handshake com prazo, health, reinício com backoff, encerramento) | Testes de ciclo de vida com engine real: sucesso, contrato incompatível, handshake expirado, queda + reinício, encerramento sem órfão. |
| EP03-T08 | Java: cliente HTTP (JDK), timeouts, leitura NDJSON, mapeamento de erros | Testes com servidor falso (`com.sun.net.httpserver`): timeouts, stream interrompido, erro estruturado. |
| EP03-T09 | Java: testes de contrato com os exemplos | Todos os exemplos desserializam e reserializam sem perda. |
| EP03-T10 | [D-04] Esqueleto ponta a ponta com rota de eco e `FakeProvider` | Ação na UI → operação persistida → engine → resultado na UI. |
| EP03-T11 | [D-04] Spike de empacotamento da engine (D-09) | Engine empacotada iniciada pelo app instalado nos três SOs; métricas de tamanho e tempo de início registradas. |

## EP-04 — Provedores de IA e gerenciamento de modelos (F05)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP04-T01 | Spike Ollama: fixar versão mínima; validar rotas, saída estruturada, cancelamento de download, existência de API de catálogo | Relatório em `docs/` com o que foi verificado e como. |
| EP04-T02 | Interface `ModelProvider` + `FakeProvider` programável | Testes cobrindo respostas válidas, inválidas, lentas e erros. |
| EP04-T03 | `OllamaProvider`: status/versão, instalados, detalhes | Testes com servidor HTTP simulado; teste opcional com Ollama real (marcado). |
| EP04-T04 | Download com progresso e cancelamento (se suportado), iniciado só por ação do usuário | Teste de serviço exige confirmação; progresso transmitido; endereço restrito a loopback (D-23). |
| EP04-T05 | Remoção de modelo com confirmação | Teste de serviço. |
| EP04-T06 | Teste de inferência com medição (tempo, tokens/s) | Valores exibidos vêm da medição; nenhum valor estimado sem rótulo. |
| EP04-T07 | Detecção de hardware no Java (D-15) | CPU, RAM, disco, GPU; VRAM "desconhecida" quando não detectável. |
| EP04-T08 | Saída estruturada: esquema + validação + novas tentativas limitadas | Testes com `FakeProvider` retornando JSON inválido. |
| EP04-T09 | Pós-MVP: catálogo curado e recomendações (D-16) | Cada recomendação mostra dados e fonte usados. |

## EP-05 — Guardião de arquivos e contexto (F03 básico, F05 completo)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP05-T01 | Inventário sem seguir symlinks, com limites de quantidade e profundidade | Testes com árvore sintética, symlink em loop, symlink para fora da raiz. |
| EP05-T02 | `.gitignore` (D-14) + regras próprias de exclusão por projeto | Testes com casos de borda de padrões de ignore. |
| EP05-T03 | Exclusão de arquivos sensíveis por nome/extensão (lista padrão documentada) | Testes: `.env`, chaves privadas, certificados, arquivos de credenciais comuns. |
| EP05-T04 | Redação de segredos por padrão de conteúdo | Testes com segredos plantados; documentação de que é melhor esforço. |
| EP05-T05 | Limites por arquivo e totais; detecção de binários | Arquivos acima do limite excluídos com motivo; binários excluídos. |
| EP05-T06 | Pacote de contexto + relatório incluídos/excluídos com motivo | Relatório exibível e persistido junto à operação. |
| EP05-T07 | Escrita autorizada: raiz permitida, sem symlink no caminho, hash esperado, backup, escrita atômica | Testes: conflito de hash, destino fora da raiz, projeto sem permissão de escrita, symlink no caminho. |

## EP-06 — Análise de código (F05)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP06-T01 | Analisador de linguagens (estatística por arquivo/linhas) | Testes com repositórios-fixture. |
| EP06-T02 | Analisador de manifestos e dependências (Maven, npm, Python inicialmente) | Testes com manifestos reais de exemplo, incluindo malformados. |
| EP06-T03 | Detecção de tecnologias a partir de manifestos e estrutura | Cada tecnologia detectada aponta a evidência (arquivo). |
| EP06-T04 | Pipeline de relatório técnico (fatos + narrativa da IA, separados) | Relatório distingue fatos extraídos de interpretação do modelo; teste com `FakeProvider`. |
| EP06-T05 | Estratégia map-reduce para repositórios maiores que o contexto | Teste: contexto acima do limite é dividido e agregado sem perder a lista de arquivos analisados. |

## EP-07 — Documentação (F05/F06)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP07-T01 | Modelo de documento e versões (banco + pasta de dados — D-19) | Migração; teste de criação de versões com hash. |
| EP07-T02 | Pipeline de geração de README.md | Saída validada; versão do prompt registrada; teste com `FakeProvider`. |
| EP07-T03 | Pipeline de geração de ARCHITECTURE.md | Idem. |
| EP07-T04 | Edição manual cria nova versão | Teste de serviço. |
| EP07-T05 | Regeneração preserva versões anteriores | Teste. |
| EP07-T06 | Diferença + aplicação autorizada no repositório (usa EP05-T07) | Nenhuma escrita sem confirmação; conflito detectado se o arquivo mudou. |
| EP07-T07 | Exportação para diretório escolhido | Mesmas regras de escrita autorizada. |
| EP07-T08 | Pós-MVP: REQUIREMENTS.md, API.md, DEVELOPMENT.md, ADRs | A refinar. |

## EP-08 — Chat (F05/F06)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP08-T01 | Modelo de conversas e mensagens (Java) | Migração; testes. |
| EP08-T02 | Pipeline de chat sem estado na engine (histórico enviado pelo Java) | Teste: engine não guarda conversa entre requisições. |
| EP08-T03 | Contexto de projeto no chat (via pacote de contexto) | Usuário vê quais arquivos estão no contexto. |
| EP08-T04 | Streaming e cancelamento | Testes de cancelamento no meio do stream. |
| EP08-T05 | Seleção de modelo por conversa | Modelo registrado em cada resposta. |

## EP-09 — Interface e workspace (F06)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP09-T01 | Tela de projetos (criar, abrir, configurar, remover) | Fluxo verificado; remover pede confirmação e explica que não apaga arquivos. |
| EP09-T02 | Visualização da estrutura de diretórios (com marcação de excluídos) | Árvore usa o inventário do guardião. |
| EP09-T03 | Tela de análise com relatório de contexto e resultado | Mostra incluídos/excluídos e motivo. |
| EP09-T04 | Visualizador seguro de Markdown/diagramas (spike D-13) | Documento com imagem remota não gera requisição de rede (teste). |
| EP09-T05 | Editor de documentos, versões e diferença | Fluxo verificado. |
| EP09-T06 | Tela de chat | Streaming, cancelamento, seleção de modelo. |
| EP09-T07 | Tela de IA: status do Ollama (D-17), modelos, hardware, downloads | Ollama ausente → instruções + "verificar novamente". |
| EP09-T08 | Histórico de operações e indicadores de processamento | Estados refletidos em tempo real; cancelar disponível. |
| EP09-T09 | Estado "engine indisponível" | Funcionalidades sem IA continuam habilitadas. |

## EP-10 — Qualidade e CI (contínuo)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP10-T01 | CI Java (F02) e Python (F04) em matriz de três SOs | PR não pode ser mesclado com CI vermelho (proteção de branch). |
| EP10-T02 | Ferramentas de qualidade (D-20) | Configuradas e executadas no CI. |
| EP10-T03 | Teste de "sem tráfego de saída" (F05) | Falha se houver conexão fora de loopback durante fluxos com `FakeProvider`. |
| EP10-T04 | Testes ponta a ponta pela camada de serviços (F06) | Fluxos: criar projeto → analisar → gerar README → aplicar com confirmação. |
| EP10-T05 | Varredura de dependências vulneráveis (F07) | Executada no CI; política de correção documentada. |

## EP-11 — Auditoria de segurança (F07)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP11-T01 | Revisão do modelo de ameaças contra a implementação | Cada ameaça mapeada para controle e teste. |
| EP11-T02 | Repositórios adversariais de teste (prompt injection, symlinks, arquivos gigantes, nomes patológicos, segredos) | Suíte automatizada passando. |
| EP11-T03 | Revisão de logs e mensagens de erro | Nenhum token, segredo ou conteúdo integral de arquivo. |

## EP-12 — Distribuição (spikes em F02/F04, entrega em F08)

| ID | Tarefa | Critérios de aceitação |
|---|---|---|
| EP12-T01 | Pipeline de instaladores por SO no CI | Artefatos gerados por tag. |
| EP12-T02 | Inclusão da engine empacotada | App instalado inicia a engine sem Python no sistema. |
| EP12-T03 | Fluxo de primeira execução (Ollama, modelo, consentimento) | Verificado em ambiente limpo. |
| EP12-T04 | Testes em ambientes limpos (VMs) | Roteiro documentado e executado nos três SOs. |
| EP12-T05 | Documentação de instalação, checksums, decisão de assinatura (D-22) | Publicada junto ao release. |

## EP-13 a EP-15 — Pós-MVP (a refinar)

| Épico | Tarefas macro |
|---|---|
| EP-13 Requisitos | Cadastro e categorias; análise de inconsistências e lacunas; sugestões com aprovação; REQUIREMENTS.md. |
| EP-14 Arquitetura | Levantamento de necessidades; proposta de componentes com justificativas; diagramas Mermaid; ADRs com aprovação/edição. |
| EP-15 Chat avançado | Anexos (extração na engine, bytes enviados pelo Java); ferramentas do DocGen propostas pela engine e executadas pelo Java com lista permitida e confirmação. |
