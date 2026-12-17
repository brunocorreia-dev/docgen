# ADR 0010 — Arquivo substituído guardado como versão do documento

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-17) |
| Data | 2026-12-17 |
| Autor | Bruno Correia |
| Decisões pendentes relacionadas | D-27, D-19 |

## Contexto

Antes de substituir um arquivo, o `AuthorizedWriter` copiava o arquivo anterior para
`<dados>/backups/files/<projeto | exports>/<data>-<id>-<nome>`. Essa cópia tinha três problemas:

- **Texto puro fora do banco cifrado.** O [ADR 0008](0008-criptografia-em-repouso.md) cifra o banco e
  o [ADR 0009](0009-cofre-de-chaves-macos-linux.md) protege a chave no cofre do sistema. As cópias
  ficavam ao lado do banco, sem cifra: uma cópia da pasta de dados revelava o conteúdo de cada
  arquivo substituído. A auditoria técnica de 2026-12 apontou isso no item S-01.
- **Ninguém as lia.** Nenhuma tela listava, restaurava ou apagava essas cópias. O usuário precisava
  achar a pasta e o arquivo à mão.
- **Sem retenção.** As cópias cresciam sem limite e não sumiam quando o projeto era removido.

Fatos que limitam a solução:

- As versões de documentos já ficam no banco cifrado (D-19), com cascata ao remover o projeto.
- A origem `IMPORTED` já existe: é a versão criada quando o usuário importa do repositório um
  arquivo que mudou lá. A aplicação de uma versão já mostra a diferença e pede confirmação.
- Uma versão guarda texto de até `MAX_CONTENT_LENGTH` (1.000.000) caracteres. O `AuthorizedWriter` só
  lê como texto arquivos UTF-8 de até 2 MiB.
- A exportação (documento ou diagnóstico) grava numa pasta escolhida pelo usuário, fora de qualquer
  projeto. Não há documento ao qual ligar o arquivo substituído ali.
- Nenhuma versão do DocGen foi publicada. Só builds de desenvolvimento têm a pasta `backups/files/`.

## Decisão

1. **Aplicar no repositório guarda o arquivo anterior como versão.** Logo antes de escrever, o
   `DocumentService` lê o arquivo que o usuário revisou. Se ele ainda tem o hash revisado e nenhuma
   versão do documento tem o mesmo SHA-256, o conteúdo vira uma nova versão `IMPORTED`, no banco
   cifrado. Só depois disso o arquivo é escrito.
2. **Voltar é aplicar essa versão.** Não há tela de restauração própria: o usuário seleciona a
   versão guardada e usa **Aplicar no repositório…**, com a mesma diferença e a mesma confirmação.
   A mensagem de sucesso diz o número da versão que guardou o conteúdo anterior.
3. **O que não pode ser guardado não é substituído.** Um arquivo que não é texto UTF-8, que passa de
   2 MiB ou de `MAX_CONTENT_LENGTH` caracteres é recusado com `PREVIOUS_NOT_KEPT`, e nada é escrito.
   O usuário renomeia ou move o arquivo e tenta de novo. Um arquivo vazio ou só com espaços é
   substituído sem virar versão: não há o que perder.
4. **Um arquivo que mudou depois da revisão não é guardado.** A escrita que vem em seguida o recusa
   como `CONFLICT`, como antes.
5. **A exportação não guarda cópia.** A pergunta antes de substituir um arquivo na pasta escolhida
   diz que o DocGen não guarda cópia do arquivo substituído.
6. **O `AuthorizedWriter` não copia mais nada para a pasta de dados.** O método `backup` e o campo
   `WriteResult.backup` saem.
7. **Importar do repositório compara com todas as versões, não só com a última.** Depois de uma
   aplicação, a versão mais nova pode ser o arquivo substituído, enquanto o repositório tem uma
   versão mais antiga. Importar não cria uma cópia de uma versão que já existe.
8. **Retenção:** a mesma do histórico de versões. As versões guardadas são apagadas junto com o
   projeto.
9. **Pasta antiga `backups/files/`:** não há código de migração, porque nenhuma versão publicada a
   criou. Quem usou um build de desenvolvimento apaga a pasta à mão.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Cifrar as cópias em arquivo com uma chave derivada da chave do banco | Mais um formato cifrado para manter. A troca de chave do ADR 0009 teria de recifrar cada cópia. E continuaria sem tela para restaurar. |
| Manter as cópias e só definir retenção (por idade ou quantidade) | Continua em texto puro fora do banco, que é o problema principal. |
| Tirar as cópias, sem substituto | Enfraquece a mitigação de T-05: um erro de revisão perderia o arquivo do usuário. |
| Tabela própria `file_backup` no banco, com tela de restauração | Precisa de tela, migração e testes novos para um caso que as versões já cobrem. |
| Guardar também o arquivo substituído na exportação | Não há documento ao qual ligá-lo, e a pasta de exportação é do usuário, fora de qualquer projeto. |

## Consequências

**Positivas**

- Nenhum conteúdo de arquivo do usuário fica em texto puro na pasta de dados. A promessa do ADR 0008
  ("uma cópia da pasta de dados não revela conteúdo") passa a valer também para o que é substituído.
- Restaurar usa o fluxo que já existe e já é testado: diferença, confirmação e hash revisado.
- A retenção acompanha o projeto. Não sobra arquivo órfão.
- Nenhuma migração de banco: a origem `IMPORTED` e o índice por documento já existem.

**Negativas / custos**

- Arquivos binários, que não são UTF-8 ou que são grandes demais não podem ser substituídos pelo
  DocGen. Para `README.md`, `ARCHITECTURE.md` e `REQUIREMENTS.md` isso é raro.
- Depois de aplicar, a versão mais nova da lista pode ser o arquivo substituído, e não a versão
  aplicada. A mensagem de sucesso diz o número dela, e a versão aplicada continua marcada como
  aplicada.
- Uma exportação que substitui um arquivo não deixa cópia. O usuário é avisado antes de confirmar.
- Quem usou um build de desenvolvimento precisa apagar `backups/files/` à mão.

## Critérios de validação

- `AuthorizedWriterTest`: substituir um arquivo, no repositório ou numa exportação, não cria
  `backups/` na pasta de dados.
- `DocumentServiceTest`:
  - aplicar guarda o arquivo anterior como versão `IMPORTED`, com o conteúdo exato;
  - uma escrita recusada por conflito não cria versão;
  - aplicar de volta a versão guardada não cria mais versões, porque o arquivo substituído já é
    uma versão;
  - um arquivo que não é UTF-8 é recusado com `PREVIOUS_NOT_KEPT`, sem mudar o arquivo nem criar
    versão;
  - um arquivo vazio é substituído sem criar versão;
  - importar não cria cópia de uma versão existente.
- `DocumentsViewModelTest`: a mensagem de sucesso diz o número da versão guardada.
- `MessagesTest`: todo `WriteRefusedException.Problem` tem mensagem em pt-BR e em inglês.
