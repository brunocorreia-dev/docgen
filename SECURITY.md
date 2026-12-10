# Política de Segurança

## Versões suportadas

O DocGen ainda não tem nenhuma versão publicada. Esta seção será atualizada a partir da
primeira release.

## Como relatar uma vulnerabilidade

**Não abra uma issue pública** para relatar vulnerabilidades.

Use o relato privado do GitHub: na aba **Security** do repositório, clique em
**Report a vulnerability**. Inclua, se possível:

- descrição do problema e impacto;
- passos para reproduzir ou prova de conceito;
- versão ou commit afetado;
- sugestão de correção, se houver.

## O que esperar

O projeto é mantido por uma pessoa. O objetivo é confirmar o recebimento em até 7 dias e
informar o plano de correção depois da análise. A divulgação pública ocorre após a correção
ou em comum acordo com quem relatou.

## Escopo

Interessam especialmente:

- leitura ou escrita de arquivos fora dos diretórios autorizados;
- envio de dados do usuário para fora da máquina;
- acesso não autorizado à engine local;
- execução de código a partir de repositórios analisados, anexos ou respostas da IA;
- vazamento de segredos em logs ou resultados.

O modelo de ameaças está em [`docs/arquitetura/modelo-de-ameacas.md`](docs/arquitetura/modelo-de-ameacas.md).
