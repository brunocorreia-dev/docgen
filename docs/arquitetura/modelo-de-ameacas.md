# DocGen — Modelo de Ameaças

| Campo | Valor |
|---|---|
| Status | **Proposto** — revisar ao fim de cada fase e auditar na F07 |
| Método | Fronteiras de confiança + STRIDE por componente |
| Relacionados | [Arquitetura geral §9](arquitetura-geral.md#9-segurança), [Matriz de riscos](../planejamento/matriz-de-riscos.md), [Backlog](../planejamento/backlog.md), [SECURITY.md](../../SECURITY.md), [Arquitetura de destino §12](../architecture/target-architecture.md#12-segurança), [Plano de migração §6](../implementation/migration-plan.md#6-riscos) |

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
| B5 | Aplicação → arquivos do usuário | Confirmação com diferença, raiz autorizada, hash esperado, arquivo anterior guardado como versão no banco cifrado (ADR 0010), escrita atômica. |
| B6 | Terceiros → engine | Token de 256 bits, sem CORS, validação de `Host`. |
| B7 | Navegador e processos locais → API local do Java (modo servidor, [ADR 0012](../adr/0012-api-rest-local.md)) | Loopback, token (CLI), cookie `SameSite=Strict` obtido por código de uso único (GUI), validação de `Host` e `Origin`, sem CORS, limites de corpo e de taxa. |
| B8 | Vault do usuário ↔ Memory Engine ([ADR 0016](../adr/0016-memory-engine-markdown-e-bm25.md)) | Leitura e escrita só em `DocGen/`; hash por nota; escrita atômica; conteúdo tratado como dado não confiável. |
| B9 | Core → processos de comandos declarados ([ADR 0015](../adr/0015-execucao-de-comandos-permitidos.md)) | Só ids declarados pelo usuário no DocGen; sem shell; sem argumentos do modelo; aprovação; timeout; saída mascarada; auditoria. |
| B10 | Executor → arquivos do usuário (conjuntos de alterações, [ADR 0014](../adr/0014-agent-engine-no-java.md)) | Os controles de B5 por arquivo; hash de todos os arquivos conferido antes da primeira escrita; remoção com aprovação específica; auditoria. |

A engine é **semiconfiável**: é código do DocGen, mas processa conteúdo não confiável e
saídas de modelo. Por isso ela não recebe acesso ao disco do usuário nem ao banco.

As fronteiras B7 a B10 vêm da transformação CLI-first (2026-12-19). Cada ameaça da seção 5.5 indica a
tarefa do [roadmap do backend](../implementation/backend-roadmap.md) que entrega o controle e o teste.
Os controles de B9 e B10 entraram na B7.2, e a seção 7.1 os confere um a um.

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
| T-05 | T | Escrita sobrescreve arquivo do usuário sem autorização ou após alteração concorrente | Confirmação com diferença; hash esperado; arquivo anterior guardado como versão do documento, e recusa de substituir o que não pode ser guardado (ADR 0010); escrita atômica | EP05-T07, EP07-T06 | R-13 |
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
| T-17 | E | Comando sugerido pela IA ou código do repositório é executado | Nenhuma rota de execução; proibição de `subprocess`/`eval`/`exec` verificada por varredura; manifestos analisados apenas estaticamente. **Revisto pelo [ADR 0015](../adr/0015-execucao-de-comandos-permitidos.md):** a engine continua sem execução; no Java, só comandos declarados pelo usuário (T-39 a T-42, T-51 e T-52) | Varredura do critério de validação do ADR 0004; EP06-T02; EP11-T02; B7-T5 | R-22 |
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
| T-26 | I | Cópia da pasta de dados ou do banco (backup do sistema, sincronização em nuvem, disco ou notebook perdido) revela conversas, rascunhos e requisitos | Banco cifrado com AES (`CIPHER=AES`), chave aleatória de 256 bits selada com DPAPI no Windows e, no macOS e no Linux, com AES-256-GCM por uma chave guardada no Keychain ou no Secret Service (ADR 0009); backups de migração são cópias do banco cifrado (ADR 0008). Sem cofre utilizável, a chave fica num arquivo só do dono, com aviso nas configurações, e vai para o cofre com uma chave nova quando ele aparecer | v0.2 | — |
| T-27 | I | Backups e trace antigos em texto puro sobrevivem à adoção da cifra | Conversão automática apaga os backups em texto puro e o arquivo de trace; trace em arquivo desligado (ADR 0008) | v0.2 | — |
| T-28 | D | Chave perdida, de outra conta ou cujo item do cofre sumiu ou foi negado impede abrir os dados | Partida recusada com mensagem clara; nada é alterado nem apagado; arquivo de chave nunca sobrescrito, salvo pela troca conferida da promoção ao cofre; uma chave selada pelo cofre nunca volta a arquivo (ADR 0008, ADR 0009) | v0.2 | — |

### 5.5. Núcleo CLI-first: API local, vault, comandos e Executor (B7–B10)

| ID | STRIDE | Ameaça | Controle | Teste / tarefa | Risco |
|---|---|---|---|---|---|
| T-29 | S, E | Página aberta no navegador chama a API local (CSRF) | Cookie `HttpOnly; SameSite=Strict`; `Origin` conferido nos métodos que alteram estado; token para a CLI; sem CORS | B4-T3, B4-T7 | R-M3 |
| T-30 | S | DNS rebinding faz o navegador alcançar a API com outro nome de host | `Host` aceito só como `127.0.0.1`, `localhost` ou `[::1]` com a porta do servidor, antes de qualquer processamento | B4-T3, B4-T7 | R-M3 |
| T-31 | I | Token do arquivo de descoberta lido por outro usuário local ou exposto em log | Arquivo com permissão só do dono, removido no encerramento; token fora de argumentos e variáveis de ambiente; máscara nos logs | B4-T2 | R-M3 |
| T-32 | S | Código de lançamento da GUI reutilizado ou capturado do histórico do navegador | Código no fragmento da URL (não chega a logs de servidor), uso único, validade de 60 s | B4-T3 | R-M3 |
| T-33 | D | Muitas requisições, corpos grandes ou páginas enormes derrubam o servidor | Limite de corpo, de taxa e de tamanho de página; conexões SSE limitadas | B4-T6 | — |
| T-34 | I | API ligada a um endereço de rede por engano | `127.0.0.1` por padrão; outro endereço só por configuração explícita, com aviso na partida | B4-T2 | R-M3 |
| T-35 | I | Erro da API expõe stack trace, caminhos ou dados internos | Problem Details com mensagem pública; detalhe só no log mascarado | B4-T6 | — |
| T-36 | T | DocGen sobrescreve ou apaga uma nota pessoal do vault | Escrita só em `DocGen/`; nota com hash divergente nunca sobrescrita (vira proposta); desconectar não apaga nada | B5-T2 | R-M9 |
| T-37 | I, T | Link simbólico ou caminho relativo no vault leva leitura ou escrita para fora | Mesma política de caminhos do guardião (`toRealPath`, `NOFOLLOW_LINKS`, contenção na raiz) | B5-T2 | R-12 |
| T-38 | E | Nota do vault, arquivo ou memória com injeção de prompt muda o comportamento dos agentes | Conteúdo recuperado sempre delimitado como dado; políticas, ferramentas e permissões definidas no Java e nunca derivadas do conteúdo. **Feito na B7.1 para o Planner:** só 4 ferramentas, todas de leitura; pedido fora da lista recusado e auditado; a proposta de nota que ninguém aprovou não entra no contexto; riscos conferidos pelo Java marcados com `[DocGen]`. Um modelo enganado ainda pode propor um plano ruim: por isso nada roda sem a aprovação do plano | B5-T5, B7-T1 | R-M5 |
| T-39 | E | Modelo induz a execução de um comando arbitrário | Modelo só pede comandos pelo id; sem argumentos vindos do modelo; sem shell; aprovação por execução salvo pré-aprovação do usuário | B7-T5 | R-M4 |
| T-40 | E | Repositório malicioso define os próprios comandos | Comandos guardados nas configurações do DocGen pelo usuário; nunca lidos de arquivos do repositório analisado | B7-T5 | R-M4 |
| T-41 | D | Comando trava ou consome a máquina | Timeout com encerramento da árvore de processos; saída limitada | B7-T5 | R-M4 |
| T-42 | I | Saída de comando com segredos vai para o log ou para o modelo | Máscara do `SensitiveDataMasker` e redação do `SecretRedactor` antes de guardar ou enviar | B7-T5 | R-11 |
| T-43 | T | Conjunto de alterações escreve fora da raiz, em `.git` ou em arquivo sensível | `AuthorizedWriter` por arquivo; `.git` e arquivos sensíveis recusados | B7-T4 | R-13 |
| T-44 | T | Arquivo muda entre a aprovação e a escrita | Hash esperado de todos os arquivos conferido antes da primeira escrita; qualquer divergência cancela o conjunto inteiro | B7-T4 | R-13 |
| T-45 | R | Usuário não consegue saber o que os agentes fizeram | Trilha de auditoria de transições, aprovações, escritas e comandos | B3-T5 | — |
| T-46 | T | Retomada depois de uma queda repete escritas ou comandos | Checkpoint por etapa; retomada só explícita, depois de conferir hashes (ADR 0013) | B3-T4 | — |
| T-47 | D, E | Manifesto hostil (entidades XML, XML ou TOML profundo, milhares de módulos, curingas que explodem) trava o DocGen ou o faz ler outro arquivo | Manifesto lido só como dado, com parser, sem DTD nem entidades e sem executar o build; limites de módulos, dependências e curingas; um manifesto inválido vira um módulo com `error` | B6-T1 | — |
| T-48 | I | A busca de trechos entrega um arquivo ignorado ou sensível, ou serve para adivinhar um segredo por tentativa | Só arquivos que o guardião libera; segredos trocados no arquivo inteiro antes de cortar e indexar; o índice guarda termos e linhas, não o código, e só em memória | B6-T4 | R-11 |
| T-49 | T | O modelo grava `[REDACTED]` no lugar de um segredo que ele não viu | Modificações só por trecho sobre o arquivo real; proposta que acrescenta o marcador é recusada (D-48) | B7-T4 | — |
| T-50 | S, T | O diff mostra uma coisa e o arquivo contém outra (caracteres de direção de texto, invisíveis ou de controle) | Proposta com esses caracteres novos é recusada; a CLI escapa o que imprime; avisos `[DocGen]` calculados pelo Java | B7-T4 | — |
| T-51 | E | Sessão da GUI roubada, ou script numa página atrás do proxy de desenvolvimento, declara um comando e o executa | Declarar, remover e ligar comandos exige o token do servidor e recusa o que vem de um navegador, mesmo com o token (D-48) | B7-T5 | R-M4 |
| T-52 | E, I | Um comando aprovado executa código escrito pelo modelo ou lê credenciais do terminal | Cada alteração é aprovada como diff antes de qualquer comando; ambiente montado por lista do que passa; execução desligada por padrão. O DocGen não é um sandbox (seção 6) | B7-T4, B7-T5 | R-M4 |
| T-53 | S, T | Texto num arquivo do projeto convence o Reviewer a aprovar, ou o modelo esconde o que não viu | A revisão não autoriza nada: cada diff já foi aprovado pelo usuário e as verificações rodam à parte. O veredito é calculado pelo Java a partir dos achados; achados `[DocGen]` saem por regra e dizem os arquivos que o modelo não recebeu e as verificações que não valem para os arquivos de agora (D-49) | B7-T6 | — |
| T-54 | E | A saída de um teste ou um arquivo leva o Debugger ou o Documenter a mudar o que ninguém pediu | A correção é uma operação que o usuário aprova antes de virar etapa, e cada diff dela é aprovado de novo; o Documenter só muda arquivos de documentação, conferido pelo Java; limite de rodadas de correção (D-49) | B7-T6 | R-13 |
| T-55 | T, I | O modelo grava na memória uma nota falsa ou com segredo, que passa a orientar as próximas tarefas | Notas escritas por modelo são só propostas, fora da busca até o usuário aprovar; o relatório automático é montado pelo Java e só existe se a tarefa terminou; título e corpo passam pela redação de segredos antes de qualquer corte; nota lida é dado, não instrução (D-45, D-49) | B7-T6 | R-11 |
| T-56 | T, E | Um arquivo da pasta em que o DocGen é iniciado, quase sempre um repositório, muda a configuração dele ou o programa que ele executa | Configuração lida só de dentro do pacote; outra só por propriedade de sistema, variável de ambiente ou argumento de quem inicia o DocGen; a engine roda na pasta de dados; um programa sem pasta no nome é procurado só no `PATH` | `StartFolderTest`, `WindowsProgramsTest` | R-M4 |

## 6. Riscos aceitos e limitações conhecidas

| Item | Motivo |
|---|---|
| Detecção de segredos é melhor esforço (T-03) | Não existe detecção completa; o controle complementar é mostrar ao usuário exatamente o que será enviado — ao modelo **local**. |
| API do Ollama sem autenticação (R-26) | Fora do controle do DocGen; o DocGen não amplia a exposição. |
| Prompt injection não é "resolvida" (T-14) | Nenhuma técnica a elimina; a arquitetura limita o impacto ao conteúdo de um rascunho revisado por humano. |
| Integridade de modelos depende do Ollama (T-25) | O DocGen não reimplementa a distribuição de modelos. |
| Chave do banco em arquivo quando não há cofre (T-26) | No Linux sem Secret Service (SSH, WSL, servidor, chaveiro bloqueado sem como perguntar), a chave fica num arquivo só do dono, e quem copia a pasta de dados inteira leva a chave junto. As configurações e o log avisam, e a chave vai para o cofre na primeira partida em que ele puder ser usado (ADR 0009). |
| Secret Service não separa aplicativos (T-26) | Qualquer processo do usuário na sessão lê o item do DocGen. Malware na própria conta já está fora do escopo (seção 1). |
| Novo pedido de acesso ao Keychain a cada atualização no macOS (T-28) | Sem assinatura (D-22), cada versão é outro aplicativo para o macOS, que pede de novo autorização para ler o item. Negar impede a partida até o usuário autorizar. |
| A pasta de dados não abre em outro computador (T-28) | O item do cofre (ou o DPAPI) fica no sistema de origem. Perder o item, reinstalar o sistema ou apagar o chaveiro torna os dados irrecuperáveis. Exportação protegida por senha é trabalho futuro (ADR 0009). |
| Cifra sem integridade autenticada (T-26) | O AES-XTS do H2 não autentica os blocos; adulterar o arquivo sem a chave corrompe dados, mas não produz conteúdo escolhido (ADR 0008). |
| Comando declarado roda com os privilégios do usuário (T-52) | O DocGen não é um sandbox. Um comando de testes executa o código do projeto, inclusive o que o modelo escreveu e o usuário aprovou; com um comando pré-aprovado, aprovar o diff é também aprovar que ele rode (D-48). |
| Loopback sem TLS | Ler o tráfego de loopback exige rodar como o usuário, o que está fora do escopo (seção 1); o token autentica cada chamada (ADR 0008). |

## 7. Conferência da Fase 07 (2026-12-11)

Cada linha da seção 5 foi conferida contra o código e os testes do PR #21. "Coberto" quer dizer
controle implementado e teste automatizado que falha se o controle sumir; "parcial" diz o que falta.
Os testes Java ficam em `docgen-backend/src/test` e `docgen-desktop/src/test`; os da engine, em
`docgen-ai/tests`.

| ID | Situação | Controle conferido | Testes |
|---|---|---|---|
| T-01 | Coberto | `RepositoryPathPolicy` (caminho real, áreas sensíveis, sobreposição com a pasta de dados) e `AuthorizedWriter` (sem `..`, sem caminho absoluto, contenção na raiz) | `RepositoryPathPolicyTest`, `AuthorizedWriterTest.refusesTargetsOutsideTheRoot` |
| T-02 | Coberto | Varredura sem seguir links; arquivo trocado por link entre inventário e leitura não é lido | `FileGuardianTest` (links dentro e fora da raiz, laço, troca por link), `AdversarialRepositoryTest` |
| T-03 | Coberto (melhor esforço, seção 6) | Arquivos sensíveis por nome, redação por conteúdo, relatório de incluídos e excluídos na interface e em `docgen analyze` (texto e JSON) | `SensitiveFilesTest`, `SecretRedactorTest`, `FileGuardianTest`, `AdversarialRepositoryTest` (chaves de nuvem, token do GitHub, chave privada e `.env` plantados), `AnalyzeContextTextTest`, `cli-smoke-test.sh` (o segredo do `.env` não aparece na saída nem no log) |
| T-04 | Coberto | Limites de entradas, profundidade, tamanho por arquivo e total; binários; tipos especiais (FIFO) não abertos | `FileGuardianTest.respectsDepthAndEntryLimits`, `AdversarialRepositoryTest` (FIFO, arquivo esparso de 8 GB, aninhamento além do limite, com prazo de 20 s) |
| T-05 | Coberto | Confirmação, hash revisado, arquivo anterior guardado como versão, escrita atômica | `AuthorizedWriterTest`, `DocumentServiceTest`, `DocumentsViewModelTest` |
| T-06 | Coberto (corrigido na F07) | Exibição: `SafeText` mostra caracteres de controle, quebras de linha e marcas bidirecionais como escapes nos nomes, caminhos e no relatório; na CLI, `Output.safe()` faz o mesmo em todo texto impresso, e o JSON chega escapado pelo próprio formato. Escrita: nome com esses caracteres, terminado em ponto ou espaço, ou reservado no Windows é recusado (`INVALID_NAME`). Na engine, o cabeçalho de cada arquivo troca todo caractere não imprimível | `SafeTextTest`, `OutputTest`, `AuthorizedWriterTest.refusesNamesThatAreInvalidOrMisleading`, `test_prompt_injection.py::test_a_path_cannot_end_or_forge_the_header_line` |
| T-07 | Coberto | Token de 256 bits por sessão, comparação em tempo constante, todas as rotas autenticadas | `test_security.py`, `test_engine_process.py::test_requests_without_the_token_are_refused`, `EngineLifecycleTest` |
| T-08 | Coberto | Cabeçalho `Host` validado antes do token; sem CORS; sem rotas de documentação | `test_security.py`, `test_engine_process.py::test_requests_with_another_host_are_refused` |
| T-09 | Coberto (corrigido na F07) | Token pelo stdin; logs mascarados; a mensagem de falha da engine passa pela mesma máscara antes de chegar ao status exibido | `EngineStartFailureTest.theTokenGoesThroughStdinOnly`, `TokenNeverLoggedTest` (engine que tenta vazar o token pelo stderr e pela mensagem de falha), `SensitiveDataMaskerTest`, `test_engine_process.py::test_the_token_never_appears_in_the_output` |
| T-10 | Coberto | Porta 0 escolhida pela engine e informada no handshake; escuta só em loopback | `test_runtime.py::test_the_socket_listens_on_loopback_only`, `test_engine_process.py::test_only_the_loopback_interface_accepts_connections` |
| T-11 | Coberto | Versão do contrato no handshake; respostas e eventos validados no Java | `EngineStartFailureTest` (contrato incompatível, handshake fora do contrato), `EngineClientTest` (resposta fora do contrato, salto de sequência, linha quebrada), `EngineContractTest` |
| T-12 | Coberto | Timeouts de requisição e de inatividade do stream; reinício com limite; nenhuma chamada bloqueante na thread da interface | `EngineClientTest.aSlowAnswerTimesOut`, `aStreamThatGoesQuietTimesOut`, `EngineLifecycleTest`, `NoBlockingCallOnUiThreadTest` |
| T-13 | Coberto | A engine sai ao perder o stdin; parada ordenada com fallback | `test_engine_process.py::test_closing_stdin_stops_the_process`, `EngineLifecycleTest.theEngineExitsWhenTheJavaProcessDies`, `stopLeavesNoProcessBehind` |
| T-14 | Coberto (risco aceito, seção 6) | Conteúdo emoldurado como dado com marcador aleatório; nenhuma rota age por conta do modelo; resposta vira rascunho revisado | `test_prompt_injection.py` (análise, documentos e chat), `test_pipelines.py::test_file_contents_are_framed_as_untrusted_data`, `test_context.py` |
| T-15 | Coberto | Visualizador sem `WebView`, sem imagens, sem abrir links | `MarkdownParserTest`, `ForbiddenUiCallsTest` |
| T-16 | Coberto | Esquema enviado ao modelo, validação Pydantic com campos extras recusados, nova tentativa limitada, validação no Java | `test_generation.py`, `test_pipelines.py::test_invalid_model_output_ends_with_output_invalid`, `EngineClientTest` |
| T-17 | Coberto (ampliado na F07) | Nenhuma rota de execução; `subprocess`/`eval`/`exec` proibidos na engine; no Java, só o gerenciador da engine e o `CommandProcess` (comando declarado pelo usuário, T-39 a T-42) iniciam processo, sem shell | `test_forbidden_calls.py`, `NoProcessExecutionTest`, `ForbiddenUiCallsTest` |
| T-18 | Coberto | Endereço do Ollama restrito a loopback; variáveis de proxy ignoradas | `test_runtime.py::test_an_ollama_address_outside_loopback_is_refused`, `test_ollama_provider.py::test_refuses_anything_but_loopback_http`, `test_ignores_proxy_variables` |
| T-19 | Fora do escopo do MVP | Anexos são pós-MVP (EP-15) | — |
| T-20 | Coberto | Relatórios e versões de documento guardam modelo, parâmetros, versão do prompt e arquivos do contexto | `AnalysisServiceTest`, `DocumentServiceTest`, `EngineAiPipelinesTest` |
| T-21 | Coberto | Pasta de dados criada e corrigida para acesso só do dono (POSIX); pasta de outro usuário ou link recusados | `DataDirectoryTest` |
| T-22 | Coberto | Bloqueio de instância única, inclusive entre processos | `SingleInstanceLockTest` |
| T-23 | Coberto | Versões fixadas, `uv.lock` com hashes e `uv sync --locked`, Dependabot, pip-audit, osv-scanner, CodeQL e gitleaks no CI | `.github/workflows/security.yml`, `python.yml`, `.github/dependabot.yml` |
| T-24 | Coberto | Sem tráfego de saída fora de loopback; telemetria do FastAPI desligada | `test_no_egress.py`, `EngineStartFailureTest.engineDoesNotInheritInterpreterOrTelemetryVariables` |
| T-25 | Coberto (corrigido na F07) | O download é feito pelo Ollama; a confirmação mostra a origem lida do nome do modelo (registro oficial ou host de terceiros) | `ModelsViewModelTest.theConfirmationNamesWhereTheModelComesFrom` |

Achados da auditoria, todos corrigidos no PR #21:

- **T-09:** uma engine que repetisse o token na mensagem de falha do handshake fazia o token
  aparecer no status mostrado ao usuário. A mensagem agora passa pela máscara dos logs.
- **T-06:** nomes de arquivo com controle ou marcas bidirecionais apareciam sem escape na interface;
  um nome com crase podia fechar o trecho de código no relatório e virar Markdown. A escrita aceitava
  nomes reservados do Windows e terminados em ponto ou espaço.
- **Logs:** uma mensagem com quebra de linha vinda de fora (erro da engine, nome de arquivo) podia
  forjar uma linha de log. Mensagens agora ficam em uma linha, com quebras escapadas.
- **Código-fonte:** três caracteres invisíveis (BOM e espaço de largura zero) estavam escritos
  literalmente no código; viraram escapes, e `NoHiddenCharactersInSourcesTest` recusa novos
  (ataque "Trojan Source", CVE-2021-42574).
- **T-25:** a confirmação de download não dizia de onde o modelo viria.

### 7.1. Conferência da B7.2 (2026-12-22)

Alterações de arquivos e comandos declarados. Os testes ficam em `docgen-backend/src/test`.

| ID | Situação | Controle conferido | Testes |
|---|---|---|---|
| T-39 | Coberto | A ferramenta `run_command` só aceita o nome exato de um comando declarado e ligado; nome desconhecido ou texto a mais não roda; sem comandos ligados, a ferramenta não existe para o modelo e a chamada é recusada e auditada | `ExecutionAgentsTest.onlyTheNameOfADeclaredCommandRunsAndOnlyOncePerStep`, `withCommandsOffTheToolDoesNotExistAndACallToItIsAudited` |
| T-40 | Coberto | A declaração só existe no banco do DocGen e só `CommandService` a escreve, com o usuário como autor na auditoria; nada é lido do repositório | `CommandServiceTest.nothingIsAllowedUntilTheUserTurnsItOn` |
| T-41 | Coberto | Prazo por comando; o processo e seus filhos recebem um pedido de término e depois são mortos; só os últimos 64 KB da saída ficam na memória; entrada fechada, para uma pergunta não travar | `CommandProcessTest` (prazo com filho, parada, saída longa, filho que segura a saída, comando que pergunta) |
| T-42 | Coberto (melhor esforço, seção 6) | `SecretRedactor` e `SensitiveDataMasker` antes de guardar; depois de um corte, a saída recomeça numa linha inteira; um argumento com cara de segredo é recusado na declaração | `CommandProcessTest.aLongOutputKeepsItsEndAndSecretsAreMasked`, `CommandServiceTest.refusesNamesLinesAndTimeoutsThatAreNotValid` |
| T-43 | Coberto | `ChangePreparer` recusa caminho fora da raiz, em `.git`, sensível ou ignorado antes de o usuário ver o diff, e `AuthorizedWriter` confere de novo em cada escrita, sem seguir links | `ChangeSetTest`, `AuthorizedWriterTest` |
| T-44 | Coberto | Hash de todos os arquivos conferido antes da primeira escrita; uma divergência não grava nada e a etapa é proposta de novo; uma escrita que falha desfaz as anteriores, e o que não pôde ser desfeito é dito pelo nome (`ROLLBACK_INCOMPLETE`) | `ChangeSetTest`, `ExecutionFlowTest.rejectedOrOutdatedChangesAreProposedAgainAndTakeTheirDeletionWithThem`, `ChangeApplierFailureTest` |
| T-49 | Coberto | Edição por trecho sobre o arquivo real; proposta que acrescenta o marcador é recusada | `ChangeSetTest` |
| T-50 | Coberto | Caractere invisível, de controle ou de direção de texto novo é recusado; o diff mostra mudança só de fim de linha | `ChangeSetTest`, `UnifiedDiffTest` |
| T-51 | Coberto | Declarar, remover e ligar comandos responde `403 TOKEN_REQUIRED` a uma sessão, antes de qualquer consulta. O proxy de desenvolvimento da GUI também tem o token: por isso uma requisição com `Origin` ou `Sec-Fetch-*`, que a página não pode tirar, é recusada mesmo com ele. Não cobre um processo do próprio usuário que leia `server.json` (seção 1) nem um proxy alterado para remover esses cabeçalhos | `ExecutionsApiTest` (`aSessionReadsTheCommandsButCannotChangeThem`, `theTokenIsNotEnoughForAPageBehindTheDevelopmentProxy`), `ContractConformanceTest` |
| T-52 | Coberto no que é possível (risco aceito, seção 6) | Execução desligada até o usuário ligar; ambiente por lista do que passa; a aprovação perde o valor se a declaração mudar, se os comandos forem desligados ou se a pré-aprovação que a sustentava for retirada; um tempo-limite reduzido vale para o que já estava aprovado | `CommandProcessTest.onlyVariablesABuildNeedsArePassedOn`, `ExecutionFlowTest` (`anApprovalIsVoidWhenTheDeclarationChangedOrCommandsWereTurnedOff`, `aWithdrawnPreapprovalNoLongerLetsItsOperationRun`, `whatChangedWhileAVerificationWaitedIsAskedAgainBeforeAnyOfThemRuns`), `ExecutionAgentsTest.aPreapprovalWithdrawnWhileTheModelWorksMakesTheCommandAsk` |

### 7.2. Conferência da B7.3 (2026-12-22, revista em 2026-12-23 e 2026-12-24)

Revisão, correção, documentação e memória da tarefa. Os testes ficam em `docgen-backend/src/test`.

| ID | Situação | Controle conferido | Testes |
|---|---|---|---|
| T-53 | Coberto no que é possível (risco aceito na D-49) | O modelo não escreve o veredito: ele sai dos achados. Os achados por regra são marcados como do DocGen e dizem os arquivos que o modelo não recebeu; uma revisão que falha guarda esses achados e o histórico diz que não houve revisão. Uma verificação só é mostrada ao Reviewer se rodou no conteúdo que está no disco, e o relatório da própria tarefa não chega a ele; mudar um arquivo ignorado ou sensível não é percebido. O Reviewer pode ser enganado, e por isso não autoriza nada | `ReviewServiceTest.theVerdictComesFromTheFindingsOfTheModel`, `aFailedReviewKeepsWhatTheRulesFound`, `ClosingAgentsTest` (`theReviewSeesTheWholeChangeWithoutSecretsAndASeriousFindingAsksForACorrection`, `aVerificationIsNoEvidenceForFilesThatChangedAfterIt`, `aVerificationThatDidNotRunAfterACorrectionIsNoEvidence`, `aVerificationThatChangesTheFilesDoesNotCountForThem`, `aReviewIsNotShownTheReportOfItsOwnTask`), `FileGuardianTest` (`aSnapshot…`) |
| T-54 | Coberto | Uma correção é uma operação com aprovação própria e não muda arquivo nenhum; cada diff dela é pedido depois. O Debugger só tem ferramentas de leitura. O Documenter é recusado fora da documentação. Rodadas de correção limitadas | `ClosingAgentsTest` (`aFailedVerificationIsExplainedAndCorrectedWithTheUsersYes`, `aRefusedCorrectionStopsTheTaskAndDebugAsksForAnother`, `correctionsThatDoNotHelpAreLimited`, `theDocumenterCanTouchNothingElse`), `CorrectionTest`, `FileKindsTest` |
| T-55 | Coberto | Notas de um modelo ficam `PROPOSED`, fora da busca, até o usuário aprovar; notas parecidas não são repetidas; o relatório não passa por modelo, nunca sobrescreve o texto do usuário e não apresenta como atual um resultado de outra versão dos arquivos; relatório e propostas são gravados na transação que termina a tarefa, e uma tarefa cancelada ou interrompida não deixa nada na memória nem no vault; a redação vem antes do corte no título, que também é o nome do arquivo, nos campos do relatório e nas propostas; os eventos não levam o texto das notas. A redação reconhece formatos conhecidos (seção 6) | `TaskMemoryTest`, `TaskReportTest`, `ClosingAgentsTest` (`theTaskLeavesItsReportAndProposalsTheUserHasToApprove`, `theReportSaysWhichResultsAreAboutOtherVersionsOfTheFiles`), `MemoryWritingTest` (`whatATaskLeavesIsKeptWithItsEndOrNotAtAll`, `aReportWaitsInTheDatabaseForAVaultThatCannotBeReached`, `aReportWrittenButNotRecordedIsFoundByTheScan`, `aTaskHasOneReportWhichIsBroughtUpToDateButNeverOverTheUsersWords`, `aNoteWithTheSameTitleOrWordsIsFoundBeforeAnotherIsWritten`, `whoeverFollowsTheEventsLearnsOfAChangeWithoutItsText`) |

A análise iniciada pela API não abre um caminho novo até o modelo: é a mesma do `docgen analyze`, com o
guardião de arquivos e a redação de segredos (T-03). O que muda é quem pode pedir: qualquer cliente
autenticado. Uma análise por projeto de cada vez impede que uma página encha a fila
(`AnalysisRunsTest.aProjectIsAnalyzedOnceAtATimeAndAQueuedAnalysisCanBeCancelled`).

### 7.3. Conferência da pasta de início (2026-12-24)

| ID | Situação | Controle conferido | Testes |
|---|---|---|---|
| T-56 | Coberto | `DocGenBootstrap` declara de onde lê a configuração: só `classpath:/`, em todos os modos (CLI, servidor e desktop). `EngineProcessManager` inicia a engine na pasta de dados, que só o usuário escreve; um caminho relativo em `docgen.engine.command` vira absoluto antes. Um programa sem pasta no nome, o da engine ou o de um comando declarado, é procurado só no `PATH`; no Windows, que olharia outras pastas antes, é o DocGen que o procura (`WindowsPrograms`), e o que não está lá não inicia. Quem inicia o DocGen ainda pode indicar um arquivo próprio com `spring.config.additional-location` | `StartFolderTest`, `EngineStartFailureTest` (`theEngineRunsInTheFolderItIsGiven`, `aRelativeProgramIsTheOneOfTheFolderTheUserWroteItIn`, `aBareNameIsTheProgramOfThePath`, `onWindowsAProgramThatIsNotInThePathDoesNotStart`), `CommandProcessTest` (`aBareNameIsTheProgramOfThePath`, `onWindowsAProgramThatIsNotInThePathDoesNotStart`), `WindowsProgramsTest`, `DocGenCliProcessTest.theFilesOfTheFolderDocGenIsStartedInChangeNothing` |

## 8. Manutenção deste documento

- Toda funcionalidade nova que cruza uma fronteira (B1–B6) atualiza este documento no mesmo PR.
- Na F07, cada linha da seção 5 foi conferida contra o código e o teste existentes (seção 7);
  uma ameaça nova entra na seção 5 e na tabela da seção 7 no mesmo PR.
