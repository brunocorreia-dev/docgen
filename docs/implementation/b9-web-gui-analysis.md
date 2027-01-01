# Análise para a B9: a GUI Web dentro do pacote

| Campo | Valor |
|---|---|
| Documento | O que o backend precisa para servir a GUI Web com `docgen ui` |
| Status | **Análise, sem decisão.** Nada daqui está no produto: `docgen ui` ainda não existe |
| Data | 2027-01-01 |
| Autor | Bruno Correia |
| Relacionados | [ADR 0012](../adr/0012-api-rest-local.md), [ADR 0013](../adr/0013-modelo-de-processo-cli-e-servidor.md), [Integração com o Frontend](../api/frontend-integration.md), [Roadmap](backend-roadmap.md) |

## 1. Resumo

A GUI e o servidor já se entendem. Com um protótipo descartável que serve os arquivos dela, a GUI de
produção entrou com o código de uso único, abriu todas as telas e recebeu eventos ao vivo, sem proxy e sem
ver o token da CLI.

Para a B9 faltam quatro coisas no backend: servir os arquivos, emitir o código de entrada, pôr os arquivos
no pacote e testar o produto instalado. Cinco pontos dependem do autor (seção 5).

## 2. O que foi conferido

Duas versões da GUI, a da `main` (`9a87724`) e a do [PR 77](https://github.com/brunocorreia-dev/docgen/pull/77)
(`eeaece0`), contra o servidor empacotado, no Linux com Chromium e sem modelo de IA. O contrato
`0.7.0-draft` é o mesmo nas duas.

| Conferência | Resultado |
|---|---|
| Testes de contrato da GUI | 52 de 52 aprovados em cada versão |
| Build de produção e auditoria do pacote (`verify:bundle`) | 28 e 29 arquivos, 1,1 e 1,2 MB, nenhuma violação |
| Entrada com o código | Funciona. O código sai do endereço, e o cookie é `HttpOnly` e `SameSite=Strict` |
| O mesmo código outra vez | `401` |
| 15 endereços abertos direto, um deles inexistente | Todos respondem; o inexistente leva à visão geral |
| Nota escrita pela CLI com a GUI aberta | O evento `memory.note_changed` chega à página |
| Token da CLI | Em nenhuma das 414 e 444 respostas, em nenhum pedido e fora da página |
| A sessão do navegador pede um código ou muda os comandos de um projeto | `403` |
| Pedidos para fora do servidor local | Nenhum |
| Fim da sessão | O cookie deixa de valer, e a GUI pede para rodar `docgen ui` |

**Não foi conferido:** o fluxo dos agentes com um modelo, outros navegadores, Windows e macOS.

## 3. O que o protótipo mostrou

**No backend:**

1. Tudo fora de `/api` responde `401`. Os arquivos da GUI precisam de uma exceção, depois das conferências de
   `Host`, `Origin` e taxa.
2. Nenhuma rota emite o código de entrada. Ele só existe dentro do processo do servidor.
3. Abrir a GUI por um arquivo local que redireciona responde `403`, porque o navegador trata isso como visita
   de outro site. Aceitar só a navegação para uma página da GUI resolve, e a API continua recusando.
4. Uma sessão tem no máximo 4 canais de eventos, e o de uma página já fechada conta por até 15 segundos.
   Depois de 7 recargas seguidas, os eventos ao vivo demoraram 30,6 segundos para voltar. Da quinta aba em
   diante não há eventos ao vivo.
5. Dois servidores, cada um com a sua pasta de dados, derrubam um ao outro no mesmo navegador: o cookie tem o
   mesmo nome, e cookies valem para o endereço, não para a porta.

**No Frontend, para o Antigravity:**

- Com uma política de conteúdo (CSP) sem `unsafe-eval`, o Zod tenta usar `eval` a cada carga, e o navegador
  registra um erro. A GUI funciona assim mesmo. `config({ jitless: true })`, antes do primeiro esquema, acaba
  com o aviso: conferido numa cópia.
- O script embutido no `index.html` do PR 77 funciona com o hash dele na CSP. O hash deve ser calculado a
  partir do arquivo na partida do servidor, não escrito à mão.

## 4. As dez perguntas

### 4.1. Onde ficam os arquivos compilados

Numa pasta do pacote, `app/gui`, ao lado de `app/engine`. O lançador passa `-Ddocgen.gui.directory`, como já
faz com a engine. Assim o build Java continua sem Node, e a lista `docgen-files.sha256` e o `docgen doctor`
passam a conferir a GUI do mesmo jeito que conferem a engine.

A alternativa é pôr os arquivos dentro do jar da API. Fica mais difícil de alterar por engano, mas obriga todo
build Java a ter a GUI pronta.

### 4.2. Como garantir que não há módulos de demonstração

- Compilar **uma vez**, no workflow do Frontend, com as três camadas da Etapa 11, e publicar `gui/dist` como
  artefato. Os três sistemas empacotam esses mesmos bytes.
- O job do pacote roda `auditBundle.mjs` outra vez sobre a pasta que vai dentro do instalador.
- O teste do produto instalado procura o aviso do modo de demonstração nos arquivos servidos.

### 4.3. Como servir sem o proxy de desenvolvimento

Na mesma porta da API, só `GET` e `HEAD`, a partir de uma lista lida na partida. O caminho do pedido nunca vira
caminho de arquivo. Cabeçalhos usados no protótipo:

| Arquivo | `Cache-Control` |
|---|---|
| `index.html` e páginas | `no-store` |
| `/assets/*`, que têm hash no nome | `private, max-age=31536000, immutable` |

CSP: `default-src 'none'; script-src 'self' <hash>; style-src 'self'; img-src 'self' data:; font-src 'self';
connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'`.

### 4.4. Como as rotas do React funcionam ao abrir um endereço

| Pedido | Resposta |
|---|---|
| `/api` e abaixo | Sempre a API, com erro em JSON. Nunca o `index.html` |
| Arquivo da lista | O arquivo |
| `/assets/*` fora da lista | `404` |
| Outro caminho, pedido como página (`Accept: text/html`) | `index.html` |
| Outro caminho | `404` |

Uma regra geral é melhor que uma lista de rotas: uma tela nova não exige mudança no Java.

### 4.5. Como abrir o navegador

- O programa do sistema, com caminho fixo e sem shell: `xdg-open`, `/usr/bin/open` e, no Windows,
  `rundll32 url.dll,FileProtocolHandler`. Falta conferir o último.
- O código não deve ir na linha de comando, que outros programas podem ler. O `docgen ui` escreve um arquivo
  HTML na pasta privada `runtime`, que redireciona para o endereço com o código, abre esse arquivo e o apaga
  em seguida.
- No Linux, um navegador instalado por Snap ou Flatpak pode não enxergar essa pasta. Por isso o comando também
  mostra o endereço, e `--no-browser` só mostra.

### 4.6. Como reaproveitar um servidor aberto

O `ServerLocator` já acha o servidor, confere que ele responde e recusa outra versão do contrato. Com um
servidor aberto, o `docgen ui` pede um código a ele e termina. Sem servidor, abre um e fica no terminal até
`Ctrl+C`, como o `docgen serve`. Com o aplicativo desktop aberto, sai com o código 4, como hoje.

### 4.7. Como as sessões terminam

Hoje terminam com `DELETE /session`, com a parada do servidor (`docgen serve --stop`) ou quando surgem mais 32.
Fechar a aba não encerra a sessão. Recomendação: encerrar também depois de 12 horas sem uso.

### 4.8. Como o token da CLI não chega ao navegador

O desenho atual já garante isso, e a seção 2 confirma: o token fica em `runtime/server.json` e no processo da
CLI, e a GUI usa só o cookie. A rota nova deve aceitar só o token e responder `403` a uma sessão. O teste que
procura o token em todo o tráfego deve entrar na suíte.

### 4.9. Como a GUI entra no pacote

1. `package.sh` copia a pasta auditada para `app/gui` antes de gerar a lista de hashes.
2. `third_party.py` passa a ler os pacotes npm que vão para o navegador. São 41, com licenças MIT, Apache-2.0,
   ISC e 0BSD. Hoje ele só conhece jars, Python e o runtime.
3. `release.yml` depende do job do Frontend, no mesmo commit.

São cerca de 1,2 MB num pacote de mais de 200 MB. O desktop JavaFX só sai depois da paridade
([D-28](../architecture/architecture-decisions.md#d-28)).

### 4.10. Como testar o produto instalado

Um passo novo no job do pacote, nos três sistemas, com o navegador que o runner já tem. Ele instala, roda
`docgen ui --no-browser`, abre o endereço e repete a seção 2: entrada, código repetido, endereços diretos,
evento vindo da CLI, token ausente, nenhum aviso de CSP, fim da sessão e parada do servidor.

## 5. Decisões do autor

| # | Decisão | Recomendação |
|---|---|---|
| 1 | Onde ficam os arquivos (4.1) | Pasta `app/gui` |
| 2 | Uma rota nova para emitir o código | `POST /api/v1/session/codes`, só com o token. Muda o contrato para `0.8.0-draft` |
| 3 | Abrir o navegador por um arquivo local (4.5) | Sim, com o endereço também na tela |
| 4 | Prazo da sessão e nome do cookie | 12 horas sem uso, e a porta no nome do cookie. O escopo do cookie precisa de um ADR |
| 5 | Limite de canais de eventos | Manter 4 e trocar o canal mais antigo pelo novo, em vez de recusar |

## 6. Ordem sugerida

1. ADR com as decisões da seção 5 e a mudança do contrato, com o changelog dele.
2. Servir os arquivos e emitir o código, com testes de segurança.
3. `docgen ui` na CLI.
4. GUI no pacote, com os avisos de licença.
5. Teste do produto instalado nos três sistemas.

**Pronto quando** uma pessoa instala o pacote, roda `docgen ui`, e a GUI abre com os dados dela, sem Node e sem
outro terminal. A etapa 2 só começa com a GUI da Etapa 12 na `main` e a B8.2 decidida, porque os agentes que a
GUI mostra ainda podem mudar.
