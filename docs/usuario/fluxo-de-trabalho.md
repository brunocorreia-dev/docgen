# Fluxo de trabalho

Um dia com o DocGen, do pedido à revisão. Os agentes precisam de um modelo: veja
[IA com o Ollama](configuracao-ollama.md). A [referência da CLI](../cli/README.md) tem todas as opções.

> Comece com uma cópia do projeto ou com um repositório de teste, e com o Git limpo. O DocGen escreve nos
> arquivos e não faz commit: `git diff` mostra o que mudou, e o Git é o jeito de voltar atrás.

## 1. Veja onde você parou

```bash
docgen workspace
```

Mostra o que espera a sua decisão, o que parou e pode continuar, os projetos e o estado do Ollama, com o
próximo comando de cada tarefa.

## 2. Peça um plano

```bash
cd caminho/do/projeto
docgen plan "Com exatamente 5 mm de chuva o canteiro não deve ser regado. Acrescente um teste."
```

Diga o resultado que você quer, uma mudança por vez. O Planner lê o projeto e a memória e propõe etapas,
riscos e critérios de aceitação. Nada é escrito.

## 3. Leia e decida

```bash
docgen plan show <tarefa>
docgen plan approve <tarefa>
```

`<tarefa>` é o começo do id, que cada comando mostra. O `approve` mostra o plano e pergunta. Para pedir
mudanças:

```bash
docgen plan reject <tarefa> --comment="Não mude a assinatura da função."
```

Antes de aprovar, confira se os arquivos citados existem, se o plano faz só o que você pediu e se os
critérios de aceitação dá para verificar.

## 4. Permita a escrita e execute

A permissão vale para o projeto inteiro e só precisa ser dada uma vez:

```bash
docgen project allow-writes
docgen execute <tarefa>
```

Cada alteração aparece como um diff, com uma pergunta. **Leia o diff, não o resumo:** o resumo foi escrito
pelo modelo.

| Resposta | O que acontece |
|---|---|
| `y` | Aquela alteração é escrita |
| `n`, com um motivo | O agente propõe outra |
| `n`, sem motivo | Nada é decidido; `docgen execute <tarefa>` volta à mesma pergunta |

Apagar um arquivo e rodar um comando são perguntas à parte.

## 5. Rode os testes do projeto

O DocGen só roda o que você declarou, e os comandos começam desligados:

```bash
docgen project command add test --verify -- python run_tests.py
docgen project command enable
```

Com `--verify`, o comando roda depois de cada execução. Se falhar, um agente procura a causa e propõe uma
correção, que você aceita ou não. No Windows, escreva a extensão dos scripts: `.\mvnw.cmd`.

> Rodar os testes executa o código do projeto, com as suas permissões, inclusive o que o agente escreveu.

## 6. Confira

```bash
docgen review <tarefa>
docgen task report <tarefa> --export=tarefa.md
git diff
```

"Nothing serious was found" não é garantia: o modelo deixa passar problemas. Quem decide o commit é você.

## 7. Quando algo para no meio

```bash
docgen task list
docgen task show <tarefa>
docgen task resume <tarefa>
```

`task show` diz por que parou e o próximo passo. Uma tarefa interrompida continua de onde estava. Se você
mudou os mesmos arquivos nesse meio-tempo, o DocGen lista quais são e não escreve por cima; `--replan` pede
um plano novo sobre eles. `docgen task cancel <tarefa>` desiste de vez.

## 8. Termine o dia

```bash
docgen project deny-writes
docgen serve --stop
```

O primeiro volta o projeto ao modo só leitura. O segundo só interessa se você ligou o servidor.
