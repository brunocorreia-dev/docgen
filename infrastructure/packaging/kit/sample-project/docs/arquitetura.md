# Arquitetura

Três pacotes, e a dependência vai num sentido só:

```text
horta-cli ──▶ horta-report ──▶ horta-core
     └────────────────────────────▲
```

- **`horta-core`** não lê a hora do sistema nem escreve na tela: recebe a data e a chuva e responde.
  Por isso os testes não dependem do dia em que rodam.
- **`horta-report`** transforma as respostas em texto. Não decide nada sobre rega.
- **`horta-cli`** lê os arquivos e os argumentos e junta os outros dois.

Só a biblioteca padrão do Python é usada. Uma dependência nova precisa de um motivo escrito aqui.
