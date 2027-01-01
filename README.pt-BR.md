# DocGen

[Português (BR) <img src="docs/assets/flag-br.svg" alt="Bandeira do Brasil" height="14">](README.pt-BR.md) | [English (US) <img src="docs/assets/flag-us.svg" alt="Flag of the United States" height="14">](README.md)

O DocGen é um ambiente local para o trabalho de engenharia de software, usado pela **linha de
comando**, com modelos de IA que rodam **no seu próprio computador**. Ele mapeia e analisa um
repositório, transforma um pedido em um plano para você aprovar e guarda uma memória dos seus
projetos, sem enviar código, documentos ou conversas a serviços externos.

> **Status: em desenvolvimento, nenhuma versão publicada ainda.** O DocGen está deixando de ser um
> aplicativo desktop para virar uma plataforma de linha de comando com API local, agentes
> especializados e GUI Web ([ADR 0011](docs/adr/0011-plataforma-cli-first-com-gui-web.md)). Tudo o que
> está na tabela abaixo funciona, e é gerado e testado no CI em Windows, macOS e Linux. A qualidade dos
> planos e das alterações de código ainda não foi medida com modelos reais. Um agente revisa cada
> resultado, mas pode deixar passar problemas: a decisão é sempre sua. Os próximos passos estão no
> [roadmap](docs/implementation/backend-roadmap.md).

## O que já funciona

| Área | Comandos | O que faz |
|---|---|---|
| Projetos | `docgen project` | Cadastra repositórios locais e busca no código deles. Arquivos ignorados e sensíveis ficam de fora. |
| Arquitetura | `docgen architecture` | Mapeia módulos, dependências, tecnologias e pontos de entrada, sem usar modelo. |
| Análise | `docgen analyze` | Escreve um relatório do projeto com um modelo local e lista os arquivos que o modelo recebeu. |
| Planejamento | `docgen plan`, `docgen agent` | Agentes leem o projeto e propõem um plano com etapas, riscos e critérios de aceitação. Você aprova ou diz o que mudar. |
| Execução | `docgen execute`, `docgen operation` | Um agente segue o plano aprovado e mostra cada alteração como um diff. Nada é escrito antes do seu "sim". |
| Revisão e depuração | `docgen review`, `docgen debug` | Agentes revisam o resultado e procuram a causa quando um teste falha. Uma correção só acontece se você aceitar. |
| Comandos do projeto | `docgen project command` | Declara os comandos que o DocGen pode rodar, como os testes. Desligados por padrão. Eles rodam com as suas permissões: o DocGen não é um sandbox. |
| Tarefas | `docgen task` | Guarda cada pedido com o seu histórico. Uma tarefa interrompida pode ser retomada. |
| Memória | `docgen memory` | Guarda preferências, decisões e contexto dos projetos no banco local ou num vault do Obsidian. Os agentes só podem propor notas. |
| Servidor local | `docgen serve` | Serve a API REST e os eventos em tempo real em `127.0.0.1`. |
| Dia a dia | `docgen workspace`, `docgen doctor` | Mostra o que espera por você, examina a instalação e a máquina e diz o que fazer. |
| Cópia de segurança | `docgen backup` | Copia o banco local e restaura numa pasta nova. |

```bash
docgen project add .
docgen plan "Adicionar um endpoint de saúde que devolve a versão" --model <modelo>
docgen plan approve <tarefa> --version 1
docgen project allow-writes
docgen execute <tarefa>
```

O planejamento, a execução, a revisão e a análise precisam do [Ollama](https://ollama.com) ligado, com o modelo já baixado.
Para instalar o DocGen e começar, veja os [primeiros passos](docs/usuario/primeiros-passos.md).

Há duas interfaces gráficas:

- **GUI Web** ([`gui/`](gui/), React e TypeScript): em desenvolvimento. Ela usa a API local, e o DocGen
  ainda não a abre sozinho.
- **Aplicativo desktop** (JavaFX): a primeira interface, com chat, requisitos e geração de
  documentos. Continua funcionando, não recebe novidades e será removido quando a GUI Web cobrir as
  mesmas tarefas.

## Arquitetura

- Núcleo em **Java 21** (Spring Boot, com H2 + Flyway para a persistência local): a autoridade sobre
  o estado da aplicação, os arquivos, a segurança e os agentes. A linha de comando (Picocli) e a API
  REST usam os mesmos serviços.
- Engine **Python** (FastAPI + Pydantic): um processo local separado, iniciado e controlado pela
  aplicação Java, responsável pela integração com os modelos, pela análise e pela geração de
  documentos.
- **Ollama** como primeiro runtime de modelos locais. Nenhum provedor de LLM remoto.
- Comunicação só por `127.0.0.1`, autenticada com um token criado a cada partida.
- Banco de dados local cifrado, com a chave no cofre do sistema operacional, quando há um.
- Todo resultado da IA é um rascunho: nada é gravado no seu repositório sem revisão e confirmação
  explícitas.

## Princípios

Local-first · privacidade · uso gratuito · código aberto · seguro por padrão · transparência sobre
o que a IA vê · revisão humana de toda saída da IA.

## Documentação

A documentação do projeto é escrita em português do Brasil:

- [Índice da documentação](docs/README.md)
- [Primeiros passos](docs/usuario/primeiros-passos.md) e [solução de problemas](docs/usuario/solucao-de-problemas.md)
- [Guia da linha de comando](docs/cli/README.md)
- [Instalação, atualização e desinstalação](docs/usuario/instalacao.md)
- [Changelog](CHANGELOG.md)
- [Visão e escopo](docs/produto/visao-e-escopo.md)
- [Arquitetura](docs/architecture/target-architecture.md)
- [Registros de decisão de arquitetura (ADRs)](docs/adr/README.md)
- [Roadmap](docs/implementation/backend-roadmap.md)
- [Contrato da API local](docs/api/openapi.yaml) (em inglês)
- [Contrato da API da engine v1](contracts/engine-api/v1/openapi.yaml)

## Contribuição e segurança

- [Guia de contribuição](CONTRIBUTING.md)
- [Política de segurança](SECURITY.md): relate vulnerabilidades de forma privada, nunca em issues
  públicas.

## Licença

Copyright 2026 Bruno Correia. Licenciado sob a [Licença Apache 2.0](LICENSE).
