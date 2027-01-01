# Como publicar uma release

Passo a passo para publicar uma versão do DocGen. O mecanismo está em
[`.github/workflows/release.yml`](../../.github/workflows/release.yml) e
[`infrastructure/scripts/release.py`](../../infrastructure/scripts/release.py); a regra de versão
está em [`padroes.md`](padroes.md#9-versionamento), §9.

Nenhuma tag publica nada sozinha. Toda tag `v*` abre uma release **em rascunho**, que só quem tem
acesso de escrita ao repositório vê, e a publicação é um clique de uma pessoa na página da release.

## Resumo

1. **Preparar** a versão num PR: versão no código, entrada no `CHANGELOG.md` e notas da versão.
2. **Ensaiar** com uma versão candidata (`vX.Y.Z-rc.N`): o pipeline completo gera uma pré-release
   em rascunho.
3. **Testar** os instaladores da candidata de ponta a ponta, com o Ollama.
4. **Publicar**: tag final `vX.Y.Z`, conferência do rascunho e publicação à mão.

## O que uma tag dispara

| Job do `release.yml` | O que faz | Se falhar |
|---|---|---|
| `tag matches the code` | `release.py check`: a versão da tag é a mesma do `pom.xml` (raiz e todos os módulos), do `pyproject.toml`, do `uv.lock` e de `ENGINE_VERSION`; o `CHANGELOG.md` tem a entrada `## [X.Y.Z]`, com data se a tag for a final; e as notas da versão existem em português e em inglês | Nada é construído |
| `build` | O workflow [`java.yml`](../../.github/workflows/java.yml) inteiro: testes, instaladores nos três SOs, instalação, conferência da versão e dos avisos de terceiros, teste de fumaça | Nenhum rascunho é criado |
| `draft release` | Confere cada instalador contra a lista do job que o gerou, reúne os três e o kit do Windows num `.zip`, escreve um `SHA256SUMS` único, cria o atestado de proveniência (só em repositório público) e abre o rascunho com a entrada do `CHANGELOG.md` | Nenhum rascunho é criado |

Uma tag com sufixo (`v0.1.0-rc.1`) é uma **candidata** da versão `0.1.0`: o código continua com
`0.1.0`, o rascunho é marcado como pré-release e o texto começa avisando que é uma candidata.

## 1. Preparar a versão (PR)

1. Mude a versão nos lugares que o `release.py` confere:
   - `pom.xml` da raiz (`<version>`);
   - `pom.xml` de cada módulo: `docgen-backend`, `docgen-api`, `docgen-cli` e `docgen-desktop`
     (`<parent><version>`);
   - `docgen-ai/pyproject.toml` (`version`);
   - `docgen-ai/src/docgen_ai/__init__.py` (`ENGINE_VERSION`).
2. Atualize o `docgen-ai/uv.lock`, que também guarda a versão da engine. Sem isso, o `release.py` e
   o `uv sync --locked` do CI falham:

   ```bash
   (cd docgen-ai && uv lock)
   ```

3. No `CHANGELOG.md`, transforme a seção `## [Não lançado]` em `## [X.Y.Z] - em preparação` e
   acrescente o link `[X.Y.Z]: https://github.com/brunocorreia-dev/docgen/releases/tag/vX.Y.Z` no
   fim do arquivo. A data entra só antes da tag final (passo 4.1).
4. Escreva as notas para quem vai usar em `docs/releases/X.Y.Z.pt-BR.md` e, em inglês, em
   `docs/releases/X.Y.Z.md`. Elas vão também no kit do Windows.
5. Confira localmente, na raiz do repositório:

   ```bash
   python3 infrastructure/scripts/release.py check vX.Y.Z-rc.1
   ```

   ```bash
   python3 infrastructure/scripts/release.py notes vX.Y.Z brunocorreia-dev/docgen
   ```

   O primeiro comando lista cada número que não bate e cada texto que falta; o segundo mostra o
   texto que a release vai ter.

## 2. Ensaiar com uma versão candidata

Depois do merge do PR, com todos os checks do commit verdes no `main`:

```bash
git switch main
```

```bash
git pull --ff-only
```

```bash
python3 infrastructure/scripts/release.py check vX.Y.Z-rc.1
```

```bash
git tag -a vX.Y.Z-rc.1 -m "DocGen X.Y.Z-rc.1"
```

```bash
git push origin vX.Y.Z-rc.1
```

A tag precisa ser enviada por uma pessoa: uma tag criada pelo próprio GitHub Actions não dispara
outro workflow. Acompanhe a execução em **Actions → release**. No último PR, o `java.yml` levou
cerca de 40 minutos, a maior parte nos testes do pacote instalado no Windows; numa tag pode demorar
mais, porque o cache pode não estar disponível.

Confira o rascunho em **Releases**:

- marcado como pré-release, com o título `DocGen vX.Y.Z-rc.1`;
- cinco arquivos: o `.deb`, o `.msi`, o `.dmg`, o kit do Windows em `.zip` e o `SHA256SUMS`;
- o texto começa com o aviso de versão candidata, traz a entrada do `CHANGELOG.md` e as
  instruções de conferência, e os links apontam para os arquivos da tag.

Baixe os arquivos na página do rascunho e confira o hash e a proveniência (o segundo comando
precisa do GitHub CLI):

```bash
sha256sum --check SHA256SUMS --ignore-missing
```

```bash
gh attestation verify <instalador> --repo brunocorreia-dev/docgen
```

## 3. Testar a candidata de ponta a ponta

O CI instala e abre o aplicativo em máquinas limpas, mas sem Ollama. No Windows, também segue os
[primeiros passos](../usuario/primeiros-passos.md) numa conta que não é de administrador. O critério da
Fase 08 pede o caminho completo, com os instaladores da candidata, numa máquina limpa (ou VM) de cada
sistema:

1. Instalar pelo [guia de instalação](../usuario/instalacao.md), inclusive a abertura do
   aplicativo não assinado.
2. Instalar o Ollama e baixar um modelo pela área **Modelos de IA** do DocGen.
3. Seguir os **Primeiros passos**: modelo padrão, projeto, análise e `README.md`.
4. Revisar a diferença e aplicar ou exportar o documento.
5. Em **Configurações**, conferir como a chave do banco está protegida (DPAPI, Chaves ou Secret
   Service).
6. Desinstalar pelo guia.

Anote o sistema, a versão dele, o modelo, o tempo de cada etapa e qualquer problema. O resultado
entra na situação da Fase 08 do [plano de implementação](../planejamento/plano-de-implementacao.md)
no PR do passo 4.1.

O [roteiro de usabilidade](roteiro-usabilidade.md), com 5 a 8 pessoas, pode usar os mesmos
instaladores. Quem não tem acesso de escrita ao repositório não vê rascunhos: para essas pessoas,
publique a candidata como pré-release.

Se aparecer um defeito, corrija num PR e repita o passo 2 com a candidata seguinte (`rc.2`). Uma
tag que já gerou um rascunho não é movida nem reaproveitada.

## 4. Publicar a versão final

1. **Textos que dependem da data.** Ponha no `CHANGELOG.md` a data da publicação, no lugar de "em
   preparação": sem ela, a tag final é recusada. O aviso de situação do `README.md`, do
   `README.pt-BR.md`, do [guia de instalação](../usuario/instalacao.md) e das
   [notas da versão](../releases/0.1.0.pt-BR.md) também diz que ela ainda não saiu. A
   release aponta para a cópia do guia na tag, por isso esses textos mudam **antes** da tag final,
   num PR só de documentação, junto com o resultado do teste do passo 3. Depois do merge, confira
   que nada além de documentação mudou desde a candidata testada:

   ```bash
   git diff --stat vX.Y.Z-rc.N main
   ```

   Se a lista tiver qualquer arquivo que não seja `.md`, faça uma candidata nova.
2. **Tag final**, como no passo 2, sem o sufixo:

   ```bash
   git tag -a vX.Y.Z -m "DocGen X.Y.Z"
   ```

   ```bash
   git push origin vX.Y.Z
   ```

   Os instaladores são gerados de novo a partir do commit da tag. O build não é reproduzível byte
   a byte, por isso os hashes são outros que os da candidata; testes, instalação e teste de fumaça
   rodam de novo sobre eles.
3. **Conferir o rascunho:** não marcado como pré-release, cinco arquivos, texto sem o aviso de
   candidata.
4. **Publicar:** em **Releases → Edit**, deixe marcado *Set as the latest release* e clique em
   *Publish release*.
5. **Conferir a página publicada:** baixe um instalador e repita as conferências de hash e de
   proveniência do passo 2. O link `[X.Y.Z]` do `CHANGELOG.md` passa a abrir a release.

## 5. Depois da publicação

- Num PR, acrescente `## [Não lançado]` no topo do `CHANGELOG.md`, para as mudanças seguintes.
- Exclua os rascunhos das candidatas em **Releases**. As tags `-rc.N` ficam, como registro do que
  foi testado.
- A versão no código continua `X.Y.Z` até o PR que prepara a próxima versão (passo 1).

## Se algo der errado

| Situação | O que fazer |
|---|---|
| O job `tag matches the code` falhou | Nada foi construído. Apague a tag (comandos abaixo), corrija num PR e crie a tag de novo |
| Um job do `build` falhou por instabilidade do runner (download, tempo esgotado) | Em **Actions**, use *Re-run failed jobs* na mesma execução; a tag fica como está |
| Um job do `build` falhou por defeito no código, numa candidata | Corrija num PR e crie a candidata seguinte (`rc.N+1`) |
| Um job do `build` falhou por defeito no código, na tag final | Nada foi publicado: exclua o rascunho, se houver, apague a tag, corrija num PR e crie a tag de novo |
| Defeito descoberto depois de publicar | Não apague nem mova a tag e não troque os instaladores: publique `X.Y.Z+1` com a correção e acrescente um aviso no topo do texto da release antiga. Problema de segurança: siga o [`SECURITY.md`](../../SECURITY.md) |

Para apagar uma tag que ainda não gerou release publicada:

```bash
git push origin --delete vX.Y.Z
```

```bash
git tag -d vX.Y.Z
```
