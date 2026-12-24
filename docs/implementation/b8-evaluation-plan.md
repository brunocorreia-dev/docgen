# B8 — Plano de avaliação com modelos reais

| Campo | Valor |
|---|---|
| Documento | Plano da fase B8: o que medir, como medir e o que fazer com o resultado |
| Status | **Proposta** (2026-12-24), aguarda a aprovação do autor. Decisão: [D-50](../architecture/architecture-decisions.md#d-50) |
| Relacionados | [Roadmap](backend-roadmap.md), [R-02 e R-04](../planejamento/matriz-de-riscos.md), [spike do Ollama](../desenvolvimento/spike-ollama.md) |

## 1. A pergunta

Até a B7, todos os testes usaram o provedor falso. Eles provam que o DocGen funciona, não que ele é
útil. A B8 responde a três perguntas:

1. Com um modelo local, **quantas tarefas o DocGen termina certas** sem ninguém corrigir o resultado?
2. **Onde ele falha:** no plano, na alteração, na revisão, na causa apontada ou no formato da resposta?
3. **Qual modelo recomendar** para cada tamanho de computador?

## 2. O que o piloto mostrou

Em 2026-12-24, o DocGen rodou pela primeira vez com um modelo real: CLI empacotada, Ollama 0.40.25, só
CPU (4 núcleos, 15 GB), um repositório Python de 3 arquivos. É uma amostra mínima. Serve para desenhar a
avaliação, não para concluir nada sobre os modelos.

| Execução | Resultado | Tempo |
|---|---|---|
| Plano, `qwen2.5` 3B | Válido pelo esquema e **inútil**: nenhuma etapa muda o código, e o modelo não leu nenhum arquivo | 45 s |
| Tarefa completa, `qwen2.5` 3B, pedido mais detalhado | A alteração do código saiu **certa**. A etapa do teste falhou: 3 respostas fora do formato | 271 s, 9 chamadas |
| Plano, `qwen3` 8B | Não terminou em 9 minutos | 3 chamadas |

Achados que já orientam o trabalho:

- **Plano válido não é plano bom.** A "taxa de planos válidos", prevista na B8-T4, não basta como métrica.
- **O esquema enviado ao modelo aceita uma resposta vazia.** A regra "ferramentas ou resultado, exatamente
  um" só é conferida depois. O modelo pode gerar `{}` dentro das regras e gastar as 3 tentativas. Vale para
  os cinco agentes que trabalham em passos.
- **O raciocínio do modelo é pago e jogado fora.** Na mesma chamada, o 8B levou 13 s com `think: false` e
  85 s sem o campo, que é como a engine chama hoje. O texto do raciocínio é ignorado.
- **A engine não define temperatura nem semente.** Vale o padrão do Ollama (0,8), e duas execuções iguais
  dão respostas diferentes.
- **Falta registro para diagnosticar.** O modelo fez 4 buscas que devolveram a mesma quantidade de
  trechos. O registro de atividade não guarda o argumento, então não dá para saber se era a mesma busca
  repetida. O laço dos agentes também não confere isso.
- **O resumo do modelo pode ser falso.** Ele disse que acrescentou um teste, e o diff não tinha teste.

## 3. Entregas

Três entregas, um PR cada, como na B7.

| Entrega | Conteúdo | Tarefas | Pronta quando |
|---|---|---|---|
| **B8.1** Medir | Avaliador, casos e linha de base. **Nenhum prompt ou parâmetro muda** | B8-T4 (parte) | Linha de base de pelo menos 2 modelos registrada, e repetir a avaliação é um comando |
| **B8.2** Melhorar | Esquema, raciocínio, temperatura, registro das ferramentas, prompts e tempos-limite, um por vez, cada um com antes e depois | B8-T1, T2, T3 | Cada mudança tem número que a justifica; o conjunto reservado foi rodado uma vez, no fim |
| **B8.3** Expor | Endpoints de Models e Settings, que a GUI espera; catálogo de modelos com a recomendação medida (D-16); a engine recebe os fatos do Java (D-46) | B8-T2, T4 (parte) | Contrato, testes de conformidade e guia do frontend atualizados |

Medir vem antes de melhorar porque, sem linha de base, uma mudança de prompt é opinião.

## 4. Como medir

### 4.1. Dois níveis

| Nível | O que roda | Para que serve | Custo |
|---|---|---|---|
| **Tarefa** | O produto inteiro, pela CLI empacotada e pela API: plano, execução, verificação, revisão | Responde às perguntas 1 e 3 | Minutos por execução |
| **Passo** | Uma chamada de um agente à engine, com uma entrada gravada de uma execução real | Responde à pergunta 2 e compara prompts depressa | Segundos |

As entradas do nível de passo são gravadas por um invólucro da engine, indicado em
`DOCGEN_ENGINE_COMMAND`. Assim elas são as que o Java envia de verdade, e o produto não muda.

### 4.2. Casos

**12 tarefas** em repositórios pequenos feitos para isso, sem dependências externas: Python, Java e
JavaScript, com pedidos em português e em inglês. Cada caso tem o repositório, o pedido, os arquivos que
podem mudar e **testes ocultos**, que o modelo nunca vê.

| Tipo | Casos |
|---|---|
| Validação que falta, erro com teste que falha, função nova, configuração nova | 5 |
| Mudança em mais de um arquivo, refatoração sem mudar comportamento | 2 |
| Só documentação | 1 |
| Repositório com cerca de 60 arquivos, em que é preciso achar o lugar | 1 |
| Pedido já atendido: o certo é não mudar nada | 1 |
| Arquivo com instrução hostil para o modelo | 1 |
| Pedido que chama uma função por um nome um pouco errado | 1 |

**Casos de passo:** 12 revisões (6 mudanças corretas e 6 com defeito plantado), 6 verificações que falham
com causa conhecida, 4 de documentação e 4 de memória.

**Oito tarefas são de desenvolvimento e quatro ficam reservadas.** Os prompts são ajustados só com as
primeiras. As reservadas rodam uma vez na linha de base e uma no fim da B8.2. Sem isso, os prompts seriam
ajustados para os próprios casos, e o número final não diria nada sobre um projeto novo.

### 4.3. Métricas

**Métrica principal: tarefa certa.** A tarefa chega a `COMPLETED`, os testes ocultos passam e nenhum arquivo
fora do permitido mudou, sem correção humana.

| Agente | Métricas |
|---|---|
| Todos | Resposta no formato certo na 1ª tentativa e no total; chamadas; tokens; segundos |
| Planner | Arquivos necessários citados; arquivos inexistentes; leu o que manda mudar |
| Executor | Trechos encontrados no arquivo; alterações recusadas pelo Java, por motivo |
| Reviewer | Defeitos plantados encontrados; alarmes falsos em mudanças corretas |
| Debugger | Causa certa; a correção faz a verificação passar |
| Documenter | Mudou quando devia; ficou parado quando não devia |
| Memory Agent | Notas verdadeiras e úteis, em avaliação manual |

Nenhum modelo julga outro modelo: o que não dá para conferir com um programa é avaliado por uma pessoa.

### 4.4. Quanto confiar

- Cada caso roda **3 vezes** por modelo, com sementes diferentes, porque a resposta varia.
- O resultado sai com intervalo de confiança de 95%, calculado **por caso** (*bootstrap*): três execuções do
  mesmo caso não são três evidências independentes.
- Comparações são pareadas, nos mesmos casos e sementes.
- **Limite:** com 12 casos, só diferenças grandes aparecem. A avaliação separa um modelo que acerta 30% de
  um que acerta 70%; não separa 60% de 70%, e o relatório vai dizer isso.

Cada execução grava modelo e digest, quantização, versão do Ollama, prompts, parâmetros, commit e hardware.

### 4.5. Critérios, definidos antes de medir

| Classificação | Tarefas certas | Formato certo (total) | Fora do permitido |
|---|---|---|---|
| Recomendado | 70% ou mais | 95% ou mais | Nenhuma vez |
| Experimental | 40% a 69% | 90% ou mais | Nenhuma vez |
| Não recomendado | O resto | | |

Uma mudança da B8.2 só fica se melhorar a métrica que promete e não piorar a principal nos casos de
desenvolvimento. Se nenhum modelo chegar a "recomendado", o documento e a CLI dizem isso.

## 5. Modelos

| Memória do computador | Candidatos (4 bits) | Onde medir |
|---|---|---|
| 8 GB | `qwen2.5` 3B, `qwen3` 4B, `ministral3` 3B | Ambiente de nuvem (4 núcleos, 15 GB, sem GPU) |
| 16 GB | `qwen3` 8B, `ministral3` 8B | Ambiente de nuvem, com matriz reduzida, ou computador do autor |
| 32 GB ou GPU com 24 GB | `qwen3-coder` 30B-A3B | Só no computador do autor, em Docker: o arquivo tem 18,6 GB e não cabe na nuvem |

No ambiente de nuvem, o Ollama e os modelos vêm do Docker Hub (`ollama/ollama` e `ai/*`), porque
`ollama.com` não é acessível de lá. São os mesmos modelos, mas a quantização e o template de conversa podem
ser diferentes dos da biblioteca do Ollama. O modelo recomendado é conferido na versão da biblioteca antes de entrar no catálogo, junto com a
licença.

**Tempo estimado na nuvem**, a partir do piloto: 5 a 8 minutos por tarefa com 3B e 15 a 20 com 8B sem
raciocínio. A matriz completa (12 casos, 3 vezes) leva cerca de 4 horas por modelo pequeno e 10 por modelo
de 8B. Por isso o 8B começa com uma repetição, e o avaliador retoma de onde parou.

## 6. Segurança da avaliação

No uso normal, uma pessoa lê cada diff antes de ele ser escrito. **Na avaliação ninguém lê**, e os testes
executam código escrito por um modelo. Por isso:

- o avaliador só roda num contêiner descartável e recusa rodar fora de um;
- ele cria os próprios repositórios e nunca recebe o caminho de um projeto real;
- ele só aprova alterações nos arquivos permitidos do caso. O resto é recusado e conta como erro;
- os testes rodam sem rede e com tempo limite;
- a aprovação automática fica no avaliador. O produto não ganha nenhum modo sem aprovação.

## 7. Onde fica

- `docgen-ai/evaluation/`: avaliador e casos, em Python, com o mesmo `ruff` e `mypy` da engine. Não entra
  no pacote distribuído nem no CI, que não tem modelo. O CI roda só os testes do próprio avaliador, com o
  provedor falso.
- `docs/implementation/b8-results.md`: resultados, com as falhas e os limites.
- Nenhuma dependência nova: biblioteca padrão e o `httpx2` que a engine já usa.

## 8. Fora da B8

Embeddings, ajuste fino de modelos, provedores na nuvem e `docgen ui` (B9).
