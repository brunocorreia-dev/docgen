# ADR 0013 — Modelo de processo da CLI e do servidor

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-19) |
| Data | 2026-12-19 |
| Autor | Bruno Correia |
| Decisões relacionadas | D-30, D-42 |

## Contexto

O H2 em modo arquivo só aceita **um processo** (ADR 0003), e a v0.1 garante isso com o
`SingleInstanceLock`. A CLI precisa funcionar sozinha, em scripts, e também enquanto a GUI está
aberta (servidor ativo). Operações longas precisam de cancelamento seguro e de recuperação depois
de uma queda.

## Decisão

1. **CLI em processo** quando nenhum DocGen está ativo: adquire o bloqueio, inicia o contexto
   Spring sem servidor web, executa o comando e encerra.
2. **CLI como cliente HTTP** quando `docgen serve`/`docgen ui` está ativo: o servidor detém o
   bloqueio e publica `<dados>/runtime/server.json` (permissão só do dono) com porta, PID e token.
   A CLI lê esse arquivo e chama a mesma API `/api/v1`.
3. **Arquivo de descoberta órfão** (processo morto): a CLI confere o PID e o bloqueio, remove o
   arquivo inválido e segue em processo.
4. **Desktop aberto:** o desktop detém o bloqueio e não publica arquivo de descoberta; a CLI
   encerra com código 4 e explica o que fazer. Nunca há dois processos no banco.
5. **Cancelamento:** `Ctrl+C` pede o cancelamento pelo mesmo caminho do `cancel` da API e espera
   um ponto de parada, por tempo limitado, antes de encerrar (código 130).
6. **Recuperação:** checkpoint ao fim de cada etapa de tarefa; na inicialização, tarefas em estado
   transitório viram `FAILED` com código `INTERRUPTED` e `recoverable = true`. A retomada é sempre
   explícita (`docgen task resume`, `POST /api/v1/tasks/{id}/resume`), depois de conferir os hashes
   dos arquivos tocados.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| H2 em modo servidor (TCP) | Mais uma porta, outro processo para gerenciar e a criptografia do arquivo exposta a outro protocolo. |
| Daemon sempre ativo | Processo residente sem necessidade; complica instalação e atualização nos três SOs. |
| CLI sempre cliente HTTP (inicia o servidor sob demanda) | Partida mais lenta em scripts e um servidor que precisa saber quando encerrar. |
| Retomar tarefas sozinho após a queda | Repetiria escritas ou chamadas de modelo sem o usuário ver. |

## Consequências

**Positivas**

- Um único dono do banco em qualquer momento; o mesmo código de serviço atende os dois modos.
- Scripts funcionam sem servidor; a GUI e a CLI convivem quando o servidor está ativo.

**Negativas / custos**

- Dois caminhos de execução na CLI (em processo e cliente) que precisam produzir a mesma saída.
- O arquivo de descoberta guarda um token: permissões restritas e remoção no encerramento.

## Critérios de validação

- Teste com dois processos: o segundo em modo em processo falha com código 4 e mensagem clara.
- Teste de arquivo de descoberta órfão.
- Teste de recuperação: tarefa em `EXECUTING` no banco vira `FAILED(INTERRUPTED)` na partida.
