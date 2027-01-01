# Changelog

Mudanças de cada versão do DocGen. O formato segue o
[Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/), e as versões seguem o
[SemVer](https://semver.org/lang/pt-BR/): `0.y.z` até a primeira versão estável. O contrato entre
o Java e a engine tem o seu próprio registro em
[`contracts/engine-api/v1/CHANGELOG.md`](contracts/engine-api/v1/CHANGELOG.md).

## [0.1.0] - em preparação

Primeira versão pública. O DocGen roda inteiro no seu computador, com modelos de IA locais pelo
Ollama: nenhum código, documento ou conversa sai da máquina.

Notas para quem vai usar: [português](docs/releases/0.1.0.pt-BR.md) e
[inglês](docs/releases/0.1.0.md).

### Linha de comando, agentes e servidor local

- Linha de comando `docgen`, com `init`, `status`, `project add`, `project list`,
  `project inspect` e `analyze`, saída em texto ou JSON, códigos de saída estáveis e cancelamento
  com `Ctrl+C` ([guia da CLI](docs/cli/README.md)).
- Tarefas persistentes, com máquina de estados, histórico e aprovação de plano: `task list`,
  `task show`, `task history`, `task cancel`, `task resume` e `plan show`, `plan approve`,
  `plan reject`.
- Agentes: `docgen plan "<pedido>"` cria uma tarefa, e o Planner lê o projeto e propõe um plano com
  etapas, riscos e critérios de aceitação, que espera a sua aprovação. `agent list` e `agent status`
  mostram os agentes ([guia](docs/cli/README.md#12-pedir-um-plano-docgen-plan-pedido)).
- Execução de planos: `docgen execute` segue o plano aprovado e mostra cada alteração como um diff.
  Nada é escrito sem o seu "sim", apagar um arquivo é uma pergunta à parte, e `docgen operation` decide
  pelo número. O projeto precisa permitir escrita com `docgen project allow-writes`
  ([guia](docs/cli/README.md#13-executar-um-plano-docgen-execute)).
- Revisão e depuração: no fim de cada execução, um agente revisa o que mudou, e `docgen review` mostra
  os achados. Quando uma verificação falha, um agente procura a causa e propõe uma correção, que só
  acontece se você aceitar; `docgen debug` pede de novo. Um teste que passou só conta para os arquivos
  em que rodou: se algum mudou depois, a revisão e o relatório da tarefa dizem isso
  ([guia](docs/cli/README.md#131-quando-uma-verificação-falha-docgen-debug)).
- Documentação e memória da tarefa: um agente propõe atualizar a documentação do projeto junto com o
  código, o DocGen guarda um relatório de cada tarefa, e um agente pode propor até 3 notas de memória.
- Comandos do projeto: `docgen project command` declara o que o DocGen pode rodar, por exemplo os
  testes depois de cada plano. Desligados por padrão. Um comando roda com as permissões do usuário: o
  DocGen não é um sandbox ([guia](docs/cli/README.md#14-comandos-do-projeto-docgen-project-command)).
- `docgen architecture`, o mapa de módulos, dependências e tecnologias do projeto, e
  `docgen project search`, a busca de trechos do código, os dois sem usar modelo
  ([guia](docs/cli/README.md#11-arquitetura-e-busca-no-projeto)).
- Servidor local `docgen serve`, só em `127.0.0.1`, com a API REST em `/api/v1`
  ([contrato](docs/api/openapi.yaml)) e eventos em tempo real. Com ele rodando, a CLI manda o
  trabalho para ele, inclusive o `docgen analyze`. `docgen serve --stop` o para de outro terminal.
- Memória: `docgen memory` guarda preferências, convenções, decisões e contexto dos projetos no banco
  ou num vault do Obsidian, com busca por palavras. O DocGen só escreve na pasta `DocGen/` do vault,
  e o que um agente propuser espera aprovação ([guia](docs/cli/README.md#10-memória-docgen-memory)).
- Primeiro uso e diagnóstico: `docgen init --guided` prepara o DocGen passo a passo e diz o que rodar em
  seguida. `docgen doctor` mostra o que funciona, o que falta e o que fazer, sem mudar nada e sem baixar
  modelos. `docgen doctor --export` grava esse diagnóstico num arquivo sem os seus nomes, caminhos e
  endereços ([guia](docs/cli/README.md#15-primeiro-uso-e-diagnóstico-docgen-init---guided-docgen-doctor)).
- Cópias de segurança: `docgen backup` copia o banco, confere uma cópia e a traz de volta numa pasta
  nova. A cópia continua cifrada e só abre na mesma conta do mesmo computador
  ([guia](docs/cli/README.md#16-cópia-de-segurança-docgen-backup)).
- Uso diário: `docgen workspace` mostra o que espera por você, `project recent` os projetos pela última
  mudança, e `project summary` um projeto numa tela só. `task report` junta uma tarefa inteira num
  documento, e `architecture --export` grava o mapa num arquivo. As mensagens de erro dizem o próximo
  passo ([guia](docs/cli/README.md)).
- O instalador traz a CLI como um segundo lançador, `docgen-cli`. O comando curto, `docgen`, vem de um
  link no Linux e no macOS e da pasta `bin` no Windows
  ([guia](docs/cli/README.md#7-instalação-o-comando-docgen-no-path)).
- Kit de uso pessoal para Windows: o instalador, um menu, um projeto de exemplo com um roteiro de 12 passos
  e os guias, numa pasta só. Os scripts não pedem administrador e não mudam o `PATH` sem você pedir.
- Guias de uso em [`docs/usuario/`](docs/README.md): primeiros passos, Ollama, fluxo de trabalho, memória,
  permissões, cópias de segurança, solução de problemas e limitações conhecidas.

### Aplicativo desktop

- **Projetos:** cadastro de repositórios locais e navegação pela estrutura de pastas. Os arquivos
  que o `.gitignore` ignora e os arquivos sensíveis (chaves, `.env`, credenciais) ficam fora da
  análise.
- **Análise de código:** inventário determinístico de linguagens, tecnologias, manifestos e
  dependências, e um relatório escrito pela IA. O relatório mostra quais arquivos foram enviados
  ao modelo e quais foram excluídos, com o motivo.
- **Documentos:** rascunhos de `README.md` e `ARCHITECTURE.md` gerados pela IA, com versões,
  edição e revisão das diferenças. Nada é gravado no repositório sem confirmação, e o arquivo
  substituído fica guardado como versão do documento.
- **Requisitos:** cadastro e aprovação de requisitos, revisão pela IA com sugestões e
  `REQUIREMENTS.md` gerado sem IA.
- **Chat:** perguntas sobre o projeto, com o contexto do repositório, resposta em tempo real e
  cancelamento.
- **Modelos de IA:** estado do Ollama, modelos instalados, hardware, download de modelos com
  consentimento, remoção e teste de inferência.
- **Primeiros passos** no Painel, histórico das operações e diagnóstico local exportável, sem
  telemetria.
- Interface em português do Brasil e em inglês.

### Segurança e privacidade

- A engine Python só atende em `127.0.0.1`, com um token novo a cada sessão. A única conexão de
  saída é o download de um modelo autorizado por você.
- O banco de dados local é cifrado, e a chave fica protegida pelo cofre do sistema: DPAPI no
  Windows, Chaves (Keychain) no macOS e Secret Service no Linux.
- Segredos encontrados nos arquivos são mascarados antes de chegar ao modelo.
- Cada instalador tem soma SHA-256 e atestado de proveniência do GitHub. A pasta `legal` do
  aplicativo instalado lista as licenças de todos os componentes de terceiros.
- O DocGen não lê mais `application.yml` e `application.properties` da pasta em que é iniciado. Esses
  arquivos são do projeto que está ali, e podiam mudar as configurações do DocGen.
- A engine roda na pasta de dados do DocGen, e não na pasta em que ele foi iniciado.
- No Windows, um programa sem pasta no nome, como `python`, é procurado só no `PATH`. Vale para o
  comando da engine (`docgen.engine.command`) e para os comandos do projeto.

### Corrigido antes da publicação

- No Windows, o que acontecia no mesmo milissegundo podia aparecer fora de ordem, como as linhas da
  execução e da atividade dos agentes. Agora cada registro tem um instante só dele.
- No Windows, a linha de comando instalada recebe exatamente o que o terminal passa. Antes, aspas dentro
  de um pedido sumiam, uma barra no fim de um caminho com espaços juntava dois argumentos, e caracteres
  fora da página de código do sistema viravam `?`.
- No Windows, o texto que passa por `|` ou `>` no PowerShell mantém os acentos.
- Um caminho que o sistema não aceita, como um com aspas ou `*` no Windows, é recusado pelo nome, também
  em `DOCGEN_DATA_DIR`. Antes, alguns comandos terminavam com um erro inesperado.
- No aplicativo desktop, o modelo padrão escolhido enquanto a lista de modelos carregava podia voltar a
  aparecer como o anterior, embora a escolha estivesse salva.

### Instaladores

- Windows x64 (`.msi`), macOS Apple Silicon (`.dmg`) e Linux x64 (`.deb`), com Java e Python
  embutidos. Instalação, primeiros passos e desinstalação:
  [`docs/usuario/instalacao.md`](docs/usuario/instalacao.md).

### Limitações conhecidas

- A qualidade dos planos, das alterações e das revisões ainda não foi medida com modelos reais. Uma
  revisão sem achados não quer dizer que está tudo certo.
- Os comandos que abrem o banco levaram de 5 a 20 segundos nas máquinas de teste, o Windows mais que
  as outras; com `docgen serve` rodando, de 1 a 2
  ([D-44](docs/architecture/architecture-decisions.md#d-44)).
- A CLI e o aplicativo desktop não usam a mesma pasta de dados ao mesmo tempo: o segundo a abrir
  recebe um aviso de que o DocGen já está em uso.
- Os instaladores não são assinados ([D-22](docs/arquitetura/decisoes-pendentes.md#d-22)): o
  Windows mostra o aviso do SmartScreen, e o macOS pede liberação em Ajustes do Sistema. O guia
  de instalação explica como conferir o download e abrir o aplicativo.
- No macOS, só Macs com Apple Silicon (M1 ou mais novo).
- Os testes automáticos rodam no Windows Server 2025, no Ubuntu 26.04 e no macOS 26. O Windows 10, o
  Windows 11 e versões anteriores do macOS ainda não foram testados.
- O Ollama é instalado à parte, e os modelos não vêm no instalador.
- No Linux sem Secret Service (sem chaveiro), a chave do banco fica num arquivo que só o seu
  usuário lê. A tela de Configurações avisa.
- A pasta de dados não funciona em outro computador: a chave do banco fica no cofre do sistema
  de origem.
- Num Linux sem ambiente de desktop completo, a instalação do `.deb` pode falhar ao registrar o
  atalho no menu.

[0.1.0]: https://github.com/brunocorreia-dev/docgen/releases/tag/v0.1.0
