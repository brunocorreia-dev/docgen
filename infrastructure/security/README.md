# Análise contínua de segurança

Workflow [`security`](../../.github/workflows/security.yml): roda a cada 8 horas (00:17, 08:17 e
16:17 UTC), em todo pull request, a cada push na `main` e sob demanda.

| Verificação | Ferramenta (licença) | O que encontra |
|---|---|---|
| Dependências | OSV-Scanner (Apache-2.0) + plugin CycloneDX do Maven (Apache-2.0) | Vulnerabilidades conhecidas nas dependências que vão para o instalador, incluindo as transitivas. O Maven resolve a árvore real num SBOM CycloneDX e o OSV-Scanner verifica esse SBOM: sozinho, ele não resolve o `docgen-backend` local e só via 4 pacotes. Dependências de teste ficam de fora. O Python entra na Fase 04 |
| Código | CodeQL, consultas `security-extended` (gratuito para repositórios públicos) | Falhas no código Java e nos workflows do GitHub Actions (injeção, uso inseguro de tokens) |
| Segredos | Gitleaks (MIT) | Credenciais em todo o histórico do git |

## Relatório diário

- A primeira execução do dia (UTC) abre a issue **"Relatório de segurança — AAAA-MM-DD"** com a
  etiqueta `relatorio-seguranca` e fecha os relatórios dos dias anteriores.
- As execuções seguintes do mesmo dia só comentam na issue se os achados mudarem.
- O mesmo relatório aparece no resumo de cada execução do workflow.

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
- **Exposição:** o repositório é público, então o relatório também é. Enquanto não houver
  release, isso não expõe usuários. Antes da primeira release (Fase 08), os detalhes de achados
  no próprio código passam a ficar só na aba *Security* do GitHub, e a issue mostra apenas
  as contagens.

## Limitações

- O GitHub desativa workflows agendados de repositórios públicos após 60 dias sem atividade.
- Nenhuma ferramenta substitui revisão: a ausência de achados não prova ausência de falhas.
