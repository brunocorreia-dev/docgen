# DocGen

🇧🇷 Português | [🇺🇸 English](README.md)

O DocGen é um aplicativo desktop que apoia o trabalho de engenharia de software com modelos de IA
que rodam **localmente**. Ele analisa repositórios locais, gera documentação técnica e responde a
perguntas sobre um projeto num chat, sem enviar código, documentos ou conversas a serviços
externos. Engenharia de requisitos (v0.2) e planejamento arquitetural (v0.3) são os próximos passos
do [roadmap](docs/produto/visao-e-escopo.md).

> **Status: em desenvolvimento, primeira versão (0.1) em preparação.** As oito fases do
> [plano de implementação](docs/planejamento/plano-de-implementacao.md) estão implementadas: o
> aplicativo desktop, a engine de IA local, a análise de código, a geração de documentos, o chat, a
> auditoria de segurança e os instaladores (`.msi`, `.dmg` e `.deb`, com checksums SHA-256),
> gerados e testados no CI em Windows, macOS e Linux. Antes da versão, falta o teste completo com
> o Ollama numa máquina limpa de cada sistema operacional. Os instaladores ainda não são assinados.

## Arquitetura

- Aplicação **Java 21**: interface desktop em JavaFX e backend Spring Boot na mesma JVM, com
  H2 + Flyway para a persistência local. O Java é a autoridade sobre o estado da aplicação, os
  arquivos e a segurança.
- Engine **Python** (FastAPI + Pydantic): um processo local separado, iniciado e controlado pela
  aplicação Java, responsável pela integração com os modelos, pela análise e pela geração de
  documentos.
- **Ollama** como primeiro runtime de modelos locais. Nenhum provedor de LLM remoto.
- Comunicação só por `127.0.0.1`, autenticada com um token por sessão.
- Todo resultado da IA é um rascunho: nada é gravado no seu repositório sem revisão e confirmação
  explícitas.

## Princípios

Local-first · privacidade · uso gratuito · código aberto · seguro por padrão · transparência sobre
o que a IA vê · revisão humana de toda saída da IA.

## Documentação

A documentação do projeto é escrita em português do Brasil:

- [Índice da documentação](docs/README.md)
- [Instalação, primeiros passos e desinstalação](docs/usuario/instalacao.md)
- [Changelog](CHANGELOG.md)
- [Visão e escopo](docs/produto/visao-e-escopo.md)
- [Arquitetura](docs/arquitetura/arquitetura-geral.md)
- [Registros de decisão de arquitetura (ADRs)](docs/adr/README.md)
- [Plano de implementação](docs/planejamento/plano-de-implementacao.md)
- [Contrato da API da engine v1](contracts/engine-api/v1/openapi.yaml)

## Contribuição e segurança

- [Guia de contribuição](CONTRIBUTING.md)
- [Política de segurança](SECURITY.md): relate vulnerabilidades de forma privada, nunca em issues
  públicas.

## Licença

Copyright 2026 Bruno Correia. Licenciado sob a [Licença Apache 2.0](LICENSE).
