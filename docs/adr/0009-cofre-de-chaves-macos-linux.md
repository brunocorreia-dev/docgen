# ADR 0009 — Chave do banco no cofre do sistema no macOS e no Linux

| Campo | Valor |
|---|---|
| Status | **Aceito** (2026-12-17) |
| Data | 2026-12-17 |
| Autor | Bruno Correia |
| Decisões pendentes relacionadas | D-26, D-22 |

## Contexto

O [ADR 0008](0008-criptografia-em-repouso.md) cifra o banco com uma chave aleatória de 256 bits,
guardada em `<dados>/keys/database.key`. No Windows, a chave é selada com DPAPI e só abre na conta
original. No macOS e no Linux, ela fica **em claro** num arquivo `0600`, dentro da mesma pasta do
banco (`protector=file`). Uma cópia da pasta de dados inteira (Time Machine, backup do Linux,
sincronização em nuvem, notebook perdido sem disco cifrado) leva o banco e a chave juntos. A
proteção prometida pela ameaça T-26 só vale, hoje, em um dos três sistemas. A auditoria técnica de
2026-12 classificou isso como risco alto (S-01).

Fatos e restrições que limitam a solução:

- **Java 21 (ADR 0006).** A API de funções nativas do Java (FFM) é prévia no Java 21 (JEP 442) e
  só é definitiva no 22 (JEP 454). Usá-la exigiria `--enable-preview` no aplicativo instalado.
- **JNA já está no runtime.** A `jna-platform-jpms` 5.19.1 vem com o OSHI e já sela a chave no
  Windows. O jar traz as bibliotecas nativas de macOS (arm64 e x86-64) e de Linux (x86-64 e
  arm64), além do mapeamento do CoreFoundation. Chamar uma biblioteca do sistema pela JNA não
  inicia processo, então não esbarra na regra de que só o `EngineProcessManager` inicia processos
  (`NoProcessExecutionTest`).
- **macOS.** O Keychain de login é cifrado com a senha de login e controla o acesso por aplicativo.
  O Keychain de proteção de dados (o do iCloud) exige entitlements e assinatura, que o DocGen ainda
  não tem (D-22). Sem assinatura Developer ID, a identidade do executável muda a cada versão. Por
  isso, depois de cada atualização, o macOS pede ao usuário que autorize de novo o acesso ao item.
- **Linux.** O padrão é a API Secret Service (D-Bus `org.freedesktop.secrets`), implementada pelo
  GNOME Keyring, que vem instalado no Ubuntu Desktop, e por outros cofres. A libsecret é a
  biblioteca cliente do sistema (pacote `libsecret-1-0`). Sem sessão gráfica (SSH, WSL, servidor)
  normalmente não há serviço. O Secret Service não separa aplicativos: qualquer processo do usuário
  na sessão lê o item. Malware rodando na própria conta, porém, já está fora do modelo de ameaças.
- **Prioridades do usuário (ADR 0008):** segurança, facilidade de uso e usabilidade, nessa ordem.

## Decisão

1. **Um protetor por sistema, com a mesma interface `KeyProtector` e o mesmo arquivo de chave**
   (cabeçalho `docgen-database-key-v1` e linha `protector=`):
   - **macOS:** `keychain`, item de senha genérica no Keychain de login, pela API `SecItem*` do
     Security.framework, marcado como não sincronizável;
   - **Linux:** `secret-service`, pela libsecret;
   - **Windows:** `dpapi`, sem mudança.
2. **Envelope.** O cofre guarda uma chave de proteção (KEK) aleatória de 256 bits, criada pelo
   DocGen. O `database.key` guarda a chave do banco cifrada com AES-256-GCM por essa KEK, com o
   cabeçalho do arquivo (versão, protetor e item) como dado autenticado. Abrir o banco exige o arquivo **e** o item do
   cofre: nenhum dos dois sozinho basta, e um arquivo adulterado é recusado.
3. **Um item por pasta de dados.** O item do cofre usa o serviço `io.github.brunocorreiadev.docgen`
   e a conta `database-key/<id>`. O `<id>` é um UUID aleatório gravado no arquivo de chave (linha `item=`). Outra
   instalação, ou a pasta de dados de um teste, nunca lê nem sobrescreve o item de outra pasta.
4. **O cofre é de quem decide.** Pedidos do sistema (desbloquear o keyring, autorizar o acesso no
   macOS) aparecem como janelas do próprio sistema. Com a chave já selada pelo cofre, se o usuário
   negar, se o cofre estiver bloqueado sem como perguntar ou se o item tiver sumido, a partida para
   com `DatabaseKeyException` e uma mensagem que diz o que fazer. **Nada é alterado nem apagado**,
   como no ADR 0008.
5. **Sem cofre, o arquivo continua, com aviso e sem rebaixamento.**
   - O protetor `file` só é usado quando não há cofre utilizável: biblioteca ou serviço ausente
     (Linux sem Secret Service, macOS sem sessão de login) ou cofre bloqueado sem como perguntar.
     Isso vale na criação da chave e, para uma chave que já é `file`, enquanto a situação durar.
   - A tela de configurações mostra como a chave está protegida (cofre do sistema ou só
     permissões de arquivo), e o log registra o mesmo.
   - Quando o cofre aparecer, a chave é promovida (item 6).
   - Uma chave selada pelo cofre nunca volta a `file`, mesmo que o serviço suma: nesse caso, a
     partida para com mensagem.
6. **Promoção de `file` para o cofre, trocando a chave do banco.** Vale para instalações que já
   têm uma chave `file` e para o caso do item 5. A ordem é:
   1. criar a KEK no cofre e lê-la de volta;
   2. gerar uma chave nova para o banco e gravar `database.key.next`, já selada pelo cofre, sem
      substituir nada;
   3. copiar o arquivo do banco (a cópia continua cifrada com a chave antiga) e trocar a cifra da
      chave antiga para a nova com `ChangeFileEncryption`;
   4. conferir que o banco abre com a chave nova;
   5. só então `database.key.next` substitui `database.key` (a única substituição permitida do
      arquivo de chave) e a cópia é apagada. As cópias de segurança de migração feitas com a chave
      antiga também são apagadas: nenhuma chave guardada as abre mais.

   Uma interrupção em qualquer passo é concluída ou desfeita na partida seguinte, como a conversão
   do ADR 0008 (`DatabaseEncryption`). A chave muda porque a antiga, em claro, pode já estar em
   backups. Só selar a mesma chave deixaria esses backups abrirem todas as cópias futuras do
   banco. Com a chave nova, um backup antigo abre só o banco daquela época.
7. **Só a JNA que já existe.** Nenhuma dependência Java é acrescentada.
   - **macOS:** mapeamento mínimo de `SecItemAdd`, `SecItemCopyMatching` e `SecItemDelete` sobre o
     CoreFoundation da `jna-platform`.
   - **Linux:** `libsecret-1` e `glib-2.0` carregadas em tempo de execução. Os pacotes `.deb` e
     `.rpm` declaram a libsecret como dependência. Se a biblioteca faltar, vale o item 5.
8. **Desacoplado do D-22.** A assinatura dos instaladores não é pré-requisito. Quando vier, ela só
   elimina o novo pedido de autorização a cada atualização do macOS, sem mudar formato nem fluxo.

## Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Manter o arquivo `0600` | É a falha S-01: quem copia a pasta de dados leva a chave junto. |
| Esperar a assinatura (D-22) para resolver o macOS | Deixa o macOS sem proteção por tempo indeterminado, porque o certificado tem custo. Um pedido de autorização a cada atualização é aceitável, dada a prioridade da segurança. Assinar depois remove o pedido sem mudar mais nada. |
| FFM do Java em vez de JNA | É prévia no Java 21 e exigiria `--enable-preview` em produção. Reavaliar quando o projeto passar para uma versão em que a FFM seja definitiva. |
| Chamar `security` (macOS) ou `secret-tool` (Linux) como processo | Fora do `EngineProcessManager`, iniciar processo é proibido (`NoProcessExecutionTest`). Além disso, `security add-generic-password -w <segredo>` deixa o segredo na linha de comando, visível a outros processos. |
| Cliente D-Bus em Java puro (dbus-java e uma biblioteca de Secret Service) | Traz dependências novas e um transporte próprio, e reimplementa a sessão cifrada do Secret Service. A libsecret faz isso e já vem com o sistema. |
| Guardar a chave do banco direto no cofre, sem envelope | Cada sistema teria um formato diferente, o arquivo não seria autenticado e trocar a chave do banco exigiria mexer no cofre. A simplificação é pequena. |
| Mover o arquivo de chave para fora da pasta de dados (por exemplo, `~/.config`) | Um backup do diretório pessoal leva os dois. Só muda o caminho. |
| Keychain de proteção de dados ou Secure Enclave | Exigem entitlements e assinatura (D-22). |
| Senha digitada a cada abertura | Rejeitada no ADR 0008 (facilidade de uso, risco de perder os dados por esquecimento). Continua como opção futura. |

## Consequências

**Positivas**

- Uma cópia da pasta de dados não abre o banco em nenhum dos três sistemas. T-26 passa a valer
  fora do Windows.
- Nenhuma dependência Java nova e nenhum processo novo.
- Instalações antigas são promovidas sozinhas, e a chave antiga, que pode estar em backups, deixa de
  abrir o banco atual.
- Mesmo formato de arquivo e mesmo tratamento de erro nos três sistemas.

**Negativas / custos**

- **macOS, enquanto o D-22 estiver aberto:** depois de cada atualização, o sistema pede autorização
  para acessar o item. Costuma pedir a senha de login para "Permitir sempre". Negar impede a
  partida até o usuário autorizar.
- **Linux sem sessão gráfica:** nada muda em relação a hoje (item 5). O Secret Service não isola
  aplicativos.
- **Perder o item do cofre torna os dados irrecuperáveis:** apagar o keychain ou o keyring,
  reinstalar o sistema ou levar a pasta para outro computador. É o mesmo que acontece hoje ao
  perder o perfil no Windows. Mover a pasta de dados para outro computador deixa de funcionar nos
  três sistemas; uma exportação protegida por senha fica como trabalho futuro.
- **Backup completo do diretório pessoal:** ele leva também o keychain ou o keyring, que são
  cifrados com a senha de login. Quem tem o backup ainda precisa descobrir essa senha. O mesmo
  vale para o DPAPI no Windows.
- A promoção reescreve o banco uma vez, num tempo proporcional ao tamanho do arquivo.
- Código nativo novo (mapeamentos JNA) para manter e testar em dois sistemas.
- O CI precisa de um cofre real: um keychain temporário no job de macOS e o GNOME Keyring numa
  sessão D-Bus própria no job de Linux.

## Critérios de validação

- **Protetores, com um cofre falso:**
  - o envelope abre o que fechou;
  - cabeçalho ou texto cifrado adulterado é recusado;
  - item ausente, negado ou bloqueado para a partida com `DatabaseKeyException` sem alterar nada;
  - uma chave `keychain` ou `secret-service` nunca é relida como `file`;
  - uma chave `file` é promovida quando o cofre aparece.
- **Promoção (no estilo do `DatabaseEncryptionTest`):**
  - o banco abre com a chave nova e não abre mais com a antiga;
  - uma interrupção depois de cada passo do item 6 é concluída ou desfeita na partida seguinte;
  - em erro, nada é apagado.
- **Integração no CI:**
  - macOS: keychain temporário criado no job; o item é criado, lido e removido ao fim;
  - Linux: `dbus-run-session` com `gnome-keyring-daemon --unlock`;
  - Linux sem serviço: cai em `file` e mostra o aviso.
- **Sem chave em claro:** no macOS e no Linux, o `database.key` não contém a chave do banco em claro
  nem em Base64 (mesma verificação de `onWindowsTheKeyIsNeverStoredInTheClear`).
- **Nenhum processo novo:** o `NoProcessExecutionTest` continua passando.
- **Documentação:** ao implementar, o modelo de ameaças (T-26, T-28 e o risco residual "chave do
  banco em arquivo no macOS e no Linux") e o guia do usuário (`docs/usuario/rodar-hoje.md`,
  `docs/usuario/instalacao.md`) explicam o pedido de autorização no macOS, o aviso de proteção por
  arquivo e a impossibilidade de levar a pasta de dados para outro computador.
