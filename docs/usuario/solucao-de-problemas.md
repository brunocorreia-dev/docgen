# Solução de problemas

## Comece pelo `docgen doctor`

```bash
docgen doctor
```

Ele examina a instalação, os dados, a engine, o Ollama e a máquina, e não muda nada. Leia a última linha,
`Next action`: ela diz o que fazer primeiro.

| Estado | Quer dizer |
|---|---|
| `OK` | Funciona |
| `WARNING` | O DocGen funciona, mas falta uma parte. Sem o Ollama, por exemplo, só a IA não funciona |
| `ERROR` | O DocGen não funciona até você resolver |
| `UNKNOWN` | Não deu para saber |

**Nenhum problema desta página se resolve apagando a pasta de dados.** Ela tem os seus projetos, tarefas e
memórias. Se for preciso começar do zero, use outra com `--data-dir`.

### Pedir ajuda

```bash
docgen doctor --export=diagnostico.md
```

O arquivo sai sem nomes de projetos, caminhos, conteúdo de arquivos e chaves. Leia antes de mandar e anexe a
uma [issue](https://github.com/brunocorreia-dev/docgen/issues). O log, em `logs/docgen.log` na
[pasta de dados](instalacao.md#6-onde-ficam-os-dados), tem os detalhes de um erro. Ele pode citar os seus
caminhos: não o publique inteiro.

## O comando `docgen` não funciona

| O que acontece | O que fazer |
|---|---|
| "não é reconhecido" ou "command not found" | O comando não está no `PATH`: veja o [passo 4](primeiros-passos.md#4-deixe-o-comando-docgen-ao-alcance). No Windows, o menu `DocGen.cmd` do kit funciona sem isso |
| Abre o aplicativo em vez de responder | A pasta do `DocGen.exe` está no `PATH`. Tire-a e ponha a pasta `bin` que fica dentro dela |
| Funciona numa janela e não em outra | O `PATH` mudou depois que a janela abriu. Abra outra |
| Um pedido com aspas dá "Unmatched argument" ou perde as aspas | O Windows PowerShell 5.1 tira as aspas duplas de dentro de um argumento. Use aspas simples por dentro: `docgen plan "Mude o título para 'Minha horta'"` |
| Roda uma versão antiga | Há mais de um `docgen` no `PATH`. `Get-Command docgen -All` no PowerShell, ou `which -a docgen` no Linux e no macOS, mostra quais |

## A instalação

| O que acontece | O que fazer |
|---|---|
| O Windows ou o macOS bloqueia o instalador | Ele não é assinado. Confira o hash e siga o [guia de instalação](instalacao.md#3-instalar) |
| O Windows 11 bloqueia e não mostra "Executar assim mesmo" | É o Controle Inteligente de Aplicativos, que não deixa liberar um programa só ([o que fazer](instalacao.md#o-windows-11-bloqueia-e-não-deixa-continuar)) |
| Instalei o build novo e continua o antigo, ou "Outra versão deste produto já está instalada" | Os dois têm o mesmo número de versão. Veja [como atualizar](instalacao.md#7-atualizar); os seus dados ficam |
| `Installation` em `ERROR`, com arquivos que faltam ou mudaram | Instale de novo. Se um arquivo sumir outra vez, veja a quarentena do antivírus |
| "A newer DocGen wrote it" | O banco foi usado por um DocGen mais novo. Volte à versão mais nova antes de continuar |
| O `.ps1` do kit "não pode ser carregado" | O Windows bloqueia scripts por padrão. Use `powershell -ExecutionPolicy Bypass -File .\windows\<nome>.ps1`, que vale só para aquela vez |

## Abrir o DocGen

| Mensagem | Causa | O que fazer |
|---|---|---|
| `INSTANCE_BUSY`: "Another DocGen process is using the data directory" | O aplicativo ou outro comando está aberto | Feche o aplicativo ou espere o comando terminar |
| `SERVER_RUNNING`: "A DocGen server is already running" | O servidor local está ligado | `docgen serve --stop` |
| "The data directory cannot be used" | Sem permissão na pasta, ou disco só de leitura | Acerte a permissão ou escolha outra com `--data-dir` |
| "The database could not be opened" | Outra conta, outro computador ou banco estragado | [O banco não abre](backup-e-recuperacao.md#5-o-banco-não-abre) |
| `Key vault` em `WARNING` | Não há chaveiro nesta sessão do Linux | Funciona assim mesmo; a chave fica num arquivo só seu |
| `Core` em `ERROR`, sem uma causa clara | Falha ao iniciar | Leia o fim de `logs/docgen.log` |

## O servidor local

| Mensagem | O que fazer |
|---|---|
| `PORT_IN_USE`: "Port 7311 on 127.0.0.1 is in use" | Outro programa usa a porta. `docgen serve --port=0` escolhe uma livre |
| Outra versão do contrato da API | O servidor é de outra instalação. Pare-o e ligue o desta |
| O servidor parou de responder (código 5) | Olhe o terminal dele. Se a janela fechou, o próximo comando já roda sem ele |

## Os projetos

| O que acontece | O que fazer |
|---|---|
| "path must be an existing directory" | O caminho não existe ou não é uma pasta. Com espaços, use aspas |
| "Not a valid path", com uma aspa no caminho | Tire a barra do fim: `"C:\Meus Projetos"`, e não `"C:\Meus Projetos\"`. O Windows PowerShell 5.1 junta a barra com a aspa |
| "No project matches" | `docgen project list` mostra os nomes. Sem um nome, vale o projeto da pasta atual |
| `REPOSITORY_UNAVAILABLE` | A pasta mudou de lugar ou o disco não está ligado. Volte a pasta ao lugar |
| `project inspect` mostra "0 files" | A pasta está vazia, ou o `.gitignore` ignora tudo. Os motivos aparecem no mesmo comando |
| A busca não acha nada | Ela é por palavras e não traduz. Tente os nomes usados no código |

## A IA

| Mensagem | O que fazer |
|---|---|
| `PROVIDER_UNAVAILABLE`: "Ollama is not reachable" | Abra o Ollama. Se foi numa tarefa, continue com `docgen task resume <tarefa>` |
| `MODEL_NOT_CHOSEN` | Use `--model=<nome>`, ou escolha um padrão com `docgen init --guided` |
| `MODEL_NOT_FOUND` | O modelo não está no Ollama. `ollama list` mostra os que você tem |
| `ENGINE_UNAVAILABLE` | A engine vem no pacote. Rode `docgen doctor`; se faltar, instale de novo |
| Engine com versão diferente da do DocGen | Sobrou um `DOCGEN_ENGINE_COMMAND` apontando para outra. Apague essa variável |
| `CONTEXT_TOO_SMALL` | O pedido não cabe no modelo. Peça menos de cada vez |
| `OUTPUT_INVALID` ou `STEP_LIMIT` | O modelo não seguiu o formato ou não chegou a uma resposta. Tente outro |
| `TIMEOUT`, ou lento demais | O modelo pode não caber na memória. Tente um menor |

## Planos e alterações

| Mensagem | O que fazer |
|---|---|
| `WRITE_NOT_ALLOWED` | `docgen project allow-writes <projeto>`. Cada alteração ainda é perguntada |
| `APPROVAL_REQUIRED` (código 6) | O comando precisava perguntar e não havia terminal. Decida com `docgen operation approve <tarefa> <número>` |
| `APPROVAL_OUTDATED` | O que você leu mudou. Leia de novo com `docgen task show <tarefa>` |
| O agente não roda os testes | Declare o comando e ligue: `docgen project command enable` |
| `VALIDATION_FAILED` | Uma verificação falhou. `docgen debug <tarefa>` procura a causa |
| `INTERRUPTED` | `docgen task resume <tarefa>` continua |
| `RESUME_CONFLICT` ou `ROLLBACK_INCOMPLETE` | Veja [como continuar uma tarefa](backup-e-recuperacao.md#4-continuar-uma-tarefa-interrompida) |

Toda mensagem de erro traz uma linha `hint:` com o próximo passo. Os códigos de saída estão na
[referência da CLI](../cli/README.md#3-saída-e-códigos-de-saída).
