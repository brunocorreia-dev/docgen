# Limitações conhecidas

O que o DocGen ainda não faz, ou faz com ressalvas. O
[Changelog](../../CHANGELOG.md) registra o que muda em cada versão.

## IA

- **A qualidade não foi medida.** Os planos, as alterações e as revisões só foram testados com um modelo
  simulado, que confere o mecanismo e não as respostas. A
  [avaliação com modelos reais](../implementation/b8-results.md) está em preparação.
- **Nenhum modelo é recomendado** antes dessa avaliação.
- **Só o Ollama local.** Não há suporte a serviços na nuvem nem a um Ollama em outra máquina.
- **Uma alteração aprovada não é desfeita pelo DocGen.** Use o Git.

## O que dá para esperar em cada uso

| Uso | Situação |
|---|---|
| Consultar projetos: mapa, busca, memória | Pronto para uso pessoal. Não muda arquivos |
| Análise e planos com IA | Experimental. Só leem o projeto |
| Alterar arquivos com agentes | Experimental. Só em cópias ou repositórios de teste |
| Interface Web | Ainda não vem no pacote. O aplicativo desktop e a linha de comando já vêm |

## Instalação

- **Builds internos.** Não há versão publicada, e os pacotes do CI expiram em 7 dias.
- **Instaladores sem assinatura.** O Windows e o macOS avisam, e o macOS pergunta de novo a cada atualização.
  Um Windows 11 com o Controle Inteligente de Aplicativos ligado
  [não deixa instalar](instalacao.md#o-windows-11-bloqueia-e-não-deixa-continuar).
- **Sem atualização automática.** Trocar um build de teste por outro com o mesmo número de versão pede um
  passo a mais no Windows e no Linux ([qual](instalacao.md#7-atualizar)).
- **Sistemas:** Windows 10 e 11, Ubuntu 24.04 e Debian 13 ou mais novos, todos de 64 bits, e macOS em Apple
  Silicon.
- **Onde foi testado.** Cada pacote é instalado e usado por testes automáticos no Windows Server 2025, no
  Ubuntu 26.04 e no macOS 26. A instalação também é testada no Ubuntu 24.04 e no Debian 13. O Windows 10, o
  Windows 11 e versões anteriores do macOS ainda não foram testados.

## Linha de comando

- As mensagens dos comandos são em inglês. O aplicativo tem português e inglês.
- Cada comando que abre o banco levou de 5 a 20 segundos nas máquinas de teste; o Windows foi o mais lento.
  Com `docgen serve` ligado, de 1 a 2.
- A CLI e o aplicativo não usam a mesma pasta de dados ao mesmo tempo.
- Remover um projeto registrado só dá para fazer no aplicativo.
- A busca é por palavras: não entende sinônimos e não traduz.
- O mapa de arquitetura lê manifestos de Maven, Gradle, npm e Python. Em outros projetos, mostra só
  linguagens e documentação.

## Dados

- A pasta de dados e as cópias só abrem na conta e no computador em que foram criadas.
- No Linux sem chaveiro (servidor, SSH, WSL), só as permissões do arquivo protegem a chave.
- As notas num vault do Obsidian ficam em texto puro.
