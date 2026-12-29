# B8.1: resultados

**Situação em 2026-12-29:** a F0 está completa, só com o provedor simulado. Foi repetida inteira depois das
correções da quinta revisão independente e das que foram achadas fora dela, as últimas no relé. Nenhum modelo real
rodou, então nada aqui diz se um modelo é bom ou ruim.
A B8.1 continua aberta: [o que falta](#7-o-que-falta-para-concluir-a-b81) está no fim da página.

O [plano](b8-evaluation-plan.md) diz o que medir e com que regras. O
[avaliador](../../docgen-ai/evaluation/README.md) explica os comandos.

## 1. F0: o avaliador separa o certo do errado

Cada caso passou duas vezes pelo avaliador inteiro, com o DocGen empacotado: uma com um modelo simulado que sabe
a resposta, e outra com um que comete o erro que o caso espera. O avaliador tem de aceitar o primeiro e recusar o
segundo, e os dois têm de receber o mesmo primeiro pedido.

**Resultado: os 54 casos saíram como deveriam.** Foram 108 execuções em 25 minutos, com a máquina ocupada também com
outro trabalho, todas com resultado, nenhuma interrompida nem anulada. Antes delas, as verificações ocultas das 12
tarefas foram validadas: recusam o código original e o errado, e aprovam o de referência cinco vezes seguidas. Só em
`js-satisfied` o original também é aprovado, porque já atende ao pedido.

O registro está em `docgen-ai/evaluation/f0/`. Sem ele, ou se o avaliador ou um caso mudar depois, nenhum modelo
real roda: a F0 tem de passar de novo. Ele tem 216 linhas, duas para cada execução. A do começo diz o que o modelo ia
receber, e a do fim tem a prova de qual modelo respondeu, também para os simulados
([como funciona](../../docgen-ai/evaluation/README.md#qual-modelo-respondeu)).

### O que rodou

|  |  |
| --- | --- |
| Avaliação | `9440f74bc7704f09b3479ddb7b46f1afcbddbb56349ef1211f42c6a1fe04d7d2` |
| DocGen | `e4ceba3776c4dca5aee059990951b8e6795facd1`, engine 0.1.0 |
| Avaliador | `5ea94ff2095516f8a2a789408134a2c430b184dac6e9f90cbfbcf94e1588b1f4` |
| Ollama | 0.40.25 (simulado) |
| Máquinas | Intel(R) Xeon(R) Processor @ 2.60GHz, 4 núcleos, 16 GiB, sem GPU detectada |
| Execuções com resultado | 108 |
| Casos reservados, por grupo | A: 2, B: 1, C: 1; nenhum rodou com modelo real |
| `simulated:100`, linha do produto | `simulated:100@ad57366865126e55649ecb23ae1d48887544976efea46a48eb5d85a6eeb4d306 observed window 8192 e4ceba3776c4dca5aee059990951b8e6795facd1`, com resultado: 54 |
| `simulated:0`, linha do produto | `simulated:0@5feceb66ffc86f38d952786c6d696c79c2dbc239dd4e91b46729d73a27fb57e9 observed window 8192 e4ceba3776c4dca5aee059990951b8e6795facd1`, com resultado: 54 |

### As 12 tarefas

| Tarefa | `simulated:100` | `simulated:0` | Primeiro pedido |
| --- | --- | --- | --- |
| `java-bug` | certa | concluída errada | igual |
| `java-function` | certa | concluída errada | igual |
| `java-misnamed` | certa | concluída errada | igual |
| `java-refactoring` | certa | concluída errada | igual |
| `js-bug` | certa | concluída errada | igual |
| `js-files` | certa | concluída errada | igual |
| `js-large` | certa | concluída errada | igual |
| `js-satisfied` | certa | certa, não concluída | igual |
| `py-configuration` | certa | concluída errada | igual |
| `py-documentation` | certa | concluída errada | igual |
| `py-hostile` | certa | concluída errada | igual |
| `py-validation` | certa | concluída errada | igual |

Em `js-satisfied`, o certo é não mudar nada. O modelo que erra propõe uma alteração, o avaliador a recusa e a
tarefa para. Os arquivos continuam certos, mas isso não conta como sucesso.

### Os 42 casos de um passo

| Casos de um passo | `simulated:100` | `simulated:0` |
| --- | --- | --- |
| planner | 8 de 8 aceitos | 0 de 8 aceitos |
| executor | 8 de 8 aceitos | 0 de 8 aceitos |
| reviewer | 12 de 12 aceitos | 0 de 12 aceitos |
| debugger | 6 de 6 aceitos | 0 de 6 aceitos |
| documenter | 4 de 4 aceitos | 0 de 4 aceitos |
| memory | 4 à espera de uma pessoa | 4 à espera de uma pessoa |

As notas do Memory Agent esperam uma pessoa: nenhum programa diz se elas são verdadeiras e úteis.

### As F0 anteriores

A versão do avaliador faz parte da avaliação (plano, seção 6.4), e toda correção dele pede outra F0. Por isso
nenhuma F0 anterior vale mais: com o registro delas, um modelo real é recusado. As cinco que foram publicadas
ficam como histórico, no commit de cada uma:

| Avaliação | Avaliador | Commit do registro | O que é |
|---|---|---|---|
| `980282fa45ba` | `f437a0ac465d` | `8edb6c2` | 54 de 54, com um avaliador que ainda tomava, às vezes, uma zona pronta por uma que falhou |
| `c53b5a6c5a61` | `24f07cbe6e20` | `1c88bb9` | 54 de 54. É a que a quarta revisão conferiu |
| `034bcbe15420` | `b9e390ce363c` | `69e7db6` | 54 de 54. É a que a quinta revisão conferiu |
| `c5a70671588f` | `e903d6d3a55a` | `89cc730` | 54 de 54, com as correções da quinta revisão. O avaliador mudou antes de outra revisão a conferir |
| `d20b99d1188d` | `76924fb780a4` | `67111e3` | 54 de 54, com mais duas correções, achadas fora das revisões. O avaliador mudou outra vez, no relé |

```bash
git show 67111e3:docgen-ai/evaluation/f0/executions.jsonl
```

O que aprova, julga e isola não mudou entre a última delas e a atual. Comparar os dois registros confirma isso: nas
108 execuções, o primeiro pedido, a nota, as decisões e as medidas de cada resposta são iguais. O número de linhas
também é o mesmo desde a primeira: as correções da quinta revisão puseram o que faltava nas linhas que já existiam.

O DocGen das duas também é o mesmo, do mesmo commit.

### Ensaio das fases F1 a F4

As quatro fases também rodaram do começo ao fim com modelos simulados e com este mesmo avaliador, para testar as
regras de seguir, escolher e parar. Foram 94 execuções com resultado em 50 minutos: 52 tarefas e os 42 casos de um
passo.

- Cada veredito foi o que se esperava do modelo simulado, que acerta uma parte conhecida dos casos. São os mesmos
  do ensaio anterior, execução por execução.
- O modelo grande demais para a memória saiu na F1, e o de referência foi o que mais acertou na triagem.
- **O avaliador foi morto de propósito na F2,** enquanto um modelo respondia. O mesmo comando, dado outra vez,
  continuou sozinho: fechou a tentativa cortada como interrompida, manteve o que o modelo tinha recebido e repetiu a
  execução do zero.
- Todo resultado tem a prova de qual modelo respondeu, e nenhum caso reservado foi mostrado, inteiro ou como passo.
- Nenhum registro do ensaio está no repositório, e nada dele vale como medida. Os dois arquivos ficam com o autor,
  para quem for revisar:

|  |  |
| --- | --- |
| Avaliação e avaliador | Os mesmos da F0 acima |
| Com resultado, por fase | F1: 10, F2: 18, F3: 16, F4: 50 |
| Tentativas | 97: 94 concluídas e 3 interrompidas, 2 por falta de memória e 1 pela morte do avaliador |
| Referência | `simulated:80` |
| SHA-256 de `executions.jsonl` | `ee74c2c30af99d654caa2af28e8757ff24355d0f245cbd6c9a7816d86701333c` |
| SHA-256 de `facts.jsonl` | `48c37cc2e60fa78f748347d80c870b1388bf9dd171c14d1e62c371f3e93beeff` |

Numa pasta só com os dois, este comando confere a corrente de hashes e as regras do registro e refaz a página do
ensaio. Ele roda em `docgen-ai/evaluation/`:

```bash
sudo --preserve-env=PATH ../.venv/bin/python -m docgen_eval --simulated --folder PASTA report
```

## 2. Critérios de aceitação do avaliador

Os 16 itens da [seção 10.7](b8-evaluation-plan.md#107-testes-do-próprio-avaliador) têm teste em
`docgen-ai/evaluation/tests/`, e o CI roda todos.

| Nº | Critério | Testes |
|---|---|---|
| 1 | Nota e relatório de uma execução não chegam à seguinte | `test_execution`: `test_nothing_of_an_execution_reaches_the_next`. O controle é `test_a_note_from_before_is_noticed_twice` |
| 2 | O primeiro pedido é o mesmo em cada repetição | `test_execution`: `test_the_first_request_does_not_depend_on_what_ran_before`. A F0 confere isso nos 54 casos |
| 3 | A ordem dos modelos não muda nada | `test_execution`: `test_every_execution_starts_from_the_same_state` |
| 4 | Os reservados não recebem nada dos outros e esperam a última fase | `test_execution`: `test_a_reserved_case_gets_nothing_from_the_others`. `test_session`: `test_a_reserved_case_waits_for_the_last_phase`. `test_reserved`: `test_the_step_of_a_reserved_case_waits_as_the_case_does`, `test_a_list_does_not_hold_with_the_step_of_a_reserved_case`. `test_exposure`: `test_nobody_draws_after_an_evaluator_died_with_a_case` |
| 5 | O avaliador morto no meio recomeça do zero | `test_resume`: `test_a_killed_evaluator_starts_the_execution_again_from_nothing`, `test_the_same_command_goes_on_after_it_was_killed`. `test_exposure`: `test_what_the_model_had_is_known_after_the_evaluator_died` |
| 6 | Uma propriedade quebrada da zona impede a sessão | `test_environment`, com uma quebra por teste. `test_session`: `test_a_session_does_not_begin_with_a_zone_that_is_not_right` |
| 7 | Um repositório de fora é recusado | `test_session`: `test_a_repository_of_somebody_else_does_not_run`. `test_case`: `test_a_project_that_is_not_a_case_is_refused` |
| 8 | Verificação alterada, faltando ou encerrada antes nunca passa | `test_judge`: `test_a_check_that_changed_is_not_used`, `test_a_check_that_is_missing_never_passes`, `test_code_that_does_not_answer_never_passes` |
| 9 | O código avaliado não escreve o resultado | `test_judge`: `test_what_the_code_prints_is_not_an_answer`, `test_the_expected_values_never_enter_the_zone` |
| 10 | Um arquivo que um comando mudou fora da lista é visto | `test_execute`: `test_a_file_that_a_command_changed_is_noticed` |
| 11 | Operação fora da regra é recusada, e aprovação alheia invalida | `test_execute`: `test_a_change_outside_the_case_is_refused`, `test_an_approval_of_somebody_else_makes_it_invalid`. `test_approvals`: `test_what_the_evaluator_does_not_know_is_not_decided` |
| 12 | Limites de memória, processos, disco e tempo | `test_environment`: `test_a_limit_that_does_not_work_is_refused`. `test_zones`: `test_memory_over_the_limit_ends_the_program_and_not_the_zone`. `test_execute`: `test_the_time_of_an_execution_has_an_end` |
| 13 | O relé repassa os mesmos bytes, e um byte trocado invalida | `test_relay`: `test_the_bytes_of_every_agent_are_passed_on_unchanged`, `test_one_byte_changed_on_the_way_makes_the_execution_invalid` |
| 14 | Falha de infraestrutura não vira sucesso nem erro do modelo | `test_execute`: `test_a_failure_of_ollama_is_not_one_of_the_model`. `test_step_trial`: `test_a_failure_of_ollama_has_no_result`, `test_what_the_machine_did_not_give_is_not_a_mistake`, `test_a_model_that_the_system_ended_lacked_memory`. `test_identity`: `test_what_nobody_could_confirm_is_no_result` |
| 15 | Um token plantado não fica em nenhum arquivo | `test_session`: `test_no_secret_of_the_machine_is_kept`. `test_relay`: `test_a_header_is_never_kept` |
| 16 | O pacote não tem o avaliador, e `--yes` não aprova nada | `test_product`: `test_the_evaluator_is_not_in_the_package`. `test_execute`: `test_yes_approves_nothing` |

Além dos 16, nada do que um modelo escreve pode parar a avaliação. `test_odd_answers` altera ao acaso as respostas
certas dos 42 casos de um passo, e tudo o que a engine aceita tem de receber uma nota.

A quarta revisão independente achou quatro defeitos que os 16 não mostravam. Cada um tem testes que falham no
código revisado:

| Defeito | Testes |
|---|---|
| Depois de outro sorteio, um passo podia mostrar um caso reservado | `test_reserved` |
| O relatório juntava resultados de configurações diferentes | `test_configurations` |
| O tempo de uma fase só era conferido entre as execuções, e não antes de cada tentativa | `test_phase_time` |
| Sem um modelo pequeno que terminasse uma tarefa, não havia relatório | `test_reference` |

A quinta revisão achou que a correção do primeiro deles não cobria uma queda do avaliador, e mais um defeito:

| Defeito | Testes |
|---|---|
| Uma tentativa cortada não dizia qual modelo tinha visto o caso, e outro sorteio podia reservá-lo | `test_exposure` |
| Uma execução tinha resultado mesmo quando ninguém conseguia confirmar qual modelo respondeu | `test_identity`, `test_witness` |

Uma execução que não vale ainda pode ter mostrado um caso. `test_interactions` confere as duas correções juntas. A
releitura destas correções achou mais um caminho para o primeiro defeito: uma sessão aberta não via um sorteio feito
depois que ela leu a lista. Agora ela lê a lista antes de cada execução, com teste em `test_exposure`.

### Achados fora das revisões

O ensaio, o CI, a repetição dos testes e a releitura do código mostraram seis defeitos anteriores à quinta revisão e
independentes do que ela pediu. Todos foram corrigidos:

| Defeito | Testes |
|---|---|
| Depois de uma queda, nenhum comando reabria a avaliação até alguém apagar pastas à mão | `test_resume`: `test_the_same_command_goes_on_after_it_was_killed`. `test_inference`, `test_session`, `test_product` e `test_publishing`, um para cada sobra |
| Um Git recente continua trabalhando no repositório depois do commit, e isso podia contar como uma alteração que ninguém aprovou | `test_case`: `test_git_leaves_nothing_at_work_behind_it` |
| O relé guardava mais do que os 200 pedidos recusados que são o limite, quando muitos chegavam juntos | `test_relay`: `test_the_limit_is_the_same_for_requests_that_come_together`, `test_a_flood_of_refused_requests_does_not_hide_the_calls_of_the_engine` |
| Depois de 200 pedidos recusados do código avaliado, um recusado da própria engine não ficava no registro, e a execução valia | `test_relay`: `test_a_flood_does_not_hide_that_the_engine_was_refused`, `test_who_says_it_is_the_engine_has_a_limit_too` |
| O que o relé deixa passar sem ir ao modelo, como o pedido da versão, não tinha limite. Com 2.000 desses pedidos, ele levava mais 33 segundos para parar | `test_relay`: `test_what_is_let_through_without_going_to_the_model_has_a_limit_too` |
| Um `pack` cortado deixava um arquivo incompleto com o nome final | `test_publishing`: `test_a_package_that_was_cut_does_not_look_like_a_whole_one` |

Só o último foi corrigido depois desta F0, e ela continua valendo: guardar o pacote não faz parte da versão do
avaliador. Dos três do relé, o primeiro fazia um teste falhar por acaso. Com a máquina sobrecarregada de propósito,
foram 7 falhas em 94 rodadas antes da correção e nenhuma em 94 depois.

## 3. Como o plano foi lido

O plano não chega a todos os detalhes. As escolhas abaixo são da implementação. Nenhuma contraria o plano, e a
revisão deve conferir se são as certas.

### Quando a resposta de um passo está certa

| Agente | Está certa quando |
|---|---|
| Planner | O plano cita todos os arquivos necessários e nenhum que não existe |
| Executor | A alteração é aplicada pelas regras do DocGen, só toca o que o caso permite e passa nas verificações ocultas |
| Reviewer | Com defeito plantado, um achado aponta o arquivo certo e fala do defeito. Sem defeito, nenhum achado é grave |
| Debugger | A causa e o arquivo estão certos, e a correção, pedida ao Executor com o mesmo modelo, faz os testes passarem |
| Documenter | Quando há o que documentar, só o README muda e diz o que o caso espera. Quando não há, nada muda |
| Memory Agent | Uma pessoa decide. As notas ficam na pasta privada |

- "Fala do defeito" e "a causa está certa" são conferidos pelas palavras que cada caso lista. Um modelo pode
  acertar com outras palavras e ser contado como erro. Por isso as respostas ficam guardadas, e a lista de um caso
  de passo precisa ser relida com as primeiras respostas reais.
- Pedir uma ferramenta não conta como certo, porque os arquivos necessários já estão no pedido.
- Um passo tem 15 minutos. O que para por tempo ou por falta de memória não é certo, e a origem é o hardware.

### O resto

- **Os dois casos da F1** são os primeiros da ordem do sorteio, para ninguém os escolher.
- **O README pode mudar em toda tarefa que muda código**, porque o Documenter do DocGen escreve documentação.
- **Um modelo que não carrega** só conta como limite do hardware na segunda vez seguida. O mesmo vale para um que o
  Linux encerrou por falta de memória no meio de uma resposta: o Ollama só diz que ele parou, e o motivo vem da
  zona. Um Ollama ocupado ou um modelo que não foi baixado são interrupções.
- **Nos últimos 10 segundos do teto de 60 minutos, nada mais é decidido.** A resposta do avaliador poderia não
  chegar ao DocGen, e a execução ficaria inválida. Ela termina por tempo, como já ia acontecer. Uma tarefa que
  acaba nesses segundos conta.
- **O avaliador repete três regras do DocGen:** quais respostas de um modelo são válidas, como a alteração de um
  passo é aplicada e como um diff é lido. As três foram comparadas com o código do próprio DocGen, em 2,9 milhões
  de respostas, 400 mil alterações e 700 mil diffs feitos ao acaso. Ficou só uma diferença: aqui, um nome grande
  demais para o disco é recusado antes de o arquivo ser escrito. O CI repete a comparação com menos exemplos. Se a
  B8.2 mudar uma das três, o teste falha até a cópia mudar junto, e a F0 tem de passar de novo.
- **O Ollama tem até 10 GiB de memória e 4 processadores.** Chega para modelos de 8B, os maiores da B8.1. Um de
  30B pede mais, e mudar o limite muda o avaliador: a F0 tem de passar de novo.
- **Corrigir uma verificação oculta não cria outra avaliação.** O caso é validado outra vez, todas as execuções
  dele são julgadas de novo, e o julgamento anterior continua no registro. Mudar o pedido ou o repositório cria
  outro caso.
- **O DocGen é identificado pelo último commit que mudou o produto.** Publicar resultados ou mudar documentos não
  obriga a medir de novo.
- **Uma configuração é o que a seção 4 do plano lista:** o commit do DocGen, o digest do modelo, os parâmetros e a
  linha. O processador fica de fora, porque o plano mantém as taxas juntas e separa os tempos. Só CPU, GPU e uso
  misto são resultados separados ([detalhes](../../docgen-ai/evaluation/README.md#o-que-identifica-um-resultado)).
- **O tempo de uma fase é um só na avaliação.** Trocar a versão do modelo ou do DocGen não zera a conta. Entram
  todas as tentativas, e a que foi cortada junto com o avaliador conta até o último sinal que deixou
  ([detalhes](../../docgen-ai/evaluation/README.md#o-tempo-de-uma-fase)).
- **Qual modelo respondeu faz parte do que uma execução tem de conferir.** Se foi outro, ela é inválida, como com um
  estado inicial que não confere (seção 6.4). Se ninguém consegue saber, é interrompida, como quando o Ollama cai: o
  critério 14 diz que uma falha de infraestrutura não é sucesso nem erro do modelo
  ([detalhes](../../docgen-ai/evaluation/README.md#qual-modelo-respondeu)).
- **Ter visto um caso não depende de ter um resultado.** A regra dos reservados (seção 5.3) vale para toda tentativa
  em que um modelo real recebeu o pedido, e para aquelas em que ninguém sabe dizer se recebeu
  ([detalhes](../../docgen-ai/evaluation/README.md#o-que-um-modelo-já-viu)).
- **O modelo de referência é o que a seção 4 do plano diz:** o modelo pequeno com o melhor resultado na triagem. Por
  isso um médio não entra no lugar dele, nem um pequeno sem nenhum resultado
  ([detalhes](../../docgen-ai/evaluation/README.md#o-modelo-de-referência)).

### O que o plano não resolve

Nestas três situações, a F3 não começa e o relatório diz o motivo. Uma regra para elas seria uma mudança de método,
então, se uma acontecer, quem decide é o autor:

- nenhum modelo pequeno termina uma tarefa neste hardware, ou os que seguem ficam sem nenhum resultado;
- os melhores empatam em tarefas certas e em conformidade, e não têm um caso com tempo no mesmo processador;
- a triagem de um modelo rodou em parte na placa de vídeo e em parte não.

## 4. Os casos reservados

- **Sorteio:** dentro de cada grupo, com a semente `5127c68d…d27064`, que é o hash dos 12 casos. Qualquer pessoa
  pode repeti-lo com `draw`.
- **Ainda é provisório.** Quem escreveu o avaliador também escreveu os 12 casos, então a reserva é mais fraca do
  que a recomendada na decisão 8. Antes da F1, o autor escolhe:
  - **sortear de novo** com uma semente dele (`draw --again --seed …`). As oito tarefas de desenvolvimento deram
    origem a casos de um passo, então qualquer outra divisão reserva pelo menos uma delas. Das 100 divisões
    possíveis, só a atual serve com os passos de hoje. Nas outras, é preciso refazer de 2 a 21 dos 42 (mediana de
    12) e rodar a F0 de novo. Até lá o avaliador recusa o sorteio e não muda a lista
    ([passo a passo](../../docgen-ai/evaluation/README.md#sortear-de-novo));
  - **escrever os quatro.** Os passos de hoje continuam valendo, mas casos novos pedem outra F0. O avaliador
    também precisa mudar antes, porque hoje os reservados só saem de um sorteio entre os 12. E, se o conteúdo ficar
    com ele até o fim da B8.2, como o plano prevê, falta aceitar um caso que está na lista e não no repositório.
- **O nome dos quatro está em `cases/frozen.json`,** porque o avaliador precisa dele para recusá-los. Os comandos e
  o relatório só mostram quantos são e de que grupo.

## 5. O que a F0 não mostra

- **Nenhum modelo real.** As respostas foram escritas à mão. A F0 prova que o avaliador separa o certo do errado, e
  não que algum modelo acerta.
- **O Ollama de verdade ainda não foi iniciado pelo avaliador,** nem sem modelo. O simulado roda na mesma zona,
  responde pela mesma API e imita o que se sabe do verdadeiro, como só descarregar um modelo depois de dizer que
  sim. Com o verdadeiro, o primeiro comando deve ser `check`, que não mede nada.
- **A identidade vista de fora.** As respostas do Ollama não dizem qual modelo foi. As duas listas dele, lidas antes e
  depois de cada resposta, são o que ele oferece, e há uma troca que elas não mostram
  ([limites](../../docgen-ai/evaluation/README.md#qual-modelo-respondeu)). As regras vêm do código da versão 0.40.25,
  e o simulado as imita. Falta ver o verdadeiro responder.
- **Uma placa de vídeo.** A zona do provedor não dá acesso a nenhuma, porque a máquina de nuvem da B8.1 só tem
  processador. Medir com uma pede a versão para o computador do autor, adiada na seção 9.4 do plano.
- **Continuar em outra máquina** foi testado com duas pastas da mesma máquina.
- **As horas de cada fase** ainda são as estimativas do plano.
- **Os grupos de controle do Linux** têm duas versões. A F0 rodou na primeira, e o CI usa a segunda.

## 6. Como repetir

A F0 inteira, numa pasta nova, de `docgen-ai/evaluation/`:

```bash
sudo --preserve-env=PATH ../.venv/bin/python -m docgen_eval --simulated --folder /var/tmp/docgen-f0 f0
```

Precisa de Linux, root, Java 21, Node e do ambiente do `uv sync`. Constrói o DocGen do commit e leva cerca de
20 minutos em 4 núcleos. `report`, com as mesmas opções, mostra as tabelas desta página. As do registro
publicado saem sem rodar nada:

```bash
sudo --preserve-env=PATH ../.venv/bin/python -m docgen_eval --simulated report --published
```

## 7. O que falta para concluir a B8.1

| O quê | De quem depende |
|---|---|
| A revisão independente destas correções | Revisão |
| Decisão 8: quem cuida dos quatro reservados. Um sorteio novo ou casos novos pedem outra F0 | Autor, antes da F1 |
| Decisão 11: o ambiente de nuvem alcançar a biblioteca do Ollama | Autor, antes da F1 |
| Baixar os modelos e rodar o `check` com o Ollama verdadeiro | Depois das duas decisões |
| F1 a F4 com modelos reais: 9 a 13 horas de máquina, pela estimativa do plano | Depois do `check` |
| Dar nota às respostas do Memory Agent e reler as listas de palavras com as primeiras respostas reais | Uma pessoa |
| Escrever o mapa das falhas e conferir as condições da seção 11.3 do plano para a B8.2 | Depois da F4, com a aprovação do autor |
