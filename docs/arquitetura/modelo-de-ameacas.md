# DocGen — Modelo de Ameaças

| Campo | Valor |
|---|---|
| Status | **Proposto** — revisar ao fim de cada fase e auditar na F07 |
| Método | Fronteiras de confiança + STRIDE por componente |
| Relacionados | [Arquitetura geral §9](arquitetura-geral.md#9-segurança), [Matriz de riscos](../planejamento/matriz-de-riscos.md), [Backlog](../planejamento/backlog.md), [SECURITY.md](../../SECURITY.md) |

Cada ameaça tem um **controle implementado em código** e um **teste** que o comprova. Controles
ainda não implementados aparecem com a tarefa do backlog que os entrega — nada aqui descreve
algo como já existente.

## 1. Escopo e premissas

- Aplicação desktop de usuário único, em máquina pessoal.
- O usuário confia no DocGen e no Ollama que instalou; **não** confia no conteúdo que analisa.
- Fora do escopo: malware executando com os privilégios do próprio usuário (já teria acesso a
  tudo que o DocGen acessa), comprometimento do sistema operacional, ataques físicos.
- Itens que dependem de decisões ainda abertas estão marcados com o ID da decisão.

## 2. Ativos

| ID | Ativo | Por que importa |
|---|---|---|
| A1 | Código e documentos dos repositórios do usuário | Confidencialidade (privacidade, segredos) e integridade (não podem ser alterados sem autorização). |
| A2 | Conversas, requisitos, resultados e rascunhos (H2 + pasta de dados) | Confidencialidade e integridade. |
| A3 | Token interno Java ↔ engine | Quem o tem comanda a engine. |
| A4 | Recursos da máquina (CPU, RAM, GPU, disco) | Disponibilidade. |
| A5 | Confiança do usuário nos resultados | Resultados errados ou manipulados levam a decisões erradas. |

## 3. Fontes de ameaça

| ID | Fonte | Capacidade |
|---|---|---|
| F1 | Conteúdo do repositório analisado (código, README, comentários, nomes de arquivo, symlinks) | Escrito por terceiros; pode conter prompt injection, arquivos enormes, links simbólicos maliciosos, segredos. |
| F2 | Anexos enviados pelo usuário (PDF, DOCX…) — pós-MVP | Arquivos malformados, bombas de descompressão, texto com injection. |
| F3 | Saída do modelo de IA | Não confiável por natureza: pode ser incorreta, inválida ou induzida por F1/F2. |
| F4 | Páginas web abertas no navegador do usuário | Podem enviar requisições para `127.0.0.1` (CSRF, DNS rebinding). |
| F5 | Outros usuários locais da mesma máquina | Podem listar processos e tentar conectar em portas de loopback. |
| F6 | Cadeia de suprimentos (dependências Maven/PyPI, modelos baixados) | Código ou artefato comprometido. |

## 4. Fronteiras de confiança

```mermaid
flowchart LR
    subgraph naoconf["Não confiável"]
        repo["Repositório analisado (F1)"]
        anexos["Anexos (F2)"]
        web["Páginas web (F4)"]
        outros["Outros usuários locais (F5)"]
    end
    subgraph app["Confiável — processo Java"]
        guard["Guardião de arquivos"]
        core["Backend + UI"]
        db[("H2 + pasta de dados")]
    end
    subgraph eng["Semiconfiável — engine Python"]
        api["API /v1"]
        pipe["Pipelines"]
    end
    ollama["Ollama (instalado pelo usuário)"]
    modelo["Saída do modelo (F3)"]

    repo -- "B1: leitura filtrada" --> guard
    anexos -- "B1" --> guard
    guard --> core --> db
    core -- "B2: HTTP loopback + token" --> api --> pipe
    pipe -- "B3: HTTP loopback" --> ollama --> modelo
    modelo -- "B4: validação de esquema" --> pipe
    pipe -- "B2: resultado" --> core
    core -- "B5: escrita autorizada" --> repo
    web -. "B6: bloqueado" .-> api
    outros -. "B6: bloqueado" .-> api
```

| Fronteira | Travessia | Controle principal |
|---|---|---|
| B1 | Arquivos do usuário → aplicação | Guardião de arquivos (caminho, symlinks, limites, exclusões, segredos). |
| B2 | Java ↔ engine | Loopback, porta dinâmica, token, `Host`, contrato validado. |
| B3 | Engine ↔ Ollama | Endereço restrito a loopback (D-23). |
| B4 | Saída do modelo → dados estruturados | Validação Pydantic + validação no Java; nunca executada. |
| B5 | Aplicação → arquivos do usuário | Confirmação com diferença, raiz autorizada, hash esperado, backup, escrita atômica. |
| B6 | Terceiros → engine | Token de 256 bits, sem CORS, validação de `Host`. |

A engine é **semiconfiável**: é código do DocGen, mas processa conteúdo não confiável e
saídas de modelo. Por isso ela não recebe acesso ao disco do usuário nem ao banco.

## 5. Ameaças, controles e testes

Legenda STRIDE: **S** falsificação, **T** adulteração, **R** repúdio, **I** divulgação de
informação, **D** negação de serviço, **E** elevação de privilégio.

### 5.1. Guardião de arquivos (B1, B5)

| ID | STRIDE | Ameaça | Controle | Teste / tarefa | Risco |
|---|---|---|---|---|---|
| T-01 | I, T | Path traversal (`../`) leva leitura ou escrita para fora da raiz | `toRealPath` + verificação de contenção na raiz autorizada | EP02-T05, EP05-T07 | R-12 |
| T-02 | I, T | Link simbólico aponta para fora da raiz (ex.: `~/.ssh`) | Varredura com `NOFOLLOW_LINKS`; links ignorados e relatados | EP05-T01 | R-12 |
| T-03 | I | Segredos (`.env`, chaves, tokens) enviados ao modelo ou guardados em resultados | Exclusão por nome + redação por conteúdo + relatório ao usuário | EP05-T03, EP05-T04 | R-11 |
| T-04 | D | Arquivos gigantes, milhares de arquivos ou loops travam a análise | Limites de quantidade, profundidade, tamanho por arquivo e total; detecção de binários | EP05-T01, EP05-T05 | R-23 |
| T-05 | T | Escrita sobrescreve arquivo do usuário sem autorização ou após alteração concorrente | Confirmação com diferença; hash esperado; backup; escrita atômica | EP05-T07, EP07-T06 | R-13 |
| T-06 | T | Nome de arquivo malicioso (caracteres de controle, nomes reservados do Windows) quebra a UI ou a escrita | Normalização e exibição escapada; rejeição de nomes inválidos na escrita | EP11-T02 | R-12 |

### 5.2. Comunicação Java ↔ engine (B2, B6)

| ID | STRIDE | Ameaça | Controle | Teste / tarefa | Risco |
|---|---|---|---|---|---|
| T-07 | S, E | Página web ou processo local chama a engine | Token de 256 bits por sessão, comparação em tempo constante, todas as rotas autenticadas | EP03-T04 | R-14 |
| T-08 | S | DNS rebinding faz o navegador alcançar a engine com outro nome de host | Validação do cabeçalho `Host`; sem CORS | EP03-T04 | R-14 |
| T-09 | I | Token exposto em linha de comando, variável de ambiente ou log | Token entregue pelo stdin; filtro de logs; teste que procura o token nos logs | EP01-T05, EP03-T03 | R-21 |
| T-10 | S | Outro processo ocupa a porta e recebe as requisições (com o token) | Porta escolhida pela própria engine (porta 0) e informada pelo handshake do processo filho; monitoramento do processo | EP03-T03, EP03-T07 | R-14 |
| T-11 | T | Resposta da engine fora do contrato é aceita pelo Java | Validação do resultado no Java; verificação de versão do contrato no handshake | EP03-T07, EP03-T09 | R-07 |
| T-12 | D | Engine travada bloqueia a aplicação | Timeouts de conexão, primeiro byte e inatividade; reinício com backoff; UI nunca bloqueada | EP03-T07, EP03-T08 | R-08 |
| T-13 | D | Engine órfã continua rodando após a JVM morrer | Vigia de EOF no stdin; shutdown ordenado com fallback | EP03-T06 | R-08 |

### 5.3. Engine, modelo e conteúdo (B3, B4)

| ID | STRIDE | Ameaça | Controle | Teste / tarefa | Risco |
|---|---|---|---|---|---|
| T-14 | E, T | Prompt injection no repositório induz o modelo a "agir" | Modelo sem capacidade de ação: nenhuma rota escreve, executa ou acessa rede; ferramentas de chat só pós-MVP com lista permitida e confirmação no Java | EP11-T02 | R-10 |
| T-15 | I | Injection faz o modelo incluir dados em URL de imagem/link que, ao ser renderizada, exfiltra o conteúdo | Visualizador não carrega recurso remoto (D-13) | EP09-T04 | R-10, R-25 |
| T-16 | T | Saída do modelo inválida ou manipulada é tratada como dado confiável | Esquema + validação Pydantic + validação no Java; nova tentativa limitada; erro explícito | EP04-T08 | R-02 |
| T-17 | E | Comando sugerido pela IA ou código do repositório é executado | Nenhuma rota de execução; proibição de `subprocess`/`eval`/`exec` verificada por varredura; manifestos analisados apenas estaticamente | Varredura do critério de validação do ADR 0004; EP06-T02; EP11-T02 | R-22 |
| T-18 | I | Ollama configurado para endereço remoto envia dados para fora | Endereço do Ollama restrito a loopback (D-23) | EP04-T04 | R-25 |
| T-19 | D | Anexo malformado ou bomba de descompressão trava a extração (pós-MVP) | Limites de tamanho e tempo; extração isolada por arquivo | EP-15 | R-23 |
| T-20 | R | Usuário não consegue saber de onde veio um resultado | Resultado registra modelo, parâmetros, versão do prompt e lista de arquivos do contexto | EP06-T04, EP07-T02 | R-02 |

### 5.4. Dados locais e cadeia de suprimentos

| ID | STRIDE | Ameaça | Controle | Teste / tarefa | Risco |
|---|---|---|---|---|---|
| T-21 | I | Outro usuário local lê banco, rascunhos ou logs | Pasta de dados no diretório do usuário; permissões restritas ao dono na criação (onde o SO suportar) | EP01-T04 | — |
| T-22 | T, D | Duas instâncias corrompem o banco | Bloqueio de instância única | EP01-T04 | R-09 |
| T-23 | T | Dependência comprometida | Versões fixadas, lockfile com hashes, Dependabot, pip-audit, poucas dependências justificadas | EP10-T05 | R-24 |
| T-24 | I | Dependência com telemetria envia dados para fora | Política de dependências; teste de ausência de tráfego de saída | EP10-T03 | R-25 |
| T-25 | T | Modelo baixado adulterado | Download feito pelo próprio Ollama a partir do registro escolhido pelo usuário; DocGen exibe origem antes do download | EP04-T04 | — |

## 6. Riscos aceitos e limitações conhecidas

| Item | Motivo |
|---|---|
| Detecção de segredos é melhor esforço (T-03) | Não existe detecção completa; o controle complementar é mostrar ao usuário exatamente o que será enviado — ao modelo **local**. |
| API do Ollama sem autenticação (R-26) | Fora do controle do DocGen; o DocGen não amplia a exposição. |
| Prompt injection não é "resolvida" (T-14) | Nenhuma técnica a elimina; a arquitetura limita o impacto ao conteúdo de um rascunho revisado por humano. |
| Integridade de modelos depende do Ollama (T-25) | O DocGen não reimplementa a distribuição de modelos. |

## 7. Manutenção deste documento

- Toda funcionalidade nova que cruza uma fronteira (B1–B6) atualiza este documento no mesmo PR.
- Na F07, cada linha da seção 5 é conferida contra o código e o teste existentes.
