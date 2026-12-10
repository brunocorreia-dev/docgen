# ADR 0004 — Python como serviço FastAPI independente

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-10) |
| Data | 2026-12-10 |
| Autor | Bruno Correia |
| Decisões relacionadas | D-06, D-07 (decididas em 2026-12-10); pendentes: D-05, D-08, D-09 |

## Contexto

A engine Python precisa receber pedidos do Java, executar operações longas (inferência pode
levar minutos), transmitir progresso, permitir cancelamento e ser iniciada e encerrada pelo
Java. Ela roda em uma máquina onde também existem um navegador (páginas web podem tentar
alcançar `localhost`) e possivelmente outros usuários.

## Decisão

1. **Processo separado** com **FastAPI** e **Pydantic**, iniciado, monitorado e encerrado pelo Java.
2. **Rede:** escuta somente em `127.0.0.1`; porta 0 (escolhida pelo SO) e informada ao Java no
   handshake.
3. **Autenticação:** token aleatório de 256 bits gerado pelo Java a cada inicialização, entregue
   pelo stdin, enviado em `Authorization: Bearer`, comparado em tempo constante. Todas as rotas
   são autenticadas, inclusive health check e shutdown.
4. **Proteção contra navegador:** validação do cabeçalho `Host` (apenas `127.0.0.1:<porta>`),
   sem CORS habilitado.
5. **Handshake:** primeira linha do stdout é um JSON com porta, versão da engine e versão do
   contrato. O Java recusa versões de contrato incompatíveis (major diferente).
6. **Contrato versionado:** rotas com prefixo `/v1`; OpenAPI 3.1 em `contracts/engine-api/v1`
   como fonte da verdade (D-06).
7. **Operações longas:** respostas em streaming NDJSON (D-07); o Java fornece o
   `operation_id`; a engine mantém apenas um registro **em memória** das operações em andamento
   para permitir cancelamento.
8. **Cancelamento:** rota de cancelamento por `operation_id` + fechamento da conexão; a engine
   cancela a tarefa e a requisição ao provedor.
9. **Timeouts** configuráveis no Java (conexão, primeiro byte, inatividade de stream).
10. **Encerramento:** rota de shutdown autenticada; fallback de término do processo pelo Java;
    a engine se encerra sozinha ao detectar EOF no stdin (morte do processo Java).
11. **Sem estado persistente e sem acesso a disco do usuário** (D-05): a engine recebe o conteúdo
    filtrado pelo Java; não acessa H2; não grava arquivos além de temporários próprios, se
    estritamente necessários, apagados ao fim da operação.
12. **Sem execução de comandos:** nenhuma rota executa comandos, e nenhum pipeline usa
    `subprocess`/`eval`/`exec` com dados de entrada ou de modelo.
13. **Logs** em stdout/stderr, estruturados, coletados pelo Java; sem token e sem conteúdo
    integral de arquivos.
14. **Distribuição:** executável próprio por SO, sem exigir Python instalado (D-09).

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| stdin/stdout (JSON-RPC) em vez de HTTP | Sem porta, o que é atraente para segurança; mas o documento mestre define HTTP REST, e streaming concorrente + cancelamento exigiriam um protocolo de multiplexação próprio. Mantido como alternativa registrada caso a superfície HTTP se mostre problemática. |
| gRPC | Contratos fortes e streaming nativo, porém acrescenta toolchain de geração de código nos dois lados e foge da definição de REST. |
| Socket Unix / named pipe | Melhor isolamento, mas implementações diferentes por SO (Windows) e suporte heterogêneo no cliente HTTP do JDK. |
| Porta fixa | Conflito com outras aplicações e previsibilidade para atacantes. |
| Token por argumento ou variável de ambiente | Mais fácil de expor via lista de processos ou inspeção do ambiente. |

## Consequências

**Positivas**

- Isolamento de falhas: a engine pode cair e ser reiniciada sem derrubar a aplicação.
- Contrato explícito e testável de forma independente nos dois lados.
- FastAPI + Pydantic validam entradas e geram OpenAPI usado na detecção de divergência.

**Negativas / custos**

- Existe uma porta em loopback durante a execução; mitigada por token, validação de `Host` e
  ausência de CORS.
- Gerenciamento de processo multiplataforma (sinais, término, órfãos) precisa de testes nos três SOs.
- Payloads maiores ao enviar conteúdo de arquivos (limitados pelo Java).

## Critérios de validação

- Testes da engine: requisição sem token → 401; token errado → 401; `Host` inválido → 400/421;
  bind somente em `127.0.0.1`.
- Teste de ciclo de vida (Java): handshake válido; handshake com contrato incompatível é recusado;
  morte do Java (simulada fechando o stdin) encerra a engine; shutdown ordenado não deixa órfão.
- Teste de contrato: exemplos de `contracts/` validados pelos dois lados; OpenAPI gerado pelo
  FastAPI compatível com o contrato.
- Revisão/varredura estática: ausência de `subprocess`, `os.system`, `eval`, `exec` no código da engine
  (exceções documentadas, se algum dia necessárias).
