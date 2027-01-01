# Permissões e segurança

O que o DocGen pode fazer no seu computador, o que depende de você e como começar sem risco.

## 1. O que vem ligado e o que vem desligado

| Ação | No começo | Quem decide |
|---|---|---|
| Ler os arquivos de um projeto registrado | Ligado | Você, ao registrar o projeto |
| Escrever nos arquivos do projeto | **Desligado** | `docgen project allow-writes`, e depois um "sim" para cada alteração |
| Apagar um arquivo | **Desligado** | A mesma permissão, e uma pergunta só para isso |
| Rodar um comando do projeto | **Desligado** | Você declara o comando, liga os comandos e responde a cada execução |
| Fazer commit, criar branch ou enviar código | Nunca | — |
| Mandar arquivos para fora do computador | Nunca | O modelo roda no Ollama local |
| Baixar modelos | Só no aplicativo, com confirmação | Você |

`--yes` não aprova planos nem alterações. Sem um terminal para perguntar, o DocGen não aprova nada.

## 2. O que o DocGen lê

`docgen project inspect` mostra quantos arquivos ele pode ler e por que deixa os outros de fora:

| Motivo | Quer dizer |
|---|---|
| `GITIGNORE` | O `.gitignore` do projeto ignora |
| `DEFAULT_DIRECTORY` | Pastas como `.git`, `node_modules` e `build` |
| `SENSITIVE_FILE` | Costuma guardar segredos: `.env`, chaves, credenciais. Esta regra não tem como desligar |
| `SYMBOLIC_LINK` | Links simbólicos não são seguidos, para a leitura não sair do projeto |
| `TOO_LARGE`, `BINARY` | Grande demais, ou não é texto |

Nos arquivos que ele lê, o que parece uma senha ou um token vira `[REDACTED]` antes de chegar ao modelo. A
detecção não é perfeita: não deixe segredos no código.

## 3. Como começar

1. **Use uma cópia ou um repositório de teste.** O [projeto de exemplo](primeiros-passos.md#8-registre-um-projeto)
   do kit serve para isso.
2. **Tenha tudo no Git, com a árvore limpa.** `git diff` mostra o que mudou e é o jeito de voltar atrás. O
   DocGen não desfaz uma alteração que você aprovou.
3. **Leia cada diff antes do "sim".** O resumo é do modelo e pode não corresponder à alteração.
4. **Ligue a escrita só enquanto usa.** `docgen project deny-writes` desliga.
5. **Declare só comandos que você conhece** e deixe `--preapproved` de lado no começo.

## 4. O que a permissão não garante

- **O DocGen não é um sandbox.** Um comando declarado roda com as suas permissões: pode ler e apagar o que
  você pode. Rodar os testes executa o código do projeto, inclusive o que um agente escreveu.
- **Um modelo erra com confiança.** Ele pode citar um arquivo que não existe, deixar um erro passar na
  revisão ou obedecer a um texto malicioso escondido num arquivo do projeto. Por isso cada escrita e cada
  comando passa por você.
- **Testes verdes não provam que a mudança está certa.** Veja se eles testam o que você pediu.

## 5. Quando o DocGen para e espera você

| Você vê | Decida com |
|---|---|
| `WAITING_APPROVAL (plan v1)` | `docgen plan show <tarefa>`, depois `plan approve` ou `plan reject` |
| `Write 1 file as shown (operation 1)? [y/N]` | `y`, ou `n` com um motivo |
| Código de saída 6 | `docgen operation show <tarefa> <número>`, depois `operation approve` ou `operation reject` |
| `Go on with this correction (operation 4)? [y/N]` | `y` acrescenta uma etapa; `n` para a tarefa |
| Notas em `docgen memory list --pending` | `docgen memory approve` ou `docgen memory reject` |

`docgen workspace` junta tudo o que espera por você.

## 6. A pasta de dados

Projetos, tarefas, planos e memórias ficam num banco cifrado, e o cofre do sistema protege a chave dele
([onde fica](instalacao.md#6-onde-ficam-os-dados)). Para cuidar bem dela:

- Não a ponha em pastas sincronizadas, como OneDrive ou Dropbox: a sincronização pode estragar um banco em
  uso, e a chave não abre em outro computador.
- Não a compartilhe nem a mande a ninguém. Para pedir ajuda, use `docgen doctor --export=diagnostico.md`.
- Faça uma [cópia de segurança](backup-e-recuperacao.md) antes de atualizar.

Para relatar uma falha de segurança, siga o [`SECURITY.md`](../../SECURITY.md) e não abra uma issue pública.
