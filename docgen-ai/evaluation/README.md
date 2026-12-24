# Avaliador do DocGen

Mede o DocGen com modelos reais, pelo [plano de avaliação](../../docs/implementation/b8-evaluation-plan.md)
([D-50](../../docs/architecture/architecture-decisions.md#d-50)). Roda os mesmos comandos que uma pessoa
rodaria, vê o que chega ao modelo e julga os arquivos que sobram.

- **Não faz parte do produto.** Fica fora do pacote distribuído, e o DocGen não ganha nenhum modo novo.
- **Só Linux.** O isolamento usa recursos do próprio sistema.
- **Só dados sintéticos.** Não aceita o caminho de um projeto real.

## O que já existe

| Arquivo | O que faz |
|---|---|
| `docgen_eval/calls.py` | Lê um pedido a caminho do modelo: que agente fez, qual passo e tentativa, e o hash que permite comparar dois pedidos. Deriva as sementes da linha controlada |
| `docgen_eval/relay.py` | O relé entre a engine e o Ollama. Observa sem mudar um byte, ou controla só o que a seção 7.2 do plano lista |
| `docgen_eval/journal.py` | Registros que só crescem, e os corpos das chamadas, legíveis só pelo usuário do avaliador. Cada linha termina com o hash de tudo o que vem antes dela no arquivo |
| `docgen_eval/evaluation.py` | As execuções de uma avaliação: o resultado único de cada uma, a retomada depois de uma queda e as condições de parada |
| `docgen_eval/manifest.py` | O que uma pasta tem, para comparar antes e depois: caminhos, tipos, permissões, links e o conteúdo inteiro de cada arquivo, de qualquer tamanho. O que não deu para ler por inteiro interrompe ou invalida a execução; nunca conta como igual |
| `docgen_eval/product.py` | O pacote avaliado, o mesmo que uma pessoa instala, e o commit de onde veio. Um pacote que mudou depois de guardado é recusado |
| `docgen_eval/docgen.py` | O DocGen como uma pessoa o usa: pela linha de comando, dentro da zona |
| `docgen_eval/case.py` | Um caso: o repositório pequeno, o pedido, os arquivos que podem mudar e as verificações do resultado. Só aceita os casos deste repositório |
| `docgen_eval/execution.py` | Uma execução com tudo novo: dados, repositório, relé e zona. Confere o estado inicial e não deixa nada além dos registros |
| `docgen_eval/httpd.py` | O servidor HTTP em loopback ou socket Unix que o relé e o Ollama falso usam |
| `docgen_eval/fake_ollama.py` | Responde como o Ollama, com respostas escritas à mão. Os testes não precisam de modelo |
| `docgen_eval/zone.py` | Uma zona isolada: sem rede, só com as pastas recebidas, sem privilégios e com limites. Acaba junto com o avaliador, mesmo que ele seja morto |
| `docgen_eval/zone_init.py` | O primeiro processo da zona. Monta o que ela vê, inicia os programas e encaminha a porta do Ollama até o relé |
| `docgen_eval/cgroups.py` | Os limites de memória, processos e processador, e quanto foi usado |
| `docgen_eval/environment.py`, `probe.py` | Testam uma zona por dentro antes de qualquer medida. Se uma propriedade falhar, o avaliador se recusa a rodar |

Falta, na ordem da [seção 11.4](../../docs/implementation/b8-evaluation-plan.md#114-ordem-de-construção-da-b81):
as aprovações, a comparação da árvore no fim de cada execução, o juiz e os outros casos.

## Quando uma avaliação para

O avaliador não insiste sozinho: registra o motivo, avisa e não começa mais nada daquela avaliação, nem depois
de reiniciado. As outras avaliações não são afetadas. Só uma pessoa a libera, depois de corrigir a causa:

| O que parou | O que libera |
|---|---|
| Uma execução inválida | `executions.void(chaves, causa)`, com todas as execuções que a causa pode ter atingido |
| Três interrupções seguidas pela mesma causa, na mesma chave ou em chaves diferentes | `executions.resume(avaliação, correção)`, que recomeça a contagem |

- As duas ações viram linhas do registro, e nele a causa e a correção não podem ficar em branco. Ele é publicado,
  então o texto não leva caminhos nem nomes da máquina.
- Liberar não dá novas tentativas: a chave que já gastou as suas três fica sem resultado (plano, seção 6.4).
- Horários, caminhos e outras palavras com números não contam na comparação entre duas causas.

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

Ela usa os *namespaces* e os grupos de controle do Linux. O código avaliado não tem rede, não vê os arquivos
nem os processos da máquina, não vira administrador e não passa dos limites. Mas ele ainda usa o mesmo
**kernel**: uma falha do kernel atravessaria a zona. Por isso o avaliador só roda numa máquina descartável,
sem credenciais e sem dados pessoais.

## Testes

De `docgen-ai/`:

```bash
uv run mypy --platform linux evaluation/docgen_eval
```

```bash
sudo --preserve-env=PATH .venv/bin/python -m pytest evaluation/tests
```

Criar uma zona exige root; dentro dela, nada roda como root. Sem `sudo`, os testes de zona são pulados, menos
no CI, onde isso é um erro. O `uv run pytest` sem argumentos roda só os testes da engine, nos três sistemas.
