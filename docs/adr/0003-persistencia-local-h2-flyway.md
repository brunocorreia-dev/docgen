# ADR 0003 — Persistência local com H2 e Flyway

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-10) |
| Data | 2026-12-10 |
| Autor | Bruno Correia |
| Decisões pendentes relacionadas | D-19 |

## Contexto

O DocGen precisa persistir projetos, configurações, histórico de operações, solicitações e
resultados de análise, metadados de documentos e informações de execução — localmente, sem
servidor de banco instalado pelo usuário. O documento mestre define H2 em modo arquivo com
Flyway, e que o Python não acessa o banco.

## Decisão

1. **H2 embarcado em modo arquivo**, aberto pela JVM da aplicação, na pasta de dados do
   usuário (caminhos por SO na [arquitetura geral §5](../arquitetura/arquitetura-geral.md#5-persistência)).
2. **Flyway** é o único mecanismo de alteração de esquema. Migrações versionadas
   (`V<n>__descricao.sql`) em `docgen-backend/src/main/resources/db/migration`.
   Geração automática de esquema pelo JPA (`ddl-auto`) fica **desabilitada**; o JPA apenas valida.
3. **Backup antes de migrar:** se houver migração pendente, a aplicação copia o arquivo do banco
   para `backups/` antes de executar o Flyway e mantém um número limitado de cópias.
4. **Banco guarda metadados e dados estruturados; arquivos guardam conteúdo.** Conteúdo de
   documentos (rascunhos e versões) e anexos copiados ficam na pasta de dados; o banco guarda
   caminho relativo, hash e metadados. Arquivos originais do repositório permanecem onde estão.
5. **Somente o Java acessa o banco.** A engine Python não recebe credencial, caminho nem acesso
   ao H2.
6. **Bloqueio de instância única** (ADR 0002) evita dois processos abrindo o mesmo arquivo.
7. **Modelo incremental:** a Fase 03 cria apenas `project`, `project_setting`, `app_setting` e
   `operation`. Cada módulo posterior acrescenta suas tabelas com sua própria migração.
8. **Resultados de IA** são guardados com versão do esquema do resultado, versão do prompt,
   modelo e parâmetros, para rastreabilidade.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| SQLite | Excelente para desktop, mas exigiria driver nativo e não é a escolha do documento mestre; H2 é Java puro e integra-se diretamente ao Spring. |
| H2 em modo servidor | Abre porta e permite múltiplos processos — desnecessário e contrário ao princípio de não acessar o banco pelo Python. |
| Guardar tudo como arquivos JSON | Perde consultas, transações e migrações controladas. |
| Guardar conteúdo dos documentos dentro do banco | Arquivos grandes no banco dificultam backup, diff e inspeção pelo usuário. |

## Consequências

**Positivas**

- Nenhum pré-requisito para o usuário; banco embarcado na aplicação.
- Esquema versionado e reproduzível; testes de persistência com banco real em diretório temporário.

**Negativas / custos**

- Atualizações de versão do H2 podem mudar o formato do arquivo; atualizar o H2 exige teste de
  migração do arquivo de uma versão anterior e, se necessário, rotina de exportação/importação.
- Encerramento abrupto pode corromper o arquivo; mitigado por backup e encerramento ordenado.
- Conteúdo dividido entre banco e arquivos exige verificação de consistência (hash) ao abrir
  documentos.

## Critérios de validação

- Teste: banco novo é criado e migrado do zero; banco de versão anterior (fixture) migra
  sem perda.
- Teste: segunda instância não consegue abrir o banco e recebe mensagem clara.
- Teste: backup é criado antes de migração pendente.
- `spring.jpa.hibernate.ddl-auto` configurado como `validate` (ou equivalente), verificado em teste.
