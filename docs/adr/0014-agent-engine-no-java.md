# ADR 0014 — Agent Engine: laço no Java e escrita por conjuntos de alterações

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-19) |
| Data | 2026-12-19 |
| Autor | Bruno Correia |
| Decisões relacionadas | D-36, D-37, D-38 |

## Contexto

O pedido introduz agentes especializados (Orchestrator, Planner, Executor, Reviewer, Debugger,
Documenter, Memory Agent) e um fluxo com aprovação humana. A v0.1 já define que só o Java lê e
escreve arquivos do usuário (D-05) e que toda escrita passa pelo `AuthorizedWriter` (ADR 0010). O
conteúdo dos arquivos, da memória e a saída dos modelos são dados não confiáveis.

## Decisão

1. **O laço dos agentes roda no Java.** A engine Python é sem estado: recebe um passo (papel,
   contexto já filtrado, ferramentas permitidas) e devolve uma resposta estruturada, validada nos
   dois lados.
2. **O modelo só propõe.** Ferramentas (ler trecho, buscar memória, propor alteração, pedir comando)
   são código Java com política própria; o modelo pede, o Java decide e registra.
3. **Ferramentas não são agentes.** Busca, leitura de arquivo e indexação são ferramentas.
4. **Orchestrator determinístico:** escolhe agentes pela máquina de estados, sem chamar modelo.
   O Memory Agent busca de forma determinística e usa o modelo só para resumir.
5. **Agentes são extensões:** cada um é um `AgentDefinition` registrado no Spring; adicionar um
   agente não muda o Core. Os agentes falam com o modelo pela porta `AgentModelGateway`, nunca
   direto com o Ollama.
6. **Escrita pelo Executor:** um **conjunto de alterações** (criar, modificar, remover) mostrado
   como diff e aprovado pelo usuário; cada arquivo passa pelo `AuthorizedWriter` (raiz autorizada,
   hash esperado, escrita atômica, versão anterior guardada). Remoção é operação destrutiva e exige
   aprovação específica. O DocGen não cria commits nem branches.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Laço na engine Python (LangGraph ou similar) | A engine precisaria de acesso a arquivos e estado; quebra D-05 e espalha a política de segurança por dois processos. |
| Orchestrator escolhido pelo modelo | Fluxo não reproduzível e sujeito a injeção de prompt. |
| Commits automáticos no git | Segunda superfície de escrita (`.git`) e decisões de histórico que pertencem ao usuário. |

## Consequências

**Positivas**

- Uma única fronteira de segurança, no Java, já auditada na v0.1.
- Fluxo testável de ponta a ponta com um provedor falso roteirizado.

**Negativas / custos**

- Mais chamadas Java ↔ engine (uma por passo).
- Modelos locais pequenos podem falhar em seguir a saída estruturada; a falha precisa ser clara.

## Critérios de validação

- Teste: pedido de ferramenta fora da lista do papel é recusado e auditado.
- Teste: conteúdo hostil vindo de arquivo ou memória não muda a política nem as ferramentas.
- Teste: conjunto de alterações com hash divergente não escreve nada.
