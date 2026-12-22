# Contribuindo com o DocGen

Obrigado pelo interesse. O DocGen está em desenvolvimento, com a primeira versão (0.1) em
preparação. Este guia resume como as mudanças entram no projeto; os detalhes técnicos estão em
[`docs/desenvolvimento/padroes.md`](docs/desenvolvimento/padroes.md).

## Antes de começar

- Leia a [visão e escopo](docs/produto/visao-e-escopo.md) e a [arquitetura geral](docs/arquitetura/arquitetura-geral.md).
- Mudanças de arquitetura passam por ADR (`docs/adr/`) antes do código.
- Abra uma issue descrevendo o problema ou a proposta antes de PRs grandes.
- Vulnerabilidades **não** devem ser relatadas em issues públicas: veja [`SECURITY.md`](SECURITY.md).

## Fluxo

1. Faça um fork e crie uma branch para a sua contribuição.
2. Faça commits pequenos, em inglês, no formato Conventional Commits
   (`feat(backend): ...`, `fix(ai): ...`, `docs: ...`).
3. Abra um Pull Request para a `main` preenchendo o modelo de PR.
4. O PR precisa de revisão e aprovação do mantenedor. Nada é mesclado com testes falhando.

## O que todo PR precisa ter

- Objetivo claro e ligado a uma issue, tarefa do backlog ou decisão.
- Testes para o comportamento novo, incluindo casos de erro.
- Controles de segurança aplicáveis (caminhos, limites, dados não confiáveis) testados.
- Documentação atualizada quando a mudança altera comportamento, contrato ou decisão.
- Justificativa e licença de qualquer dependência nova.

## Princípios que não se negociam

- Nenhum dado do usuário sai da máquina; nenhum provedor remoto de LLM.
- Nenhum comando sugerido pela IA é executado. Só rodam comandos declarados pelo usuário, chamados
  pelo nome, sem shell e com aprovação
  ([ADR 0015](docs/adr/0015-execucao-de-comandos-permitidos.md)). Só `EngineProcessManager` e
  `CommandProcess` iniciam processos, e o `NoProcessExecutionTest` falha se outra classe tentar.
- Nenhuma escrita em arquivo do usuário sem confirmação explícita.
- A segurança é implementada em código, não apenas em instruções ao modelo.

## Autoria

Commits, PRs e arquivos levam a autoria de quem contribui. Não adicione linhas de coautoria de
ferramentas nem atribuição de autoria a IA.

## Licença

Ao contribuir, você concorda que sua contribuição seja licenciada sob a
[Apache License 2.0](LICENSE), a mesma licença do projeto.
