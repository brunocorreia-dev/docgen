# infrastructure

Scripts, empacotamento e dados operacionais do DocGen.

**Status:** em construção conforme as fases avançam.

| Diretório | Conteúdo | Fase |
|---|---|---|
| `packaging/desktop/` | Spike de `jlink`/`jpackage` e teste de fumaça do app desktop | F02 (existe) |
| `packaging/engine/` | Empacotador da engine (D-09) | F04 |
| `security/` | Gerador e publicação do relatório de segurança ([README](security/README.md)) | Existe |
| `catalog/` | Catálogo curado de modelos (D-16) | Pós-MVP |
| `scripts/` | Scripts de desenvolvimento e de CI; `with-test-vault.sh` dá aos testes um chaveiro descartável (ADR 0009) | F02 em diante |

Workflows de CI ficam em `.github/workflows/`, porque o GitHub só os reconhece nesse caminho.
