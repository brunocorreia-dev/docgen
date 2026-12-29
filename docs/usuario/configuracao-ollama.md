# IA com o Ollama

O [Ollama](https://ollama.com) é um programa separado que roda modelos de IA no seu computador. O DocGen
conversa só com ele, e só no endereço local (`127.0.0.1:11434`): o conteúdo dos seus projetos não sai da
máquina. O DocGen não instala o Ollama e não baixa modelos sozinho.

> **Experimental.** A qualidade dos planos, das alterações e das revisões ainda não foi medida com modelos
> reais, e por isso o DocGen não recomenda nenhum. Use uma cópia do projeto.

## 1. O que precisa de um modelo

| Funciona sem IA | Precisa do Ollama e de um modelo |
|---|---|
| Projetos: `project add`, `summary`, `inspect`, `search` | `analyze` e `architecture --summary` |
| Mapa: `architecture` | `plan "<pedido>"` e `plan reject`, que pede outro plano |
| Memória: `memory` | `execute`, e `operation approve` e `reject`, que continuam a execução |
| Histórico: `task list`, `show`, `history`, `report` | `task resume`, quando os agentes ainda têm trabalho |
| `backup`, `doctor`, `status`, `workspace`, `serve` | `review`, para pedir uma revisão, e `debug` |

## 2. Prepare o Ollama

1. Instale pelo site oficial e abra o programa.
2. Veja se ele responde e que modelos você já tem:

   ```bash
   ollama list
   docgen doctor --verbose
   ```

   No `doctor`, `Ollama` deve estar `OK`, e `Local models` mostra os modelos.
3. Sem nenhum modelo, escolha um na [biblioteca do Ollama](https://ollama.com/library), leia a licença dele e
   baixe com `ollama pull <modelo>`. Cada um ocupa de centenas de megabytes a dezenas de gigabytes.

**Cabe na máquina?** O modelo inteiro precisa caber na memória da placa de vídeo ou, sem ela, na RAM
livre, com folga para o contexto. O `doctor` mostra as duas, e `ollama list` mostra o tamanho de cada
modelo. Se não couber, fica muito lento ou não carrega.

## 3. Escolha o modelo

Para um comando só:

```bash
docgen analyze --model=<nome>
```

Para todos os que não disserem outro, rode `docgen init --guided` e escolha na lista. O aplicativo também
muda isso, em **Modelos de IA**.

Os agentes pedem respostas num formato fixo e usam ferramentas. Se um modelo não consegue, a tarefa
termina em `OUTPUT_INVALID` ou `STEP_LIMIT`: tente outro.

## 4. A primeira análise

```bash
cd caminho/do/projeto
docgen analyze --model=<nome>
```

O modelo descreve o projeto. No fim, o relatório diz quantos arquivos foram para o modelo, quantos
segredos foram trocados por `[REDACTED]` e o que ficou de fora. `docgen architecture` mostra de novo a
última análise.

Leva de segundos a muitos minutos, conforme o modelo e a máquina. `Ctrl+C` cancela.

## 5. O primeiro plano

```bash
docgen plan "Descreva em uma frase o que você quer mudar" --model=<nome>
```

Planejar só lê. O [fluxo de trabalho](fluxo-de-trabalho.md) mostra como ler o plano, aprovar, executar e
revisar.
