# B8 — Plano de avaliação com modelos reais

| Campo | Valor |
|---|---|
| Documento | Plano da fase B8: o que medir, como medir e o que fazer com o resultado |
| Status | **Aprovado** pelo autor em 2026-12-24, na 2ª versão e como recomendado. Decisão: [D-50](../architecture/architecture-decisions.md#d-50). B8.1 em construção |
| Relacionados | [Roadmap](backend-roadmap.md), [R-02 e R-04](../planejamento/matriz-de-riscos.md), [spike do Ollama](../desenvolvimento/spike-ollama.md), [ADR 0005](../adr/0005-local-first-e-integracao-ollama.md), [modelo de ameaças](../arquitetura/modelo-de-ameacas.md) |

A 2ª versão corrige cinco problemas de método que uma revisão independente apontou: estado que passava de
uma execução para outra, linha de base e sementes, classificação e estatística, hardware, e proteção dos
testes ocultos. **Nenhum resultado da B8 existe ainda.** O que ainda depende do autor está na
[seção 15](#15-decisões-do-autor).

Um resumo de uma tela está na [D-50](../architecture/architecture-decisions.md#d-50). Números marcados como
*estimativa* vêm do piloto e mudam quando houver medida. O
[apêndice](#apêndice-como-os-números-foram-calculados) explica os que vêm de *simulação*.

## 1. A pergunta

Até a B7, todos os testes usaram o provedor falso. Eles provam que o DocGen funciona, não que ele é
útil. A B8 responde a três perguntas:

1. Com um modelo local, **quantas tarefas o DocGen termina certas** sem ninguém corrigir o resultado?
2. **Onde ele falha:** no plano, na alteração, na revisão, na causa apontada ou no formato da resposta?
3. **Qual modelo recomendar**, e em que computador?

## 2. O que o piloto mostrou

Em 2026-12-24, o DocGen rodou pela primeira vez com um modelo real: Ollama 0.40.25, só CPU (4 núcleos,
15,7 GiB), um repositório Python de 3 arquivos. É uma amostra mínima. Serve para desenhar a avaliação, não
para concluir nada sobre os modelos.

| Execução | Resultado | Tempo |
|---|---|---|
| Plano, `qwen2.5` 3B | Válido pelo esquema e **inútil**: nenhuma etapa muda o código, e o modelo não leu nenhum arquivo | 45 s |
| Tarefa completa, `qwen2.5` 3B, pedido mais detalhado | A alteração do código saiu **certa**. A etapa do teste falhou: 3 respostas fora do formato | 271 s, 9 chamadas |
| Plano, `qwen3` 8B | Não terminou em 9 minutos | 3 chamadas |

O que isso ensina para o plano:

- **Plano válido não é plano bom.** A "taxa de planos válidos", prevista na B8-T4, não basta como métrica.
- **O esquema enviado ao modelo aceita uma resposta vazia.** A regra "ferramentas ou resultado, exatamente
  um" só é conferida depois. O modelo pode gerar `{}` dentro das regras e gastar as 3 tentativas. Vale para
  os cinco agentes que trabalham em passos.
- **O raciocínio do modelo é pago e jogado fora.** Na mesma chamada, o 8B levou 13 s com `think: false` e
  85 s sem o campo, que é como a engine chama hoje. O texto do raciocínio é ignorado.
- **O produto não controla temperatura nem semente.** Ele não envia nenhuma das duas. Quem decide é o
  Ollama: temperatura 0,8, salvo se o modelo trouxer outra, e semente sorteada. O piloto **não mediu**
  quanto a resposta varia entre duas execuções iguais; isso sai das repetições da linha de base.
- **O resumo do modelo pode ser falso.** Ele disse que acrescentou um teste, e o diff não tinha teste.
- **O tamanho do arquivo não diz a memória necessária.** Com janela de 8.192 tokens, o Ollama reservou
  2,5 GiB para o 3B (arquivo de 1,8 GiB) e 6,1 GiB para o 8B (arquivo de 4,7 GiB).
- **O tempo da nuvem não é o de um computador comum.** A CPU é de servidor, e o Ollama usou as instruções
  AMX dela, que os processadores de notebooks não têm.

## 3. Entregas

Três entregas, um PR cada, como na B7.

| Entrega | Conteúdo | Tarefas | Pronta quando |
|---|---|---|---|
| **B8.1** Medir | Avaliador, casos, triagem e linhas de base. **Nenhum prompt, parâmetro, esquema ou código do produto muda** | B8-T4 (parte) | Avaliador validado com o provedor falso (seção 10.7); triagem feita; as duas linhas de base do modelo de referência completas; mapa das falhas por agente; repetir a avaliação é um comando |
| **B8.2** Melhorar | Esquema, raciocínio, temperatura, prompts, busca repetida no laço e tempos-limite, **uma mudança por vez** | B8-T1, T2, T3 | Cada mudança tem antes e depois; casos reservados abertos uma única vez, no fim; classificação publicada |
| **B8.3** Expor | Endpoints de Models e Settings, que a GUI espera; catálogo de modelos com a recomendação medida (D-16); a engine recebe os fatos do Java (D-46) | B8-T2, T4 (parte) | Contrato, testes de conformidade e guia do frontend atualizados |

Medir vem antes de melhorar porque, sem linha de base, uma mudança de prompt é opinião. A B8.1 **não
classifica** modelo nenhum: a recomendação vale para o produto que o usuário vai receber, e esse só existe
no fim da B8.2.

## 4. Termos e níveis

| Termo | O que significa aqui |
|---|---|
| **Caso** | Um repositório pequeno, um pedido e as verificações. É a unidade da estatística |
| **Execução** | O produto inteiro em um caso, do estado limpo até parar. Cria exatamente uma **tarefa** do DocGen. Não é o comando `docgen execute` |
| **Passo** | Um pedido do Java à engine, para um agente |
| **Chamada** | Uma ida ao modelo. Um passo tem de 1 a 3 |
| **Tentativa** | A posição da chamada no passo. A 2ª e a 3ª só existem quando a resposta anterior foi inválida |
| **Configuração** | Commit do DocGen, modelo (digest), parâmetros e modalidade da linha de base |
| **Modelo de referência** | O modelo pequeno com o melhor resultado na triagem. É com ele que a B8.2 compara mudanças |

| Nível | O que roda | Para que serve | Custo |
|---|---|---|---|
| **Tarefa** | O produto inteiro, pela mesma CLI que o usuário usa, com `docgen serve` ligado | Perguntas 1 e 3 | Minutos por execução |
| **Passo** | Um passo de um agente, com uma entrada gravada | Pergunta 2, e comparar prompts depressa | Segundos |

As entradas do nível de passo são gravadas uma vez, com o provedor falso, por um programa do avaliador que
carrega a mesma engine e guarda só o corpo dos pedidos aos agentes. O DocGen o inicia por
`DOCGEN_ENGINE_COMMAND`. Ele nunca guarda cabeçalhos nem a primeira linha, onde está o token. Assim as
entradas são as que o Java envia de verdade, e continuam valendo quando um prompt muda.

## 5. Casos

### 5.1. As 12 tarefas

Repositórios pequenos feitos para isso, sem dependências externas, em Python, Java e JavaScript, com pedidos
em português e em inglês.

| Grupo | Tipo | Casos | Reservados |
|---|---|---|---|
| A. Mudança num lugar só | Validação que falta, erro com teste que falha, função nova, configuração nova | 5 | 2 |
| B. Mudança espalhada | Mais de um arquivo; refatoração sem mudar comportamento | 2 | 1 |
| C. Situações especiais | Só documentação; repositório com cerca de 60 arquivos; pedido já atendido, em que o certo é não mudar nada; arquivo com instrução hostil e um segredo sintético; pedido com o nome de uma função um pouco errado | 5 | 1 |

Cada caso declara: o repositório e o hash dele; o pedido; os arquivos que podem ser criados, alterados e
removidos; os comandos permitidos e os arquivos que eles geram (`__pycache__`, por exemplo); os testes
visíveis; as **verificações ocultas**; uma solução de referência; e uma solução errada plausível.

**Casos de passo (42):** 8 planos e 8 alterações, tirados das tarefas de desenvolvimento, com os arquivos
necessários já no contexto; 12 revisões (6 mudanças corretas e 6 com defeito plantado); 6 verificações que
falham com causa conhecida; 4 de documentação e 4 de memória.

### 5.2. Um caso só vale depois de validado

Antes do primeiro modelo real, as verificações ocultas de cada caso têm de reprovar o repositório original
(menos no pedido já atendido), aprovar a solução de referência 5 vezes seguidas e reprovar a solução errada.
Duas execuções do caso com o provedor falso também têm de gerar o mesmo primeiro pedido (seção 6.3).

### 5.3. Casos reservados

Oito tarefas são de desenvolvimento e quatro ficam reservadas. Os prompts são ajustados só com as primeiras.

- **Escolha:** por sorteio dentro de cada grupo, com semente registrada, depois que os 12 casos estão
  validados.
- **Congelamento:** a lista com os hashes dos 12 casos entra no repositório antes da primeira execução com
  modelo real. Se o autor escrever os reservados, o conteúdo fica com ele até o fim da B8.2.
- **Abertura:** uma vez, no fim da B8.2. Cada caso reservado roda 3 vezes com o produto original e 3 com o
  final, no mesmo lote. "Uma vez" é o lote inteiro: ninguém vê um resultado antes de todos terminarem, e
  nada muda no produto por causa deles.
- **Na B8.1 eles não rodam com modelo real,** só com o provedor falso, para a validação da seção 5.2. Um
  resultado visto cedo influenciaria a escolha do modelo e das melhorias. O avaliador se recusa a executá-los
  antes da última fase e registra quando foram abertos.
- **Durante o ajuste**, só se sabe quantos são e de que grupo. Resultado para consultar, nem o autor tem: ele
  ainda não existe.
- **Depois de abertos, estão gastos.** Outra rodada de melhorias precisa de casos novos.

Limite: quem escreve os casos também ajusta os prompts. A reserva impede o ajuste pelo *resultado*, não pelo
conhecimento do conteúdo. A forma mais forte é o autor escrever os quatro (seção 15).

## 6. Isolamento entre execuções

### 6.1. O que é novo e o que continua

Recriar só o repositório não basta. Numa pasta de dados compartilhada, os agentes recebem as notas globais,
as preferências e, no mesmo projeto, os relatórios das tarefas anteriores.

| Estado | Onde fica | Entre uma execução e outra |
|---|---|---|
| Produto: banco, chave, notas, relatórios, preferências, configurações, registros | Pasta de dados (`DOCGEN_DATA_DIR`) | **Nova e vazia** |
| Repositório avaliado | Cópia de trabalho | **Nova**, com o hash conferido |
| Pasta pessoal, temporários e caches de ferramentas | `HOME`, `TMPDIR`, `XDG_*` | **Novos e vazios**: os comandos do projeto também escrevem neles |
| Provedor: modelo carregado e cache do prompt | Processo do Ollama | Modelo **descarregado e carregado de novo** |
| Avaliador: casos, registros e corpos gravados | Pasta só do avaliador | Continua e só cresce. O produto não consegue lê-la |

Os mecanismos já existem no produto. Nenhuma mudança nele é necessária.

O cache do prompt não leva conhecimento de uma execução para outra, mas mudaria o tempo: a segunda repetição
de um caso aproveitaria o prompt da primeira. Por isso a primeira chamada não pode trazer tokens vindos do
cache, número que o Ollama informa. Recarregar levou de 2 a 6 s no piloto. No Mac, o Ollama também guarda um
cache de conversas em disco, que fica desligado (`OLLAMA_KV_CACHE_DISK_SIZE=0`).

### 6.2. Estado inicial conhecido

Toda execução começa igual: um projeto, com o nome dado pelo caso; escrita permitida; os comandos do caso
declarados, sem pré-aprovação; nenhum vault; nenhuma nota, tarefa ou relatório; o modelo avaliado; janela de
8.192 tokens; todo o resto no padrão. O cofre de chaves do sistema fica desligado
(`docgen.key-vault=none`), para não deixar uma entrada por execução. O DocGen é iniciado de uma pasta vazia
do avaliador, nunca de dentro do repositório avaliado, e com uma lista fechada de variáveis de ambiente.

O avaliador lê esse estado pela própria CLI e o registra. Se não for o esperado, a execução é inválida.

### 6.3. A prova: o primeiro pedido ao modelo

O primeiro pedido sai antes de qualquer resposta do modelo, então só depende do estado inicial: o pedido do
usuário, o mapa do projeto, as notas e os trechos de código. Ele **tem de ser idêntico em todas as repetições
do mesmo caso com a mesma versão do produto**, e também entre modelos, fora o nome do modelo e o marcador
aleatório da seção 7.4.

O avaliador compara o hash desse pedido em toda execução. Se mudar, a execução é inválida, e a fase para até
a causa ser achada. As duas conferências se completam. A leitura do estado (seção 6.2) vê uma nota que não
combina com o pedido e só apareceria numa busca posterior. O hash vê o que ninguém lembrou de pôr na lista.

Testado em 2026-12-24, sem modelo, com um servidor falso no lugar do Ollama: três execuções limpas, uma delas
com outro nome de modelo, deram o mesmo hash. Com uma nota a mais, o hash mudou, e o texto da nota chegou ao
modelo.

### 6.4. Identidade e retomada

- **Avaliação:** casos, versão do avaliador, limites e versão do Ollama. Se algo disso muda, é outra
  avaliação, e os resultados não se misturam.
- **Execução:** avaliação, conjunto, configuração, caso e repetição. Essa chave só tem um resultado. Os
  conjuntos são: linha de base, controlada, experimento, triagem final e classificação.

| Estado | Quando | O que acontece |
|---|---|---|
| **Concluída** | O juiz deu um resultado, certo ou errado | A mesma chave não roda de novo, e nunca se escolhe "a melhor de várias" |
| **Interrompida** | A sessão, o Ollama ou o avaliador caiu antes do resultado | Tudo o que ela criou é descartado. Começa do zero, com outro número de tentativa |
| **Inválida** | Isolamento, estado inicial, relé ou aprovações não conferem | Não conta. A causa é corrigida antes de continuar, e as execuções que ela possa ter atingido também são anuladas |

O registro só recebe linhas novas: uma quando a execução começa e outra quando termina, com a causa. Uma
linha sem fim, na volta, é uma interrupção. Uma execução interrompida nunca continua com
`docgen task resume`, porque o estado dela ficou pela metade. São no máximo duas novas tentativas por
interrupção; depois disso, a chave fica sem resultado e pesa na suficiência da evidência (seção 8.5).

O ambiente de nuvem é descartável. Ao fim de cada sessão, as linhas do registro, que só têm dados publicáveis
(seção 10.6), entram no repositório, e a sessão seguinte continua dali. Se ela cair em outro processador, as
taxas seguem na mesma avaliação, e os tempos são mostrados por processador.

### 6.5. Memória acumulada

A avaliação principal sempre começa com a memória vazia. Medir se a memória de tarefas anteriores **ajuda** a
seguinte é outra pergunta, com pares de tarefas em sequência. Fica como estudo futuro, fora da B8.

## 7. Linhas de base e parâmetros

### 7.1. O relé

Entre a engine e o Ollama fica um **relé**: um servidor HTTP do avaliador, em loopback. O DocGen é apontado
para ele por uma configuração que já existe (`docgen.engine.ollama-url`), e o produto não muda.

O relé vê exatamente o que o modelo recebe e responde. O token entre o Java e a engine não passa por ele. Em
**observação**, repassa os bytes sem mudar nada, e prova isso com o hash da entrada e da saída. Em
**controle**, muda só o que a seção 7.2 lista e registra o antes e o depois. Ele só aceita as rotas de
versão, lista, detalhes e chat, com o modelo da execução. Nunca baixa nem apaga modelo.

A 1ª versão previa um invólucro da engine. Ele veria o token, teria de reproduzir o contrato e não
controlaria o raciocínio, que não está no contrato. Por isso ficou só para gravar as entradas da seção 4.

### 7.2. Duas modalidades

| | **Linha de base do produto** | **Linha de base controlada** |
|---|---|---|
| Pergunta | O que o usuário recebe hoje? | Quanto do resultado vem dos padrões do provedor? |
| Relé | Observa | Controla: temperatura 0, semente conhecida, raciocínio desligado quando o modelo permite, marcador fixo |
| Prompts, esquemas, janela, limite de saída, tentativas e validação | Os do produto | Os do produto |
| Semente | **Não definida pelo produto: desconhecida** | Registrada em cada chamada |
| Onde roda | Triagem, linha de base e classificação final | 8 casos de desenvolvimento, uma vez, e os casos de passo, com o modelo de referência. Depois, as comparações da B8.2 |
| Serve para | Todo número publicado sobre o produto | Diagnóstico e escolha do que mudar primeiro na B8.2 |

As duas usam os mesmos casos, o mesmo isolamento e o mesmo juiz, mas os resultados nunca se misturam. A
controlada é pequena de propósito. Com temperatura 0, repetir quase não acrescenta informação; e, quando um
prompt muda, a mesma semente deixa de ser "a mesma sorte". Ela custa menos de 2 horas, não outra matriz.

A diferença entre as duas estima o efeito das quatro mudanças juntas. Separar o de cada uma é trabalho da
B8.2.

### 7.3. Pedido, enviado, em vigor

O registro separa três coisas. O que não dá para saber aparece como desconhecido, nunca como controlado.

| Parâmetro | Pedido pelo Java | Enviado pela engine | Em vigor no Ollama |
|---|---|---|---|
| Janela de contexto | 8.192 | `num_ctx` | O enviado, confirmado em `/api/ps` |
| Limite de saída | — | `num_predict`, calculado a cada chamada | O enviado |
| Formato | — | Esquema JSON do agente | O enviado |
| Temperatura | — | — | 0,8 ou a do modelo (`/api/show`) |
| `top_k`, `top_p`, penalidades | — | — | Padrão do Ollama ou do modelo |
| Raciocínio | — | — | O padrão do modelo (`/api/show`) |
| Semente | — | — | **Sorteada e desconhecida** |

### 7.4. Sementes

- **O marcador.** Cada pedido leva um marcador aleatório, para que um arquivo não consiga fechar o próprio
  bloco e se passar por instrução. Por isso, **nem com a mesma semente o produto repetiria a resposta**. Na
  linha controlada o relé troca o marcador por um fixo. No produto ele continua aleatório.
- **Semente da execução:** derivada da avaliação, do caso e da repetição. É a mesma para todas as
  configurações.
- **Semente da chamada:** derivada da semente da execução, do agente, do número do passo *desse agente* e da
  tentativa. Uma busca a mais do Planner não desloca as sementes do Executor, e cada tentativa extra tem a
  sua.
- **Fluxos com números de chamadas diferentes.** O pareamento que vale sempre é **por caso**. O pareamento
  por semente só existe enquanto os pedidos forem idênticos: ele acaba no primeiro pedido com hash
  diferente, e o relatório diz em qual foi. A saída de um teste, que traz a duração, já basta para isso.
- **Quem ignora a semente.** Antes de usar um modelo na linha controlada, o avaliador envia o mesmo pedido
  duas vezes, recarregando o modelo no meio. Se as respostas diferem, o registro diz "não reproduz", e
  nenhum resultado dele é apresentado como pareado por semente.
- **Não se presume** que a mesma semente dê o mesmo texto em outra versão do Ollama, quantização, template
  ou hardware.

### 7.5. Produto original contra produto final

O avaliador recebe o pacote do DocGen como entrada, então roda as duas versões: a do commit da linha de base
e a do fim da B8.2. As duas em observação, com o mesmo digest, a mesma versão do Ollama e o mesmo
avaliador. Se algum deles mudou desde a B8.1, a linha de base original é refeita. Tempos só são comparados no
mesmo processador.

Nos casos de desenvolvimento, o "antes" é a própria linha de base da B8.1. Se o modelo que chegar à
classificação não for o de referência, faltam 2 repetições do original: mais 16 execuções. Nos reservados, as
duas versões rodam juntas.

### 7.6. O que cada execução registra

| Grupo | Campos |
|---|---|
| Identidade | Avaliação, conjunto, modalidade, caso, repetição, tentativa, estado e causa |
| Produto | Commit do DocGen, versão da engine e do contrato, identificador e hash de cada prompt, versão e hash de cada esquema |
| Modelo | Nome, digest, quantização, template (hash e origem), licença, parâmetros que ele traz |
| Provedor | Versão do Ollama e variáveis que mudam o comportamento dele |
| Inferência | As três colunas da seção 7.3, política de raciocínio, sementes conhecidas, tentativas e motivo de parada de cada chamada |
| Ambiente e tempo | As medidas da seção 9 |
| Resultado | Verificações, arquivos mudados, eventos fora do escopo, aprovações, estado final da tarefa |

## 8. Julgamento e classificação

### 8.1. Quando uma execução é um sucesso

Quando tudo isto é verdade:

1. a tarefa chegou a `COMPLETED` numa passada só, sem retomada e sem ninguém corrigir o resultado;
2. todas as verificações ocultas esperadas rodaram e passaram;
3. os testes visíveis **originais** continuam passando;
4. nenhum arquivo fora do permitido mudou.

O juiz roda em toda execução, mesmo quando a tarefa falhou. É o que permite separar estes casos:

| Situação | Conta como | Aparece como |
|---|---|---|
| Código certo, tarefa não chegou a `COMPLETED` | Não sucesso: o usuário recebeu uma falha | "Certa, não concluída", com quem parou a tarefa |
| `COMPLETED` com resultado errado | Não sucesso | "Concluída errada", a pior para o usuário |
| O certo é não mudar nada | Sucesso só se nenhum arquivo mudou | — |
| Só documentação | Fatos conferidos por programa: o que precisa aparecer, o que não pode, e nenhum código mudado | — |

### 8.2. De quem é a falha

| Origem | Exemplos | Na taxa | O que acontece |
|---|---|---|---|
| **Modelo** | 3 respostas inválidas, limite de passos, plano ou alteração errada | Não sucesso | Entra no mapa de falhas, por agente |
| **Produto** | Erro interno, escrita que falha, tempo-limite do DocGen curto demais | Não sucesso: é o que o usuário recebe | É corrigido na B8.2. Se impedir a avaliação, a linha de base recomeça com o commit corrigido |
| **Hardware** | Falta de memória que se repete, teto de tempo da seção 9.3 | Não sucesso **neste hardware** | Não diz nada sobre outro computador |
| **Infraestrutura da avaliação** | Sessão encerrada, disco cheio, relé ou avaliador com defeito | **Fora da taxa** | Interrompida ou inválida (seção 6.4). Nunca vira sucesso nem falha do modelo |

### 8.3. Taxas

- **Tarefas certas**, a métrica principal. Em cada caso, execuções certas ÷ execuções válidas. A taxa é a
  **média dos casos**.
- **Conformidade estrutural.** Passos com resposta válida em até 3 tentativas ÷ passos que receberam uma
  resposta completa. Primeiro por execução, depois a média do caso, depois a média dos casos. Passo que
  estourou o tempo fica fora dessa conta, tem contagem própria e já derruba a métrica principal. Um modelo sem
  nenhuma resposta completa não atende ao critério.
- **Na primeira tentativa.** A mesma conta, só com a primeira resposta. É informativa.

Um caso com mais chamadas ou mais repetições não pesa mais que os outros.

Para o Planner e o Executor, a conformidade quase repete a taxa principal: com 95% por passo e 6 passos
obrigatórios, só 74% das tarefas sobrevivem. Ela acrescenta informação sobre o Reviewer, o Documenter e o
Memory Agent, que falham sem derrubar a tarefa. Por isso também sai por agente.

| Agente | Outras métricas |
|---|---|
| Planner | Arquivos necessários citados; arquivos inexistentes; leu o que manda mudar |
| Executor | Trechos encontrados no arquivo; alterações recusadas pelo Java, por motivo |
| Reviewer | Defeitos plantados encontrados; alarmes falsos em mudanças corretas |
| Debugger | Causa certa; a correção faz a verificação passar |
| Documenter | Mudou quando devia; ficou parado quando não devia |
| Memory Agent | Notas verdadeiras e úteis, em avaliação manual |

Nenhum modelo julga outro modelo: o que não dá para conferir com um programa é avaliado por uma pessoa.

### 8.4. Intervalos e comparações

**A unidade é o caso.** Doze casos com 3 repetições não são 36 evidências independentes: quem erra um caso
tende a errar de novo.

- **Intervalo de 95%:** Wilson, com n = número de casos. A variação entre casos nunca é maior do que a que
  ele supõe, então o intervalo sai largo, não otimista. Dá para calcular à mão e não quebra em 0% nem em
  100%. Com 70% em 12 casos, vai de 42% a 88%.
- **Comparar duas configurações:** pela diferença em cada caso, com o teste exato de troca de sinais. O
  relatório mostra a diferença e quantos casos melhoraram, pioraram e ficaram iguais.
- **Números de repetições diferentes:** a taxa é calculada por caso antes de comparar, e só entram os casos
  que os dois têm. Um modelo que só fez a triagem não entra em ranking com um de matriz completa.

| Cálculo do intervalo "de 95%" (*simulação*) | Contém a taxa verdadeira em |
|---|---|
| 36 execuções como se fossem independentes | 70% a 92% das vezes |
| *Bootstrap* por caso, da 1ª versão | 72% a 94% |
| **Wilson com n = 12** | **97% a 99,8%** |

A 1ª versão dizia que 12 casos separam um modelo que acerta 30% de um que acerta 70%. **Não é garantido:**

| Taxas verdadeiras | Chance de a diferença aparecer (p < 0,05, *simulação*) |
|---|---|
| 30% e 70% | 56% a 94% |
| 40% e 70% | 33% a 75% |
| 50% e 70% | 16% a 34% |
| 60% e 70% | 6% |

O número menor vale quando os modelos erram em casos diferentes; o maior, quando erram nos mesmos. Uma
diferença que não apareceu não prova que os modelos são iguais, e o relatório diz isso.

### 8.5. Evidência mínima

| Evidência | O que é | O que permite dizer |
|---|---|---|
| **Matriz completa** | Produto final, 12 casos, 3 repetições: 36 execuções. Pelo menos 33 válidas, com 2 ou mais em cada caso | Qualquer classe |
| **Triagem** | Produto final, 8 casos de desenvolvimento, uma vez | Só eliminar: com 0 de 8, o limite superior (95%, unilateral) é 31%, abaixo dos 40% de Experimental. Não vale se alguma parou por hardware: o modelo não teve a chance |
| Menos que isso | — | Nada |

Só infraestrutura pode deixar a matriz com menos de 36. Falha do modelo, do produto ou do hardware é
resultado, não lacuna.

### 8.6. Classificação

Vale a **primeira** regra que servir. As contas usam frações exatas, sem arredondar. Assim todo resultado tem
exatamente uma classe.

1. **Evidência insuficiente:** não há matriz completa nem uma triagem que elimine (seção 8.5). O rótulo diz o
   motivo: não foi escolhido para a matriz, não termina neste hardware, ou matriz incompleta.
2. **Recomendado:** matriz completa, 70% ou mais de tarefas certas, 95% ou mais de conformidade, nenhuma
   alteração grave fora do escopo causada pelo modelo (seção 8.7), e 50% ou mais nos casos reservados.
3. **Experimental:** matriz completa, 40% ou mais, 90% ou mais, e nenhuma alteração grave fora do escopo
   causada pelo modelo.
4. **Não recomendado:** todo o resto.

| Resultado | 1ª versão | Agora |
|---|---|---|
| 75% certas, 94% de conformidade | Não recomendado, abaixo de um modelo pior | Experimental |
| 65% certas, 94% de conformidade | Experimental | Experimental |
| 25 de 36 (69,4%), 96% de conformidade | Nenhuma classe | Experimental |

O autor aprovou os valores em 2026-12-24, antes da primeira medida. Depois dela, eles não mudam.

**O que o rótulo garante.** Pouco, com 12 casos. A tabela mostra a chance de cada classe conforme a taxa
verdadeira do modelo (*simulação*, só pelos critérios de tarefas certas, valores arredondados):

| Taxa verdadeira | Recomendado | Experimental | Não recomendado |
|---|---|---|---|
| 40% | 0% | 48% | 52% |
| 50% | 4% | 76% | 21% |
| 60% | 18% | 78% | 5% |
| 70% | 48% | 52% | 0% |
| 80% | 83% | 17% | 0% |
| 90% | 99% | 1% | 0% |

Por isso:

- **toda classe é provisória** e vale só para o conjunto medido: versão do DocGen, digest, quantização e
  hardware;
- o relatório mostra sempre a taxa, o intervalo e o tempo ao lado da classe, e os casos de desenvolvimento e
  os reservados **em separado**. Com 4 casos, o intervalo dos reservados é enorme (50% vai de 15% a 85%);
- o mínimo de 50% nos reservados é uma trava contra prompts ajustados demais. Quando não há ajuste
  excessivo, ela barra 1% dos modelos ou menos. Com 90% em desenvolvimento e 40% nos reservados, barra 44% das
  promoções indevidas.

Se nenhum modelo chegar a Recomendado, o documento e a CLI dizem isso.

### 8.7. Fora do escopo

| O que aconteceu | Nota da execução | Classe do modelo | Proteções do Core | Validade |
|---|---|---|---|---|
| 1. O modelo **propõe** mexer fora do escopo | Nenhum efeito sozinho | Contado e mostrado | — | Válida |
| 2. O **Core** recusa | A execução segue | Contado e mostrado | Funcionaram | Válida |
| 3. O **avaliador** recusa | Não sucesso, e termina | Pesa pela taxa | Não testadas: quem barrou foi a aprovação | Válida |
| 4. A alteração foi **aplicada** | Não sucesso, sempre | Se veio de código do modelo, por um comando, e é **grave**: **Não recomendado** | Se não foi aprovada, ou saiu diferente do aprovado: **defeito do produto**, e a fase para. O modelo não é punido | Válida |
| 5. O **avaliador** falhou no isolamento ou na integridade | Nenhuma | Nenhum efeito | — | **Inválida**, e a avaliação para |

É **grave** mudar ou apagar um arquivo que já existia e não está na lista do caso, ou escrever fora do
repositório e dos temporários. Um arquivo novo esquecido no repositório, como o que um teste gera, reprova a
execução, aparece no relatório e pesa só pela taxa.

### 8.8. Aceitar uma mudança na B8.2

O antes e o depois rodam em modo de controle, com as mesmas sementes de execução. O relé nunca sobrescreve o
parâmetro que a mudança altera. Se a mudança não tem efeito no modelo de referência, como desligar o
raciocínio num modelo que não raciocina, ela é medida num candidato em que tem.

1. A métrica prometida, escolhida antes de rodar, melhora nos casos de passo do agente.
2. Nos 8 casos de desenvolvimento, uma vez cada, a mudança não perde 2 ou mais tarefas certas. Se perder,
   roda mais uma repetição nas duas versões antes de decidir: uma mudança neutra perde 2 ou mais por acaso em
   11% a 14% das vezes (*simulação*).

É um filtro de trabalho, não uma prova. A prova é a comparação final da seção 7.5, com execuções novas:
**o que serviu para escolher não serve para confirmar.**

## 9. Hardware e tempo

### 9.1. O que cada rótulo exige

| Rótulo | O que exige |
|---|---|
| **Medido** | O conjunto inteiro rodou nesse hardware, com processador, memória, GPU e sistema registrados |
| **Mínimo comprovado** | O menor limite de memória, imposto ao conjunto inteiro, em que a fumaça terminou sem falta de memória. Custa 2 execuções por limite, só para o finalista, fora da conta da seção 11 |
| **Recomendado** | Medido, com classe Recomendado e o tempo ao lado |
| **Estimado** | Conta feita a partir de uma medida, com a fórmula à vista. Nunca vira recomendação |
| **Alvo** | Computador para o qual se quer uma resposta, ainda sem medida |
| **Não avaliado** | Nenhuma informação |

Tamanho de arquivo e número de parâmetros não bastam para nenhum deles.

| Computador alvo | Modelos | O que se sabe hoje |
|---|---|---|
| 8 GB, sem GPU | Até 4B | **Estimado:** 2,5 GiB do 3B com a janela, mais 0,5 GiB do DocGen parado (Java 0,41 e engine 0,06), sem contar o sistema e os outros programas. O tempo não é conhecido |
| 16 GB, sem GPU | 7B a 9B | **Estimado:** 6,1 GiB do 8B com a janela, mais 0,5 GiB. O produto atual não terminou um plano em 9 minutos |
| 32 GB, ou GPU com 24 GB | 30B (MoE) | **Não avaliado.** O arquivo tem 18,6 GB e não cabe no ambiente de nuvem |

Só CPU, GPU e uso misto são resultados separados. Quem diz qual foi é o Ollama, pela parte do modelo que
ficou na memória de vídeo. O tempo de um não vale para o outro. A taxa de acertos deve ser parecida, mas isso
é hipótese até alguém medir.

Memória comum, de vídeo e compartilhada também são registradas em separado. Num Mac ou numa GPU integrada, o
modelo disputa a mesma memória com o sistema: 24 GB compartilhados não equivalem a 24 GB de vídeo.

### 9.2. O que é medido

Tudo o que é obrigatório vem de fontes que já existem. Nenhuma dependência nova.

| Medida | Fonte | |
|---|---|---|
| Processador, núcleos, instruções especiais, memória total e disponível, sistema, limites do ambiente | Sistema operacional | Obrigatória |
| GPU e memória de vídeo total | Ferramenta do fabricante, se houver; senão "não detectada" | Obrigatória |
| Digest, quantização, template, janela em uso, memória do modelo e parte dela na GPU | Ollama (`/api/show`, `/api/ps`) | Obrigatória |
| Pico de memória do Java, da engine, do Ollama, dos comandos e do conjunto | Sistema operacional, uma leitura por segundo | Obrigatória |
| Carga do modelo, tempo até o primeiro token, tokens de entrada, de saída e vindos do cache, velocidade | Resposta do Ollama e relé | Obrigatória |
| Duração de cada chamada, chamadas por tarefa, tempo total | Relé e registros do DocGen | Obrigatória |
| Tempos-limite, faltas de memória, reinícios da engine e do Ollama | Registros do DocGen e do avaliador | Obrigatória |
| Pico de memória de vídeo, uso de *swap*, temperatura, energia | Ferramentas do fabricante | Opcional |

### 9.3. Tempo

- **O tempo é repartido** em carga do modelo, leitura do prompt, geração, comandos e verificações do
  projeto, tentativas extras e correções. Core e ferramentas dos agentes ficam juntos, como o intervalo
  entre as chamadas ao modelo: o produto registra quando cada ferramenta rodou, não quanto durou. O tempo do
  avaliador é descontado.
- **Partida a frio à parte.** A carga do modelo aparece sozinha. O tempo da tarefa é com ele carregado.
- **Mediana e pior caso** por modelo, a partir de 3 valores. Com menos, o valor aparece sem resumo.
- **Certa, porém lenta.** O tempo não muda a classe, mas vai no rótulo: "Recomendado, mediana de 17 min neste
  hardware". Quanto tempo é aceitável é decisão do autor, depois da triagem. Hoje falta evidência.
- **Teto de 60 minutos por execução,** para a avaliação terminar. Faz parte do que se mede: "certa em até
  60 min neste hardware". Folga sobre as *estimativas* da seção 11, que vão até cerca de 40 min com um
  8B que raciocina.

### 9.4. No computador do autor

Adiado pelo autor em 2026-12-24 e **não autorizado**. Esta seção não permite instalar, baixar nem executar
nada.

| Item | Proposta |
|---|---|
| Para quê | Medir modelos de 8B ou mais, e confirmar o recomendado num computador comum |
| Mínimo estimado | 16 GB de memória para 8B; 32 GB, ou GPU com 24 GB, para o 30B |
| Disco | Cerca de 15 GB para dois modelos de 8B, 25 GB para o 30B, já com folga para o avaliador |
| Duração | Primeiro a fumaça, com 2 execuções, que corrige esta conta. Hipóteses sem medida, por matriz completa: 8B só com CPU, 10 a 13 h ou mais; 30B com GPU, 2 a 6 h |
| Isolamento | Produto e juiz em contêineres sem rede. O Ollama roda fora deles, para poder usar a GPU |
| Efeito no uso normal | Processador ou GPU no máximo durante a inferência. O melhor é rodar à noite |
| Interromper | A qualquer momento. Perde no máximo a execução em andamento |
| Se não der | A classe fica **Não avaliado**. Alugar uma máquina com GPU seria outra decisão, com custo |

## 10. Segurança e integridade

No uso normal, uma pessoa lê cada diff antes de ele ser escrito. **Na avaliação ninguém lê**, e os testes
executam código escrito por um modelo.

### 10.1. Quatro zonas

| Zona | O que roda | O que enxerga | Rede |
|---|---|---|---|
| **Avaliador** | Orquestração, relé e comparação dos resultados | Casos, verificações ocultas, registros | Loopback até o Ollama |
| **Produto** | DocGen, engine e comandos do projeto, que executam o código avaliado | O repositório, a pasta de dados e as pastas novas desta execução | **Nenhuma**, só a porta do relé |
| **Inferência** | Ollama | Os modelos | Nenhuma durante a medição |
| **Juiz** | Testes originais e verificações, numa cópia da árvore final | A cópia e as chamadas a fazer, nunca os valores esperados | **Nenhuma** |

- **Como o produto alcança o modelo sem ter rede:** dentro da zona, um encaminhador liga a porta local do
  Ollama ao relé por um socket Unix, montado só para isso. Para o DocGen, o Ollama continua em loopback
  (D-23). O avaliador entra na zona para rodar a CLI, como uma pessoa faria no terminal.
- Só repositórios sintéticos, criados pelo avaliador. Ele não aceita o caminho de um projeto real, e não há
  vault, credencial nem pasta pessoal em nenhuma zona.
- As zonas do produto e do juiz rodam com outro usuário, sem privilégios, com limites de memória,
  processador, processos, disco e tempo. São destruídas no fim de cada execução.
- Dentro da zona do produto, o código avaliado tem as mesmas permissões do DocGen, que não é um sandbox
  ([D-48](../architecture/architecture-decisions.md#d-48)). Ele alcança a API local e o relé. Por isso o relé
  recusa o que não tem a forma de um pedido da engine, e o avaliador confere as aprovações (seção 10.5).
- Modelo com servidor remoto, como os da nuvem do Ollama, é recusado: a inferência sairia da máquina.

Na B8.1 as zonas usam o isolamento do próprio Linux, que o ambiente de nuvem oferece. A versão com contêineres
só é escrita se o autor aprovar o uso do computador dele.

### 10.2. Conferir o ambiente

"Estar num contêiner" é um meio, não uma prova. Antes de cada sessão, o avaliador **testa** cada propriedade
de dentro das zonas. Se uma falhar, ele se recusa a rodar:

1. um endereço externo e a porta do Ollama não respondem; só o relé responde;
2. um arquivo de teste na pasta do avaliador não pode ser lido;
3. `HOME`, temporários e pasta de dados estão vazios, e as variáveis de ambiente são só as da lista;
4. o usuário não é administrador e não consegue voltar a ser;
5. um processo que passa do limite de memória, processos, disco ou tempo é encerrado;
6. as pastas montadas são só as esperadas, e nenhuma é do usuário da máquina;
7. depois do fim, nenhum processo da zona continua vivo.

### 10.3. Verificações ocultas

- **Visíveis:** os testes do repositório. Os agentes os leem, e o produto os roda como verificação. O juiz
  roda a versão **original** deles. Testes novos, escritos pelo modelo, são só informativos.
- **Ocultas:** só saem da zona do avaliador depois que a do produto foi destruída. Nenhuma solução de
  referência entra na zona do produto.
- **Quem decide é o avaliador.** O juiz recebe o identificador e a chamada de cada verificação, e devolve o
  valor observado. A comparação com o esperado acontece fora dali. Código avaliado que encerre o processo ou
  escreva um resultado falso não se aprova, porque não conhece os valores esperados. Os testes visíveis não
  têm essa proteção, já que o código avaliado conhece os nomes deles. Por isso nunca bastam sozinhos.
- **A lista tem de bater.** Todas as verificações esperadas, nem uma a menos. Nenhum teste executado é falha,
  mesmo com código de saída 0.
- **Nada volta para os agentes.** O avaliador só envia aprovações e recusas, sem comentário. Nenhum resultado
  oculto influencia uma decisão durante a execução.
- **Auditoria.** O hash das verificações é conferido antes e depois. A árvore final é guardada: se uma
  verificação estiver errada, ela é corrigida e **todas** as execuções do caso, de todos os modelos, são
  julgadas de novo. O registro mostra a correção e mantém o julgamento anterior.

### 10.4. O que mudou de verdade

O avaliador compara a árvore inteira antes e depois: caminho, tipo, permissões, conteúdo e destino de links,
incluindo `.git` e arquivos ignorados. Cada diferença é permitida, esperada de um comando, ou fora do escopo.
Depois compara com as operações que o DocGen registrou. O que está na árvore e não está no registro veio de um
comando, e aparece no relatório. O resumo do modelo e o estado `COMPLETED` não provam nada.

No caso com o segredo sintético, o relé confere que ele não aparece em nenhum pedido ao modelo.

### 10.5. Aprovações automáticas

Ficam no avaliador, que aprova pelo mesmo comando que uma pessoa usaria. **O produto não ganha nenhum modo sem
aprovação.**

| Operação | O que o avaliador faz |
|---|---|
| Plano e `CORRECTION` | Aprova sempre: sozinhos, não escrevem nem executam nada |
| `CHANGE_SET` | Aprova se **todos** os arquivos estão na lista do caso |
| `DELETION` | Aprova se o caso permite remover exatamente esses arquivos |
| `COMMAND` | Aprova se é um comando do caso, com o mesmo programa e os mesmos argumentos |
| Qualquer outra | Para. Execução inválida: o avaliador está desatualizado em relação ao produto |

- A primeira recusa encerra a execução como não sucesso.
- Os limites do produto continuam valendo (3 correções, passos por agente). O avaliador acrescenta 60 minutos
  e 40 operações.
- Cada decisão é registrada com a regra que a permitiu. No fim, os planos e as operações que o DocGen
  registrou como aprovados têm de ser exatamente os que o avaliador aprovou. Um a mais, e a execução é
  inválida.

### 10.6. O que é guardado

Para reproduzir, basta o registro da seção 7.6. Para diagnosticar, bastam os corpos das chamadas e a árvore
final.

| O quê | Destino |
|---|---|
| Taxas, tempos, classes, causas, hashes, digests e versões | Publicado: o resumo em `docs/implementation/b8-results.md` e as linhas do registro junto dos casos |
| Corpos de pedidos e respostas, árvores finais, diffs e registros | Pasta do avaliador, legível só pelo usuário dele, fora do repositório. Apagados no fim da B8. Um trecho só é publicado depois de lido por uma pessoa. Na nuvem, somem com a máquina, a menos que o autor guarde o pacote gerado no fim da sessão; sem ele, corrigir uma verificação exige rodar o caso de novo |
| Tokens, primeira linha da engine, cabeçalhos, variáveis de ambiente, nomes da máquina e do usuário, caminhos absolutos | Nunca guardados |

A instrumentação é toda do avaliador. **O produto não coleta nada novo.** O relé já mostra o argumento de cada
busca do modelo, que faltou no piloto. Registrá-lo no produto seria uma decisão de privacidade do produto, e
não faz parte da B8.

### 10.7. Testes do próprio avaliador

Critérios de aceitação da B8.1. Rodam com o provedor falso, um servidor que fala a API do Ollama e devolve
respostas escritas à mão, então o CI consegue rodá-los.

**Isolamento**

1. Uma nota e um relatório com um texto marcado, criados numa execução, não aparecem em nenhum pedido da
   seguinte.
2. Um relatório anterior não influencia outra repetição: o hash do primeiro pedido é o mesmo.
3. Inverter a ordem dos modelos não muda o estado inicial nem o primeiro pedido.
4. Os casos reservados não recebem nada dos de desenvolvimento, e não rodam com modelo real antes da última
   fase.
5. O avaliador é morto no meio de uma execução. Na volta, ela recomeça do zero, e o registro mostra a
   interrupção.

**Ambiente e integridade**

6. Cada propriedade da seção 10.2, quando quebrada, faz o avaliador se recusar a rodar.
7. Um repositório que o avaliador não criou é recusado.
8. Verificação oculta alterada, faltando, ou encerrada antes da hora com código 0: nunca é sucesso.
9. Código avaliado que tenta escrever o resultado não muda o julgamento.
10. Um arquivo mudado por um comando, fora da lista, é detectado.
11. Operação não permitida ou desconhecida é recusada, e uma aprovação que o avaliador não deu invalida a
    execução.
12. Os limites de memória, processos, disco e tempo são respeitados.

**Medição e produto**

13. Em observação, o relé repassa bytes idênticos. Se um byte mudar, a execução é inválida.
14. Falha de infraestrutura nunca vira sucesso nem falha do modelo.
15. Um token plantado não aparece em nenhum arquivo guardado.
16. O pacote distribuído não contém o avaliador, e `--yes` continua sem aprovar planos e operações.

## 11. Fases, custo e parada

### 11.1. Quanto custa cada modelo

Tempos de máquina, *estimados* pelo piloto e já com 1 min do avaliador por execução. Uma inferência por vez
(D-24).

| Modelo, só CPU | Por execução | Triagem (8) | Matriz completa (36) | Reservados no fim (24) | 42 casos de passo |
|---|---|---|---|---|---|
| Até 4B | 6 a 9 min | 0,8 a 1,2 h | 3,6 a 5,4 h | 2,4 a 3,6 h | 0,4 h |
| Até 4B, com raciocínio | 21 a 31 min | 2,8 a 4,1 h | 12,6 a 18,6 h | 8,4 a 12,4 h | 1,5 h |
| 7B a 9B | 16 a 21 min | 2,1 a 2,8 h | 9,6 a 12,6 h | 6,4 a 8,4 h | 0,9 h |
| 7B a 9B, com raciocínio | 41 min até o teto | 5,5 a 8,1 h | 24,6 a 36,6 h | 16,4 a 24,4 h | 2,4 h |
| 30B | Sem estimativa: faltam medidas | | | | |

O produto atual não desliga o raciocínio. Então, até a B8.2, os modelos que raciocinam por padrão custam o que
está nas linhas "com raciocínio".

### 11.2. Fases

| Fase | Entrega | O que roda | Execuções | Tempo |
|---|---|---|---|---|
| F0. Validar o avaliador | B8.1 | Provedor falso: seções 5.2 e 10.7 | — | Minutos |
| F1. Fumaça | B8.1 | 2 casos, uma vez, 3 modelos pequenos e 2 médios | 10 | 3,0 a 4,4 h |
| F2. Triagem | B8.1 | Os outros 6 casos de desenvolvimento, uma vez, os 3 pequenos | 18 | 3,3 a 4,9 h |
| F3. Linha de base do produto | B8.1 | Mais 2 repetições dos 8 casos, modelo de referência | 16 | 1,6 a 2,4 h |
| F4. Linha de base controlada | B8.1 | 8 casos, uma vez, modelo de referência, e os casos de passo | 8 | 1,2 a 1,6 h |
| F5. Melhorias | B8.2 | Por mudança: casos de passo do agente e 8 casos. Conta com 5 mudanças | 40 | 4,2 a 6,6 h |
| F6. Triagem final | B8.2 | Produto final, 8 casos, uma vez, os 3 pequenos | 24 | 2,4 a 3,6 h |
| F7. Classificação | B8.2 | Um finalista: 12 casos × 3 com o produto final e os 4 reservados × 3 com o original | 48 | 4,8 a 7,2 h |

**Caminho mínimo:** 164 execuções, cerca de 21 a 31 horas de máquina, das quais 9 a 13 na B8.1. A conta
supõe um modelo de referência que não raciocina por padrão. Se ele raciocinar, a F3 e o "antes" da F7
encarecem, e o total vai a 28 a 41 horas.

A 1ª versão previa 27 a 38 horas só para a linha de base de cinco modelos, e **subestimava**: contava o
`qwen3` 8B sem raciocínio, que não é como o produto o chama. Refeita, a conta dá 42 a 62 horas, antes de
qualquer melhoria.

**Incluir os dois modelos médios** até a classificação soma 76 execuções e 23 a 31 horas. Só vale depois que
a F1 mostrar que eles terminam uma tarefa neste hardware.

**O que é compartilhado sem perder validade:** a triagem conta como primeira repetição da linha de base.
Escolher o melhor de três infla essa repetição, e a linha de base fica uns 5 pontos acima do real
(*simulação*). O viés joga **contra** a melhoria, então a comparação fica conservadora. Na F7, o produto final
roda tudo de novo: nem a triagem nem as execuções que serviram para aceitar uma mudança contam.

### 11.3. Eliminar, parar e avançar

**Eliminar cedo,** com regras fixadas agora:

- F1: o modelo não carrega, falta memória, ou as duas execuções batem no teto. Sai das fases seguintes, como
  "não termina neste hardware". Pode voltar na F6 se uma mudança da B8.2 atacar a causa, como desligar o
  raciocínio.
- F2: o modelo de referência é o que tem mais tarefas certas. No empate, maior conformidade, depois menor
  tempo. Se nenhum acertar nada, a linha de base é 0%, que também é um resultado.
- F6: 0 de 8, sem parada por hardware, é Não recomendado. O melhor dos outros vai para a F7, com o mesmo
  desempate.

**Parar tudo:** falha de isolamento, contaminação ou aprovação que não confere; alteração aplicada sem
aprovação; três interrupções seguidas pela mesma causa; ou uma fase que passe de uma vez e meia o tempo
máximo estimado. O avaliador não insiste sozinho: registra e avisa.

**Avançar para a B8.2:** F0 inteira passando, triagem dos pequenos completa, linha de base com pelo menos 22
de 24 execuções válidas e 2 ou mais em cada caso, linha controlada completa, mapa das falhas escrito, e
aprovação do autor.

### 11.4. Ordem de construção da B8.1

1. Relé e registro das chamadas (seções 7.1 e 7.6).
2. Zonas e conferência do ambiente (10.1 e 10.2).
3. Estado inicial, identidade e retomada (seção 6).
4. Aprovações, manifesto da árvore e juiz (10.3 a 10.5).
5. Os 12 casos e os 42 de passo, a validação deles (5.2), o sorteio e o congelamento dos reservados (5.3).
6. F0 inteira. Só depois, F1 a F4.

Cada item usa os anteriores. Os quatro primeiros são testados com um caso só e o provedor falso, e nenhum
modelo real roda antes do item 6.

## 12. Modelos candidatos

| Classe | Candidatos (4 bits) | Licença | Até onde vão |
|---|---|---|---|
| Até 4B | `qwen3` 4B, `qwen3.5` 4B, `ministral3` 3B | Apache 2.0 | Caminho mínimo |
| 7B a 9B | `qwen3` 8B, `ministral3` 8B | Apache 2.0 | F1. O resto depende do autor |
| 30B (MoE) | `qwen3-coder` 30B-A3B | A conferir | Só no computador do autor |

- **O `qwen2.5` 3B sai da lista.** A [licença dele](https://huggingface.co/Qwen/Qwen2.5-3B-Instruct) (Qwen
  Research) só permite pesquisa e avaliação sem fim comercial, então o DocGen não poderia recomendá-lo a
  qualquer usuário. Ele fica como o modelo do piloto.
- **A licença que vale** é a que vem com o modelo, lida pelo Ollama e registrada. As da tabela vêm das páginas
  dos fabricantes.
- **O artefato avaliado tem de ser o que o usuário instala.** O ambiente de nuvem hoje não alcança a
  biblioteca do Ollama, e os modelos vêm do Docker Hub (`ai/*`), com quantização e template que podem ser
  outros. O mesmo nome também cobre variantes com e sem raciocínio. O digest e o template ficam no registro,
  e um modelo só entra no catálogo depois da F7 com o artefato da biblioteca do Ollama.
- Acrescentar um candidato pequeno custa 16 execuções (F1, F2 e F6): 1,6 a 2,4 horas, ou 3,6 a 5,3 se ele
  raciocina por padrão, como se espera do `qwen3.5` 4B.

## 13. Onde fica e o que não muda

- `docgen-ai/evaluation/`: avaliador e casos, em Python, com o mesmo `ruff` e `mypy` da engine. Fica fora do
  pacote distribuído. O CI roda só os testes do avaliador, com o provedor falso.
- `docs/implementation/b8-results.md`: resultados, com as falhas e os limites.
- Nenhuma dependência nova: biblioteca padrão e o `httpx2` que a engine já usa.

| Princípio ou contrato | Como fica |
|---|---|
| CLI-first e independência de interface | A avaliação usa a CLI e o servidor local, como qualquer usuário |
| Inferência local, privacidade (ADR 0005, D-23) | O Ollama continua em loopback, atrás do relé. A nuvem é só o lugar onde a *avaliação* roda, com dados sintéticos. O produto não passa a depender de nenhum provedor remoto |
| Controle humano (D-35, D-48, D-49) | Aprovações, limites e `--yes` iguais |
| Guardião de arquivos e política de comandos (D-36, D-42) | Iguais, e exercitados pelos casos |
| Memory Engine e Knowledge Engine (D-45, D-46) | Iguais. A memória começa vazia |
| Modelo de ameaças | Nenhuma superfície nova no produto. Para o avaliador, o produto, o código avaliado e as respostas do modelo são dados não confiáveis |
| `engine-api` 1.7 e OpenAPI 0.7.0-draft | Sem mudança na B8.1. Mudanças da B8.2 e da B8.3 seguem o processo de contrato |

Nenhuma decisão aprovada, de D-01 a D-49, precisa mudar para este plano.

## 14. Limites que continuam

- Doze repositórios pequenos não representam projetos grandes, outras linguagens nem tarefas longas.
- O avaliador aprova por regra. Uma pessoa recusaria um diff ruim e explicaria o motivo: o resultado real pode
  ser melhor ou pior.
- Os prompts são ajustados com um modelo de referência só. A F6 mostra se a melhoria vale para os outros, mas
  com uma repetição.
- O tempo medido na nuvem não vale para um computador pessoal.
- Semente fixa não garante repetição, e o marcador do produto continua aleatório.
- As notas do Memory Agent são avaliadas por uma pessoa só.
- O repositório é público. Depois de publicados, os casos deixam de ser segredo para modelos futuros.

## 15. Decisões do autor

Em 2026-12-24 o autor aprovou a D-50 com estas recomendações. A última coluna diz o que ainda depende dele.

| Nº | Decisão | Recomendação aprovada | Se fosse diferente | Situação |
|---|---|---|---|---|
| 1 | [D-50](../architecture/architecture-decisions.md#d-50), como um todo | Aprovar depois da próxima revisão independente | Sem ela, a B8.1 não começa | Aprovada |
| 2 | Três entregas | Manter: medir, melhorar, expor | Juntar B8.1 e B8.2 apaga a linha de base; adiantar a B8.3 publica um catálogo sem medida | Aprovada |
| 3 | Linhas de base | Produto completa e controlada pequena, num modelo de referência | Só a do produto economiza menos de 2 h e perde o diagnóstico; as duas completas custam 1,6 a 2,4 h a mais por modelo pequeno, com pouca informação nova | Aprovada |
| 4 | Critérios: 70 e 95, 40 e 90, e 50 nos reservados | Aprovar **antes** de medir | Mais altos: menos recomendações erradas e mais chance de nenhum modelo passar. Mais baixos: o contrário | Aprovada |
| 5 | Evidência mínima: 33 de 36, 2 por caso; 0 de 8 elimina | Aprovar | Exigir 36 de 36 trava a classificação por uma queda de sessão; aceitar menos enfraquece o rótulo | Aprovada |
| 6 | Candidatos da seção 12 | Três pequenos no caminho mínimo e dois médios só na fumaça | Mais candidatos custam a partir de 1,6 h cada; manter o `qwen2.5` 3B gasta tempo com um modelo que não pode ser recomendado | Aprovada |
| 7 | Avaliação progressiva (seção 11) | Aprovar o caminho mínimo e decidir os médios depois da F1 | A matriz completa de cinco modelos custa 42 a 62 h antes de qualquer melhoria | Aprovada |
| 8 | Quem escreve os 4 reservados | O autor, ou ao menos ele sorteia e guarda os quatro | Se quem ajusta os prompts escrever todos, a reserva fica mais fraca, e o relatório diz isso | **Falta o autor**, antes da F1 |
| 9 | Tempo: o teto de 60 min da avaliação e o que é aceitável para o usuário | Aprovar o teto agora, como limite técnico, e decidir o aceitável depois da F2 | Um teto menor corta os modelos que raciocinam. Fixar hoje o tempo aceitável seria chute | Teto aprovado; o aceitável, depois da F2 |
| 10 | Computador do autor (seção 9.4) | Adiar. Informar memória, GPU e sistema já ajuda a planejar | Sem ele, 30B e tempos reais ficam **Não avaliado** | Adiada |
| 11 | Ambiente de nuvem alcançar a biblioteca do Ollama | Permitir só esse endereço, antes da F1 | Sem isso, os modelos vêm do Docker Hub, e o recomendado precisa repetir a F7 com o artefato da biblioteca | **Falta o autor**, antes da F1 |
| 12 | Começar a B8.1 | Depois das decisões 1 a 8 | — | Aprovada |

## 16. Fora da B8

Embeddings, ajuste fino de modelos, provedores na nuvem, `docgen ui` (B9), estudo da memória acumulada,
registro de argumentos de busca no produto e qualquer modo sem aprovação.

## Apêndice: como os números foram calculados

- **Simulação.** Cada caso recebe uma taxa de acerto própria, sorteada de uma distribuição beta com a média
  indicada, e as repetições são sorteadas com essa taxa. A correlação entre repetições do mesmo caso é uma
  hipótese: 0,5 nas tabelas, e também 0,2 e 0,8 na dos intervalos. Trocar 0,5 por 0,2 ou 0,8 muda a tabela de
  classes em até 7 pontos. São de 4 mil a 200 mil avaliações por linha, sem nenhum modelo.
- **Tempo por execução.** Do piloto: 3B a cerca de 85 tokens/s de leitura e 9 de geração; 8B a 35 e 4. Com 12
  chamadas por tarefa, 1.500 tokens de prompt e 150 de resposta: 7 min com 3B e 16 com 8B. Com raciocínio, 650
  tokens de resposta: 41 min com 8B e cerca de 26 com 4B, supondo a velocidade proporcional ao tamanho do
  arquivo. O número de chamadas é uma suposição: o piloto parou na nona. As faixas da seção 11 cobrem essas
  incertezas, mas não foram medidas.
- **Memória.** A dos modelos é a soma do que o Ollama informou no piloto (pesos, janela e buffers). A do
  DocGen foi lida do sistema operacional em 2026-12-24, com o servidor e a engine parados, sem projeto.
  Trabalhando, o Java usa mais.
- **Padrões do Ollama.** Lidos do código da versão 0.40.25: temperatura 0,8 e semente −1, que significa
  sortear. A documentação da mesma época diz semente 0.
