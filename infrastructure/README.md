# infrastructure

Scripts, empacotamento e dados operacionais do DocGen.

**Status:** vazio. O conteúdo é criado conforme as fases avançam.

| Diretório (futuro) | Conteúdo | Fase |
|---|---|---|
| `packaging/` | Configuração de `jpackage`/`jlink` por SO e do empacotador da engine (D-09) | F02 e F04 (spikes), F08 |
| `catalog/` | Catálogo curado de modelos (D-16) | Pós-MVP |
| `scripts/` | Scripts de desenvolvimento (build local, execução) | F02 em diante |

Workflows de CI ficam em `.github/workflows/`, porque o GitHub só os reconhece nesse caminho.
