# DocGen — Visão e Escopo

| Campo | Valor |
|---|---|
| Documento | Visão e escopo do produto |
| Versão | 0.1 (rascunho para aprovação) |
| Autor | Bruno Correia |
| Status | **Proposto** — aguardando aprovação do autor |
| Relacionados | [Arquitetura geral](../arquitetura/arquitetura-geral.md), [Decisões pendentes](../arquitetura/decisoes-pendentes.md), [Plano de implementação](../planejamento/plano-de-implementacao.md), [Arquitetura de destino CLI-first](../architecture/target-architecture.md) |
| Revisão | 2026-12-19 — transformação CLI-first ([ADR 0011](../adr/0011-plataforma-cli-first-com-gui-web.md)): proposta, fora do escopo, restrições e glossário atualizados |

---

## 1. Problema

Entender, documentar e planejar a evolução de um projeto de software consome tempo e
costuma ficar para depois. As ferramentas de IA que ajudam nisso, em geral:

- enviam código, documentos e conversas para serviços externos;
- dependem de assinaturas pagas;
- produzem resultados sem deixar claro **o que** foi analisado;
- escrevem arquivos ou executam comandos sem controle explícito do usuário.

## 2. Proposta

O **DocGen** é um ambiente local de engenharia de software, **CLI-first** e com uma GUI Web
complementar, que usa **modelos de IA executados localmente** para analisar repositórios, organizar requisitos,
apoiar o planejamento arquitetural e gerar documentação técnica — sem enviar dados
do usuário para fora da máquina.

O DocGen não é um gerador de README. É um ambiente único em que análise de código,
requisitos, decisões arquiteturais, documentação e conversa com IA compartilham o
mesmo contexto de projeto.

## 3. Público-alvo

| Perfil | Necessidade principal |
|---|---|
| Desenvolvedor individual / estudante | Documentar projetos próprios e entender código de terceiros. |
| Mantenedor de projeto open source | Manter README, arquitetura e ADRs coerentes com o código. |
| Pequenas equipes com restrição de privacidade | Usar IA sem que código saia da máquina. |

Fora do público inicial: organizações que exigem colaboração multiusuário,
servidores compartilhados ou integração com plataformas corporativas.

## 4. Princípios do produto

Os dez princípios do documento mestre são requisitos, não aspirações. Cada um tem uma
consequência verificável:

| # | Princípio | Consequência verificável |
|---|---|---|
| P1 | Local-first | Todo processamento roda na máquina do usuário. |
| P2 | Privacidade | Nenhum projeto, documento ou conversa é transmitido para fora. A única saída de rede prevista é o download de modelos solicitado pelo usuário. |
| P3 | Gratuito | Nenhuma funcionalidade depende de assinatura ou serviço pago. |
| P4 | Código aberto | Licença definida **antes** da publicação (ver [D-02](../arquitetura/decisoes-pendentes.md#d-02)). |
| P5 | Segurança por padrão | Controles implementados em código (validação de caminhos, limites, permissões), nunca só em instruções ao modelo. |
| P6 | Transparência | O usuário vê quais arquivos foram enviados ao modelo, qual modelo foi usado e com quais parâmetros. |
| P7 | Revisão humana | Todo resultado de IA nasce como **rascunho**; nada é gravado no repositório sem aprovação explícita. |
| P8 | Modularidade | Cada módulo tem responsabilidade única e documentada. |
| P9 | Extensibilidade | Novos provedores de modelo e novos pipelines entram sem reescrever a engine. |
| P10 | Simplicidade operacional | O usuário final instala um aplicativo; não instala Java, Python nem configura ambiente. |

## 5. Escopo funcional

O produto é organizado em sete módulos funcionais. A tabela indica a **proposta** de
corte entre MVP (v0.1) e versões seguintes — esse corte é a decisão pendente
[D-03](../arquitetura/decisoes-pendentes.md#d-03) e só vale após aprovação.

| Módulo | Descrição | Proposta MVP (v0.1) | Proposta pós-MVP |
|---|---|---|---|
| M1 — Workspace | Criar, abrir, configurar e remover projetos; selecionar repositório local; ver estrutura de diretórios; histórico. | Completo | — |
| M2 — Análise de código | Inventário de arquivos, linguagens, tecnologias, dependências, componentes, possíveis problemas, relatório técnico. | Inventário, linguagens, tecnologias e dependências (determinísticos) + relatório narrativo por IA | Identificação de componentes e problemas com maior profundidade |
| M3 — Engenharia de requisitos | Cadastro, categorização, análise de inconsistências e lacunas, sugestões, REQUIREMENTS.md. | — | Completo (v0.2) |
| M4 — Planejamento arquitetural | Necessidades, componentes, responsabilidades, tecnologias justificadas, diagramas, ADRs. | — | Completo (v0.3) |
| M5 — Documentação | Gerar, visualizar, editar, revisar, regenerar, versionar e exportar documentos. | README.md e ARCHITECTURE.md, com versionamento e escrita autorizada | REQUIREMENTS.md, API.md, DEVELOPMENT.md, ADRs |
| M6 — Chat com IA | Conversas com contexto de projeto, anexos, streaming, cancelamento. | Chat com contexto do projeto, streaming e cancelamento, sem ferramentas | Anexos; uso de ferramentas do DocGen com permissão explícita |
| M7 — Gerenciamento de IA | Status do Ollama, modelos instalados, catálogo, hardware, recomendações, download, remoção, teste de inferência. | Status, modelos instalados, hardware, download com consentimento, remoção, teste | Recomendações baseadas no catálogo curado |

### 5.1. Princípio de análise: determinístico primeiro, IA depois

Modelos locais têm contexto limitado e qualidade variável. Para que a análise seja
confiável, o DocGen extrai primeiro **fatos determinísticos** (árvore de arquivos,
extensões, manifestos como `pom.xml`, `package.json`, `pyproject.toml`) sem IA.
A IA recebe esses fatos e trechos selecionados para produzir a **narrativa**, e o
relatório final distingue o que é fato extraído do que é interpretação do modelo.

## 6. Fora do escopo (v1)

- Provedores remotos de LLM (OpenAI, Anthropic, Gemini etc.).
- Execução de comandos sugeridos pela IA. O DocGen só roda comandos **declarados pelo usuário** em
  cada projeto, chamados pelo nome, sem shell e com aprovação
  ([ADR 0015](../adr/0015-execucao-de-comandos-permitidos.md)). Ele não é um sandbox: um comando
  declarado roda com os privilégios do usuário, como no terminal.
- Electron. A GUI Web existe, mas é complementar à CLI e consome a API local
  ([ADR 0011](../adr/0011-plataforma-cli-first-com-gui-web.md)).
- Colaboração multiusuário, sincronização em nuvem, contas de usuário.
- Integração com GitHub/GitLab (issues, PRs) — o DocGen trabalha sobre diretórios locais.
- Distribuição de modelos dentro do instalador.
- Ollama acessado fora da interface de loopback (ver [D-23](../arquitetura/decisoes-pendentes.md#d-23)).

## 7. Restrições

| Tipo | Restrição |
|---|---|
| Tecnológica | Java 21, Spring Boot, Picocli (CLI), Spring Web MVC (API local, só no modo servidor), H2 + Flyway, Maven, JUnit 5; Python 3.12+, FastAPI, Pydantic, Pytest; Ollama. JavaFX só no desktop legado, até a remoção. |
| Rede | Serviços internos apenas em `127.0.0.1`. Saída para a internet apenas no download de modelos autorizado pelo usuário. |
| Plataformas | Linux, Windows e macOS como alvo de distribuição. |
| Recursos | Projeto mantido por um autor; CI em infraestrutura gratuita (repositório público). |
| Hardware do usuário | Desempenho depende de CPU/RAM/GPU locais; o produto não pode prometer desempenho que não consiga medir. |

## 8. Critérios de sucesso do MVP (proposta)

1. Um usuário instala o DocGen em Linux, Windows ou macOS sem instalar Java ou Python.
2. Com o Ollama instalado e um modelo baixado pelo próprio DocGen, o usuário cria um projeto
   apontando para um repositório local e obtém, em uma sessão, um relatório de análise e um
   rascunho de README.md.
3. O usuário vê a lista exata de arquivos enviados ao modelo e os arquivos excluídos (e por quê).
4. Nenhum arquivo do repositório é criado ou alterado sem uma confirmação explícita com
   visualização da diferença.
5. Com a engine Python indisponível, o usuário ainda consegue abrir projetos, navegar na
   estrutura, ler e editar documentos já gerados.
6. Nenhuma conexão de rede de saída ocorre fora do download de modelos (verificável em teste).

## 9. Premissas

- O usuário tem permissão de leitura nos repositórios que seleciona.
- O Ollama será instalado pelo usuário com orientação do DocGen (proposta em [D-17](../arquitetura/decisoes-pendentes.md#d-17)).
- O projeto anterior do DocGen não está neste repositório; esta documentação não depende dele.

## 10. Glossário

| Termo | Significado |
|---|---|
| Backend (Core) | Módulo Java (`docgen-backend`) com regras de negócio, persistência e controle das operações. Não depende de nenhuma interface. |
| CLI | Módulo Java (`docgen-cli`): comando `docgen`, interface principal. |
| API local | Módulo Java (`docgen-api`): API REST `/api/v1` e eventos SSE, ativa só no modo servidor, consumida pela GUI Web e pela CLI em modo cliente. |
| Desktop | Módulo Java (`docgen-desktop`) com a interface JavaFX da v0.1. Congelado; removido quando a GUI Web cobrir os mesmos fluxos. |
| Tarefa | Pedido de engenharia acompanhado pela máquina de estados (planejamento, aprovação, execução, revisão), persistido e recuperável. |
| Engine | Serviço Python (`docgen-ai`) com FastAPI, responsável por IA, análise e geração. |
| Operação | Unidade de trabalho rastreada (ex.: "analisar projeto X"), com estado persistido pelo Java. |
| Pacote de contexto | Conjunto de arquivos e metadados filtrados pelo Java e enviados à engine para uma operação. |
| Rascunho | Resultado da IA ainda não aprovado pelo usuário. |
| Provedor | Implementação concreta de execução de modelos (inicialmente Ollama). |
