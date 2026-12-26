# Análise contínua de segurança

Workflow [`security`](../../.github/workflows/security.yml): roda a cada 8 horas (00:17, 08:17 e
16:17 UTC), em todo pull request, a cada push na `main` e sob demanda.

| Verificação | Ferramenta (licença) | O que encontra |
|---|---|---|
| Dependências | OSV-Scanner (Apache-2.0) + plugin CycloneDX do Maven (Apache-2.0) | Vulnerabilidades conhecidas nas dependências que vão para o instalador, incluindo as transitivas. O Maven resolve a árvore real num SBOM CycloneDX e o OSV-Scanner verifica esse SBOM: sozinho, ele não resolve o `docgen-backend` local e só via 4 pacotes. Dependências de teste ficam de fora. O Python entra na Fase 04 |
| Código | CodeQL, consultas `security-extended` (gratuito para repositórios públicos) | Falhas no código Java e nos workflows do GitHub Actions (injeção, uso inseguro de tokens) |
| Segredos | Gitleaks (MIT) | Credenciais em todo o histórico do git |

## Onde ficam os resultados

O repositório é público, e com ele os logs das execuções, os resumos, os artefatos e as issues.
Para não anunciar uma vulnerabilidade antes da correção (divulgação coordenada):

- **Detalhes** (pacote, regra, arquivo, advisory): só na aba *Security* do repositório
  (*code scanning*), visível apenas para quem tem acesso de escrita. Os três scanners enviam
  seus resultados para lá em SARIF.
- **Relatório público** (issue, resumo da execução, artefato `security-report`): só contagens
  por categoria e severidade, e a situação de cada scanner.
- As saídas brutas dos scanners não saem do runner: todos rodam num único job, sem artefatos.
- A impressão digital pública que detecta mudanças vem das contagens, não dos achados: os
  nomes de advisories e pacotes são poucos e adivinháveis, e o hash deles revelaria quais
  vulnerabilidades existem.
- `security_report.py --details` gera o relatório completo, só para um canal privado.

Manter o código aberto não piora a segurança dos usuários: o que os expõe é publicar uma falha
antes da correção, e isso é evitado acima. Fechar o repositório custaria controles: CodeQL e
code scanning em repositório privado, e a proteção de push da varredura de segredos, exigem
planos pagos do GitHub.

## Relatório diário

- A primeira execução do dia (UTC) abre a issue **"Relatório de segurança — AAAA-MM-DD"** com a
  etiqueta `relatorio-seguranca` e fecha os relatórios dos dias anteriores.
- As execuções seguintes do mesmo dia só comentam na issue se os achados mudarem.
- O mesmo relatório (só contagens) aparece no resumo de cada execução do workflow.
- Pull requests vindos de forks não podem enviar resultados para a aba *Security*: o gate
  falha com as contagens e os detalhes precisam ser vistos rodando os scanners localmente.

Arquivos:

- `security_report.py`: junta as saídas dos scanners num relatório Markdown e num resumo JSON.
  Tudo o que vem dos scanners é tratado como texto não confiável e escapado.
- `publish-report.sh`: abre ou atualiza a issue do dia.
- `tests/`: testes do gerador (`python3 -m unittest discover -s infrastructure/security/tests`).

## Regras

- **Pull requests** falham com qualquer segredo, achado crítico ou alto, ou scanner quebrado.
- **Execuções agendadas** não falham por achados (o relatório é o aviso); falham se um scanner
  quebrar, para que a análise não pare em silêncio.
- **Triagem:** todo achado é corrigido ou registrado como falso positivo com justificativa no
  relatório do dia. Nenhum achado é ignorado em silêncio.
- **Falsos positivos de segredo** entram no [`.gitleaksignore`](../../.gitleaksignore) pela
  impressão digital exata (commit, arquivo, regra, linha), nunca por arquivo ou regra inteiros,
  e com o motivo na tabela abaixo.

### Falsos positivos aceitos

| Achado | Motivo | Data |
|---|---|---|
| `generic-api-key` em `contracts/engine-api/v1/examples/handshake-input.json:1` | Token de exemplo inventado para a documentação do contrato. O token real é gerado a cada inicialização e nunca é gravado. | 2026-12-10 |
| `generic-api-key` em `contracts/engine-api/v1/examples/handshake-input-ollama.json:1` | Mesmo token de exemplo inventado, no exemplo do handshake com `ollama_url` (contrato 1.2). | 2026-12-11 |
| `generic-api-key`, `github-pat`, `gcp-api-key`, `stripe-access-token`, `jwt` e `private-key` em `docgen-backend/src/test/.../files/SecretRedactorTest.java` | Segredos inventados, plantados de propósito: o teste prova que o filtro de segredos do guardião de arquivos os substitui antes de qualquer envio à engine. Nenhum é credencial real. | 2026-12-11 |
| `generic-api-key` em `docgen-backend/src/test/.../files/AdversarialRepositoryTest.java:43` | Token do GitHub inventado (escrito em duas partes), plantado de propósito no repositório adversarial da Fase 07: o teste prova que ele não chega ao pacote de contexto como foi escrito. Não é credencial real. | 2026-12-11 |
| `private-key` em `docgen-backend/src/test/.../files/SecretRedactorTest.java:87` e `:89` (commit `daa514d`) | Blocos PEM inventados (`AAAA`, `BBBB`), plantados de propósito: o teste prova que cada bloco é substituído e que um cabeçalho sem rodapé fica como está. Nenhum é chave real. | 2026-12-17 |
| `generic-api-key` em `docgen-backend/src/test/.../files/FileGuardianTest.java:313` (commit `5094e22`) | Linha de `.env` inventada, plantada de propósito: o teste prova que o guardião de arquivos se recusa a ler o arquivo. Não é credencial real. | 2026-12-22 |
| `private-key` em `gui/scripts/auditBundle.test.ts:92` (commit `e468161`, Alerta `#24`) | Marcador PEM sintético de chave privada plantado de propósito em fixture de teste da auditoria de bundle (B07/B08): o teste prova que `auditBundle.mjs` rejeita material privado em `dist/`. Não é chave real. | 2026-12-26 |
| `generic-api-key` em `gui/scripts/writeCiSummary.test.ts:212` (commit `5b6c6e1`, Alerta `#23`) | Token sintético com prefixo de provedor plantado de propósito em fixture de teste de sanitização do resumo de CI (S13): o teste prova que `writeCiSummary.mjs` nunca ecoa segredos ou mensagens de falha em `$GITHUB_STEP_SUMMARY`. Não é credencial real. | 2026-12-26 |
- **Exposição:** nenhum canal público nomeia um achado (veja "Onde ficam os resultados").
  Vulnerabilidades relatadas por terceiros seguem o [`SECURITY.md`](../../SECURITY.md).

## Limitações

- O GitHub desativa workflows agendados de repositórios públicos após 60 dias sem atividade.
- Nenhuma ferramenta substitui revisão: a ausência de achados não prova ausência de falhas.
