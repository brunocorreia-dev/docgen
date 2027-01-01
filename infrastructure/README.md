# infrastructure

Scripts, empacotamento e dados operacionais do DocGen.

**Status:** em construção conforme as fases avançam.

| Diretório | Conteúdo | Fase |
|---|---|---|
| `packaging/desktop/` | Pacote e instaladores (`jlink`/`jpackage`), testes de fumaça e o teste do primeiro uso do produto instalado (`first_use_test.py`) | F02 (existe) |
| `packaging/engine/` | Empacotador da engine (D-09) | F04 |
| `packaging/legal/` | Avisos de licença dos componentes que vão no pacote | Existe |
| `packaging/kit/` | Kit de uso pessoal para Windows: menu, scripts, projeto de exemplo e os testes deles | Existe |
| `security/` | Gerador e publicação do relatório de segurança ([README](security/README.md)) | Existe |
| `catalog/` | Catálogo curado de modelos (D-16) | Pós-MVP |
| `scripts/` | Scripts de desenvolvimento e de CI; `with-test-vault.sh` dá aos testes um chaveiro descartável (ADR 0009) | F02 em diante |

Workflows de CI ficam em `.github/workflows/`, porque o GitHub só os reconhece nesse caminho.
