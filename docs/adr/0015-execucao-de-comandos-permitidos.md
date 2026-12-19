# ADR 0015 — Execução de comandos declarados pelo usuário

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-19) |
| Data | 2026-12-19 |
| Autor | Bruno Correia |
| Altera | Princípio "sem execução de comandos" da v0.1 (visão §6, CONTRIBUTING, ameaça T-17) |
| Decisões relacionadas | D-35 |

## Contexto

A v0.1 declara como inegociável que nenhum código do repositório analisado nem comando sugerido
pela IA é executado, verificado pelo `NoProcessExecutionTest` e pelo `test_forbidden_calls.py`. O
novo fluxo de engenharia inclui testes (passo 9), e o Debugger valida correções.

## Decisão

1. O usuário **declara** comandos por projeto, cada um com um id (ex.: `test` → `./mvnw -q test`).
2. O modelo só pode pedir um comando **pelo id**. Ele não escolhe o programa nem os argumentos.
3. Execução **sem shell** (`ProcessBuilder` com lista de argumentos), no diretório do projeto,
   ambiente reduzido, timeout, saída limitada e mascarada (`SensitiveDataMasker`) e auditoria.
4. Cada execução exige aprovação, salvo pré-aprovação explícita do usuário para aquele id.
5. Execução desligada por padrão em cada projeto.
6. Só o pacote `commands` do Core pode iniciar processos, além do `EngineProcessManager`. A engine
   Python continua proibida de executar qualquer coisa.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Manter a proibição | O fluxo pedido (testes, depuração) ficaria sem validação dentro do DocGen. |
| Comandos sugeridos pelo modelo, aprovados um a um | A segurança dependeria da atenção do usuário a cada comando (fadiga de aprovação). |

## Consequências

**Positivas**

- Alterações podem ser validadas com os testes do projeto sem dar ao modelo a escolha do que roda.

**Negativas / custos**

- Um comando declarado executa código do repositório com os privilégios do usuário, como no
  terminal. O DocGen **não é um sandbox**, e a documentação de usuário precisa dizer isso.
- Princípio da v0.1 revisto: visão, CONTRIBUTING, modelo de ameaças (fronteira B9) e o
  `NoProcessExecutionTest` mudam juntos, na fase em que a execução for implementada.

## Critérios de validação

- `NoProcessExecutionTest` permite só `EngineProcessManager` e o pacote `commands`.
- Teste: pedido de comando com id desconhecido ou com argumentos extras é recusado.
- Teste: timeout encerra a árvore de processos; saída com segredo aparece mascarada.
