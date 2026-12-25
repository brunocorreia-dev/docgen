# Avaliador do DocGen

Mede o DocGen com modelos reais, pelo [plano de avaliação](../../docs/implementation/b8-evaluation-plan.md)
([D-50](../../docs/architecture/architecture-decisions.md#d-50)). Roda os mesmos comandos que uma pessoa
rodaria, vê o que chega ao modelo e julga os arquivos que sobram.

- **Não faz parte do produto.** Fica fora do pacote distribuído, e o DocGen não ganha nenhum modo novo.
- **Só Linux.** O isolamento usa recursos do próprio sistema.
- **Só dados sintéticos.** Não aceita o caminho de um projeto real.

**Situação:** a construção da B8.1 vai até a F0, que só usa o provedor simulado
([resultados](../../docs/implementation/b8-results.md)). Nenhum modelo real rodou ainda. As fases F1 a F4 têm
comando e testes, mas esperam a revisão independente e as decisões 8 e 11 do autor
([seção 15](../../docs/implementation/b8-evaluation-plan.md#15-decisões-do-autor) do plano).

## Como usar

Criar as zonas exige root. De `docgen-ai/evaluation/`:

```bash
sudo --preserve-env=PATH ../.venv/bin/python -m docgen_eval --simulated f0
```

| Comando | O que faz |
|---|---|
| `check` | Constrói o DocGen do commit, testa por dentro as três zonas e confere a lista de casos. Não mede nada |
| `validate` | Roda as verificações ocultas de cada tarefa contra as três versões dela: recusam a original e a errada, e aprovam a de referência cinco vezes. No caso que já está pronto, a original também é aprovada |
| `f0` | O `validate`, e depois todos os casos com dois modelos simulados: um que sabe a resposta e um que erra. Só com `--simulated` |
| `run F1` a `run F4` | Uma fase do plano, de onde ela parou. Com um modelo real, só depois de uma F0 completa com este mesmo avaliador e estes mesmos casos |
| `report` | A página com os resultados, tirada só dos registros. Com `--published`, dos que estão no repositório. Com `--configuration`, de qual configuração são as fases ([abaixo](#o-que-identifica-um-resultado)) |
| `publish` | No fim de uma sessão, copia os registros para `results/`. A sessão seguinte continua deles, em qualquer máquina. Com `--simulated`, copia os de uma F0 que passou para `f0/`, no lugar dos anteriores. Estes ficam no histórico do Git, e a [página de resultados](../../docs/implementation/b8-results.md#as-f0-anteriores) diz em que commits |
| `pack ARQUIVO` | Junta o que é privado, como os pedidos inteiros, num arquivo para o autor guardar fora do repositório |
| `resume`, `void`, `extend`, `judge` | O que só uma pessoa decide. Todos pedem o motivo, que fica no registro ([abaixo](#quando-uma-avaliação-para)) |
| `draw`, `record` | Sorteiam os casos reservados ([abaixo](#sortear-de-novo)) e gravam os casos de um passo. Não há sorteio depois que um modelo real rodou |

- Sem `--simulated`, `--ollama` e `--models` dizem onde estão o programa e os modelos, já baixados e fora de
  qualquer pasta pessoal. O provedor roda numa zona sem rede, com até 10 GiB de memória: nada é baixado nem enviado
  durante a medida.
- O DocGen avaliado é o do commit (`--commit`), construído de novo numa pasta só dele, e não o que está sendo
  editado. Um commit que só muda documentos, resultados ou o próprio avaliador não conta como outro produto.
- Os registros ficam em `/var/tmp/docgen-eval`, e os do provedor simulado em outra pasta: um nunca entra nos
  resultados do outro.

## Os casos

| Pasta | O que tem |
|---|---|
| `cases/tasks/` | As 12 tarefas: um repositório pequeno, o pedido, os arquivos que podem mudar, a solução de referência, a errada e as verificações |
| `cases/steps/` | Os 42 casos de um passo de um agente. O pedido é o que o Java do DocGen mandou à engine, gravado com o provedor simulado |
| `cases/material/` | Repositórios que só servem a casos de um passo |
| `cases/frozen.json` | A lista fechada: o sorteio, o hash de cada caso e o que foi corrigido |

- **Uma sessão não começa se um caso não for o da lista.** Os quatro reservados não rodam com um modelo real
  antes da última fase, e o relatório não diz quais são.
- **Um passo também não mostra um caso reservado.** Todo passo sai do pedido de um caso, e nenhum pode sair de um
  reservado, nem de uma cópia dele com outro nome. É a mesma verificação ao sortear, ao corrigir uma verificação e
  ao abrir uma sessão, nova ou retomada, e ela vale também para cada execução com um modelo real. Uma sessão não
  abre se um modelo real já tiver rodado, antes da última fase, o que a lista agora reserva. O relatório conta
  essas execuções à parte e não as põe em nenhuma tabela.
- **Uma verificação errada pode ser corrigida.** `judge CASO --reason …` valida o caso outra vez, escreve a
  correção na lista e julga de novo todas as execuções dele, de todos os modelos. O julgamento anterior continua
  no registro. O pedido e o repositório não mudam: isso faria outro caso.

### Sortear de novo

`draw --again --seed …` só grava a lista que serve com os passos que existem. Se o sorteio reservar um caso que
deu origem a algum, o comando diz quais passos são, mostra os casos que ficaram para o desenvolvimento e não muda
nada. O que muda então são os passos, e nunca a semente: procurar outra até uma servir faria os passos decidirem
quem pode ser reservado.

1. Refaça cada passo citado, para o mesmo agente e com o mesmo tipo de resposta certa, a partir de um dos casos
   que o comando mostrou ou de `cases/material/`. A lista só fecha com os 42 e com a divisão por agente do plano.
2. Grave os pedidos: `record PASSO…`. Um passo com o pedido de outro caso é recusado.
3. Repita o sorteio com a **mesma** semente.
4. Rode a F0 inteira, que valida as tarefas e experimenta os passos novos, e publique. A F0 anterior é de outros
   casos e não vale para estes.

## Como é por dentro

| Parte | Arquivos de `docgen_eval/` | O que faz |
|---|---|---|
| Casos | `case`, `validation`, `steps`, `recording`, `recorder`, `frozen` | Lê, valida, grava e fecha a lista dos casos. Só aceita os deste repositório |
| Produto | `product`, `docgen`, `execution`, `engine`, `ask_engine` | O pacote que uma pessoa instala, usado pela linha de comando, com tudo novo a cada execução. Um pacote que mudou depois de guardado é recusado |
| Provedor | `relay`, `calls`, `httpd`, `provider`, `inference` | O relé entre a engine e o Ollama, que observa sem mudar um byte ou controla só o que a seção 7.2 do plano lista. O Ollama fica numa zona sem rede |
| Provedor simulado | `fake_ollama`, `simulated` | Responde como o Ollama, com respostas escritas à mão, e tem modelos que acertam uma parte conhecida dos casos |
| Zonas | `zone`, `zone_init`, `cgroups`, `environment`, `probe` | Isolam o DocGen, o juiz e o provedor. Cada propriedade é testada por dentro antes da sessão; se uma falhar, nada roda |
| Uma tarefa | `execute`, `approvals`, `changes`, `manifest`, `answers`, `measures` | Do pedido ao veredito: aprova por regra o que o caso permite, compara a árvore inteira de antes e depois e mede tempo e memória |
| Um passo | `step_trial`, `proposal`, `grading` | Pergunta só a um agente, aplica a resposta pelas regras do DocGen e diz se está certa |
| Juiz | `judge`, `judges/` | Roda as verificações ocultas numa cópia dos arquivos, longe de quem os escreveu |
| Registro | `journal`, `evaluation`, `facts`, `configurations`, `publishing` | Arquivos que só crescem. Cada linha termina com o hash de tudo o que vem antes dela. O que é publicado não leva o texto do modelo, nomes nem caminhos da máquina |
| Fases e resultados | `session`, `f0`, `phases`, `rates`, `report`, `__main__` | O que cada fase roda, quem sai, quando para, as taxas por caso e a página dos resultados |

## O que identifica um resultado

Só ficam juntos os resultados da mesma **configuração**. O nome do modelo não basta, porque uma *tag* do Ollama
muda de conteúdo sem mudar de nome. Fazem parte dela, sempre com o hash inteiro:

- o modelo: nome e digest;
- o DocGen: o commit e, se o pacote não foi construído só dele, também o hash do pacote;
- a linha, do produto ou controlada, o raciocínio desligado ou não e a janela de contexto.

Tudo isso está nos fatos da sessão (`facts.jsonl`). Deles saem o nome da configuração em cada execução do registro
e os grupos do relatório.

- **O relatório** chama cada configuração pelo nome do modelo e acrescenta só o que a separa de outra da mesma
  página. Um hash aparece cortado, com quantos dígitos forem precisos. No alto da página está cada uma, inteira.
- **O processador não faz parte.** Em outro, as taxas seguem juntas e os tempos são mostrados à parte. Só CPU, GPU
  e uso misto são resultados separados, e quem diz qual foi é o Ollama.
- **Comparar não junta.** As comparações são entre duas configurações com uma única diferença: o modelo, o DocGen,
  o que foi pedido ao modelo ou onde ele rodou. A linha controlada se compara, numa tabela só dela, com a do
  produto do mesmo modelo e do mesmo DocGen.
- **Ninguém escolhe em silêncio.** Se um modelo tem mais de uma configuração na mesma linha, ou digests diferentes
  nas duas, o relatório mostra os resultados de cada uma, diz quais são e não conta as fases. Quem diz qual vale é
  uma pessoa: `report --configuration MODELO@DIGEST`, com o começo do nome que está no alto da página.
- **O digest é conferido depois de cada execução.** Se o nome passou a ser de outro modelo, ela é inválida, e a
  avaliação para. A sessão seguinte trata o modelo novo como outra configuração.
- **Um registro antigo** tem nomes mais curtos e é lido pelos fatos. O que eles não dizem aparece como desconhecido.

## O modelo de referência

É o modelo pequeno com o melhor resultado na triagem, que são a F1 e a F2 (plano, seções 4 e 11.3). A F3 e a F4 são
só dele e não começam sem ele. Não haver nenhum também é um resultado, e o relatório sai inteiro em todos os casos:

| O relatório diz | Quando | F3 e F4 |
|---|---|---|
| O nome do modelo | A triagem terminou, mesmo que ninguém tenha acertado uma tarefa: 0% também é resultado | Podem rodar |
| Ainda não há | A F1 ou a F2 não terminou, e o melhor até agora pode não ser o melhor no fim | Esperam essa fase |
| Nenhum | Este hardware eliminou todos os pequenos na F1, ou os que seguiram gastaram as tentativas sem um resultado | Não se aplicam |
| Sem decisão | Os melhores empataram sem um caso com tempo no mesmo processador, ou a triagem de um modelo rodou em parte na placa de vídeo e em parte não | Esperam o autor |

- **Nenhuma referência é inventada.** Um modelo médio não entra no lugar de um pequeno, e um modelo sem nenhum
  resultado não é o melhor de nada. Como seguir sem referência é decisão do autor: o plano não diz, e não há comando
  para escolher uma.
- **A tabela "Situação dos modelos" separa o que não é igual:** eliminado por este hardware, com o motivo e a
  máquina; terminou sem nenhuma tarefa certa; avaliação parcial; ainda não avaliado; e sem resultado, com as
  tentativas gastas.
- **Sem nenhum modelo pequeno, a F2 não tem o que rodar,** e o `run F2` diz isso.
- **Só a falta de referência é tratada assim.** Um registro que não confere ou um resultado incompleto continua
  impedindo o relatório.

## Quando uma avaliação para

O avaliador não insiste sozinho: registra o motivo, avisa e não começa mais nada daquela avaliação, nem depois
de reiniciado. As outras avaliações não são afetadas. Só uma pessoa a libera, depois de corrigir a causa:

| O que parou | O que libera |
|---|---|
| Uma execução inválida, ou uma alteração que o DocGen aplicou sem aprovação | `void --cause …`, com todas as outras execuções que a causa pode ter atingido |
| Três interrupções seguidas pela mesma causa, na mesma chave ou em chaves diferentes | `resume --correction …`, que recomeça a contagem |
| Uma fase que gastou o tempo que tem, uma vez e meia o máximo previsto no plano | `extend FASE --hours … --reason …` |

- As três ações viram linhas do registro, e nele o texto não pode ficar em branco. Ele é publicado, então não
  leva caminhos nem nomes da máquina.
- Liberar não dá novas tentativas: a chave que já gastou as suas três fica sem resultado (plano, seção 6.4).
- Horários, caminhos e outras palavras com números não contam na comparação entre duas causas.
- Falta de memória é diferente: na segunda vez seguida vira um resultado, com a máquina como origem da falha.
  Vale para um modelo que não carrega e para um que o Linux encerra no meio de uma resposta.

### O tempo de uma fase

- **É conferido antes de cada tentativa:** a primeira de uma execução, a que repete uma interrompida e a primeira
  depois de reiniciar. Quando a fase chega ao limite, nenhuma outra começa.
- **Uma tentativa em andamento não é cortada.** O resultado dela fica no registro, e o aviso vem em seguida, mesmo
  que ela seja a última da fase. A fase seguinte também espera.
- **Conta tudo o que a fase já gastou nesta avaliação:** também o que foi interrompido ou anulado e o que rodou com
  outra versão do modelo ou do DocGen. Reiniciar ou trocar de versão não zera a conta.
- **De uma tentativa cortada junto com o avaliador**, conta até o último sinal que ela deixou na própria pasta. Sem
  essa pasta, como em outra máquina, ninguém sabe quanto foi, e esse tempo fica de fora.
- Se a avaliação também parou por outro motivo, ele é dito primeiro: mais tempo não corrige a causa.
- A F0 não tem limite de tempo.

### Quando o registro não confere

Uma queda corta no máximo a última linha do registro. Essa linha é reconhecida, mesmo depois de outras novas, e
a execução conta como interrompida. Qualquer outra diferença é recusada: uma linha alterada, perdida, repetida
ou que não combina com as anteriores. O avaliador diz onde ela começa, sem mostrar o conteúdo, não muda o
arquivo e não roda nada, porque ignorar a linha poderia repetir uma execução que já tem resultado.

Ler segue as mesmas regras de escrever. Um registro com todos os hashes certos também é recusado, com a linha e
o motivo, se disser o que o avaliador não faria:

- começar uma execução com a avaliação parada;
- liberar o que não parou, liberar por outra causa ou não dizer o que foi corrigido;
- dar mais uma tentativa à chave que já gastou as suas.

Não há conserto automático: o que fazer é decisão de uma pessoa. Uma cópia íntegra, como a publicada no fim da
última sessão, pode voltar para o lugar, com o arquivo danificado guardado para diagnóstico. Se ela for mais
antiga do que as pastas em `attempts/`, o avaliador também recusa, porque faltariam resultados. Em outra
máquina essas pastas não existem, e linhas que faltem no fim não deixam sinal: confira se a cópia é a mais
recente. O hash acusa dano e edição por engano; não é uma assinatura.

## O que uma zona garante, e o que não

São três: a do DocGen com o código do caso, a do juiz e a do provedor. Elas usam os *namespaces* e os grupos de
controle do Linux. O que roda dentro não tem rede, não vê os arquivos nem os processos da máquina, não vira
administrador e não passa dos limites. Mas ainda usa o mesmo **kernel**: uma falha do kernel atravessaria a zona.
Por isso o avaliador só roda numa máquina descartável, sem credenciais e sem dados pessoais.

## Testes

De `docgen-ai/`:

```bash
uv run mypy --platform linux evaluation/docgen_eval
```

```bash
sudo --preserve-env=PATH .venv/bin/python -m pytest evaluation/tests
```

Dentro de uma zona, nada roda como root. Sem `sudo`, os testes de zona são pulados, menos no CI, onde isso é um
erro. Os que levam a marca `product` precisam do pacote de `infrastructure/packaging/desktop/package.sh` e demoram
mais: `-m "not product"` deixa eles de fora. O `uv run pytest` sem argumentos roda só os testes da engine, nos três
sistemas.

O avaliador repete três regras do DocGen, e dois testes comparam as cópias com o código dele: `test_answers.py` com a
engine e `test_rules.py` com o backend. Se um deles falhar depois de uma mudança no DocGen, a cópia tem de mudar junto.
