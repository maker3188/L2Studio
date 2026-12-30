# L2 Studio: instalação e primeiro uso

O estúdio pode ser instalado em qualquer pasta de qualquer PC com Windows. O Java vem no
pacote, não é preciso instalar. Na primeira execução o estúdio procura sozinho o servidor,
o cliente e o MariaDB; o que ele não encontrar você escolhe com o mouse em Configurações.

---

## 1. O que o PC precisa ter

- [ ] Windows 10 ou 11, 64 bits; 4 GB de memória, 8+ GB se o game server roda no mesmo PC
      (detalhes: [06-requirements.md](06-requirements.md)).
- [ ] **Google Chrome ou Microsoft Edge**: a janela do estúdio abre nele.
- [ ] **Servidor L2J Mobius** (High Five, Interlude ou outra crônica) em qualquer pasta (com
      `game\`, `login\`, `libs\` dentro). Ainda não tem servidor? O estúdio baixa e compila
      um em “Atualizações Mobius”.
- [ ] **Cliente Lineage II da mesma crônica** em qualquer pasta.
- [ ] **MariaDB** (opcional) para “Servidor”, “Banco de dados”, cópias do banco e o sandbox.

Cada item só é necessário para as suas próprias seções:

| Sem | Não funciona |
|---|---|
| Cliente | Texturas, DAT, a ligação servidor ↔ cliente nas fichas |
| MariaDB | Iniciar o banco, “Banco de dados”, cópias, sandbox |
| Arquivo com a senha do root | Criar o banco do sandbox, se a conta do `Database.ini` não tiver permissão `CREATE DATABASE` |
| Código-fonte do Mobius (dist) | A marca “diferente do padrão” nas configurações do servidor |

## 2. Instalação

1. Baixe o `L2Studio-<versão>.zip` e extraia em qualquer pasta temporária.
2. Execute o **`Install.bat`**. Ele pergunta a pasta de instalação (por padrão
   `%LOCALAPPDATA%\L2Studio`, sem precisar de administrador) e então:
   - copia o estúdio com o Java e o motor dos `.dat` do cliente;
   - verifica se o Java, o motor e um navegador estão presentes e faz um teste de
     inicialização;
   - cria o atalho “L2 Studio” na área de trabalho e no menu Iniciar, e o atalho
     “Desinstalar L2 Studio”;
   - registra o estúdio em “Aplicativos” do Windows;
   - abre o estúdio.
3. A pasta temporária pode ser apagada.

O instalador não altera nada no servidor, no cliente nem no banco. Eles não fazem parte da
instalação: são arquivos seus, e o estúdio os encontra ou você indica onde estão. Se já houver
na área de trabalho um atalho “L2 Studio” que aponta para outro lugar, o instalador pergunta se
deve substituí-lo.

O instalador **se recusa** a instalar na pasta do código-fonte do estúdio ou em uma pasta não
vazia que pertença a outra coisa. Se a pasta escolhida já tiver o estúdio, ele é atualizado e os
dados (`data\`) são mantidos.

Opções para scripts: `Install.bat -Target D:\L2Studio -Silent
[-NoShortcuts] [-NoSmoke] [-NoLaunch] [-Lang ru|en|pt-BR]`.

**Idioma.** O instalador e o estúdio usam o idioma do Windows: russo, português ou, para os
demais, inglês. Você pode trocar no próprio estúdio, na parte de baixo da janela.

**Sem instalar:** o `L2Studio.bat` abre o estúdio direto da pasta extraída; o
`CreateShortcut.bat` cria um atalho na área de trabalho.

O que há na pasta de instalação:

| Pasta / arquivo | O que é |
|---|---|
| `L2Studio.bat` | Abre o estúdio |
| `Uninstall.bat` | Desinstala |
| `runtime\` | Java (OpenJDK 27), só para o estúdio e o servidor; não mexe no sistema |
| `backend\`, `web\` | O próprio estúdio |
| `dat-bridge\`, `engine\L2ClientDat\` | Leitura e gravação dos `.dat` do cliente (GPL-3.0, processo separado) |
| `docs\` | Documentação; abra `docs\L2Studio-docs-pt-BR.html` no navegador |
| `LICENSES\` | Licenças dos componentes |
| `.l2studio-install` | Marca de instalação: por ela o desinstalador reconhece a própria pasta |

As pastas `data\` (configurações, histórico, backups, projetos) e `cache\` (índice de texturas) são
criadas pelo próprio estúdio na primeira execução.

## 3. Primeiro uso: configuração

Na primeira execução (ou quando falta uma pasta obrigatória) o estúdio abre as **Configurações** com
a dica “Primeiro uso: configuração em três passos”:

1. **“Encontrar automaticamente”.** O estúdio procura nos discos a pasta do servidor (`game\data` +
   `libs` + `login`), o cliente (`system` + `SysTextures`), o MariaDB (pelo processo em execução,
   `Program Files`, `PATH`), o `my.ini` dele e o código-fonte do Mobius. O motor L2ClientDat vem de
   `engine\`. A busca só lê as pastas e não altera nada.
2. **Não encontrou? Use o botão com a pasta** à direita do campo para escolher a pasta ou o arquivo. O
   botão com a lupa mostra todas as opções encontradas para um campo.
3. **“Salvar”.** Cada campo mostra “encontrado” ou explica o que está errado.

O bloco **“O que foi reconhecido”** mostra a build do servidor, o cliente e as portas:

- a build é reconhecida pelo `GameServer.jar` e pela lista de protocolos em
  `game\config\Server.ini`;
- as portas do banco, do login e do game são lidas das configs do servidor (`Database.ini`,
  `Server.ini`); não é preciso informá-las;
- “Testado” aparece para High Five (servidor e cliente) e Interlude (servidor). As outras builds L2J Mobius
  são reconhecidas, mas o estúdio não foi testado nelas: faça uma cópia antes da primeira gravação.
- um cliente de outra crônica ou com addons é estudado pelo estúdio assim que você indica a pasta: seção
  “Estudo do cliente”.

Depois:

- a primeira indexação das texturas leva alguns minutos; o progresso aparece na barra de status;
- **Laboratório → Prontidão** é a melhor verificação da configuração: o que não pôde ser executado aparece
  como “ignorado”, com o motivo.

### Todas as configurações

| Campo | Obrigatório | O que é |
|---|---|---|
| Pasta do servidor | sim | Onde estão `game`, `login`, `libs` |
| Pasta do cliente | sim | Onde estão `system`, `SysTextures`, `Textures` |
| MariaDB (pasta bin) | não | Onde estão `mariadbd.exe` e `mariadb.exe` |
| my.ini do banco | não | Com qual arquivo iniciar o MariaDB; vazio: o dele próprio |
| Motor L2ClientDat | não | No pacote: `engine\L2ClientDat` |
| Pasta do sandbox | não | Pasta vazia ou nova. O estúdio apaga e recria **somente ela**, e só se tiver a marca dele. Não pode ser: raiz do disco, dentro do servidor ou do cliente, pasta com outros arquivos |
| Arquivo com a senha do root | não | Arquivo de texto com a linha `root password: …`. Vazio: o estúdio usa a conta do `Database.ini` do servidor. A senha nunca é mostrada nem gravada em logs |
| Código-fonte do Mobius (dist) | não | Referência para “diferente do padrão” |
| java.exe do servidor | não | Vazio: o servidor roda com o Java do estúdio, em `runtime\` |

Tudo fica em `data\config.json`, na pasta do estúdio.

## 4. Verificar se tudo funciona

| O que verificar | Como | Esperado |
|---|---|---|
| A janela abre | `L2Studio.bat` | Janela sem barra de endereço, tema escuro |
| Caminhos encontrados | “Configurações” | “encontrado” em verde no servidor e no cliente |
| O cliente aparece | “Texturas” | Lista de pacotes, miniaturas |
| O DAT funciona | “Dados (DAT)” → itemname-e | Tabela de linhas |
| O servidor aparece | “Itens” → qualquer item | Ficha com os blocos “Cliente” e “Servidor” |
| Controle do servidor | “Servidor” | Cartões Banco / Login / Game com as portas das configs |
| Banco | “Banco de dados” → “Tabelas” | Lista de tabelas (com o banco em execução) |
| Recarregar no jogo | “Servidor” → “Aplicar no jogo” → HTML | Concluído em N ms (com o game server em execução) |

## 5. Atualização

Extraia o novo pacote e execute o `Install.bat` dele informando a mesma pasta de instalação. O
instalador fecha o estúdio aberto, substitui o programa (`backend\`, `web\`, `runtime\`,
`dat-bridge\`, `engine\`, `docs\`) e **não mexe em `data\`**: configurações, histórico, backups, cópias do
banco e projetos. As configurações que não existiam na versão antiga são encontradas pelo estúdio ao
iniciar. A pasta `cache\` pode ser apagada; ela é recriada.

## 6. Desinstalação

Execute o **`Uninstall.bat`** da pasta de instalação, “Desinstalar L2 Studio” no menu Iniciar ou use
“Aplicativos” do Windows. O desinstalador mostra o que será removido e pede confirmação.

**É removido:** o programa do estúdio (com o Java e o motor de `.dat`), os atalhos da área de trabalho e do
menu Iniciar, o registro em “Aplicativos”. O estúdio aberto e a janela dele são fechados automaticamente.

**Os dados do estúdio** (histórico, backups de arquivos, cópias do banco, lista de projetos) são uma pergunta
à parte:
- **manter** (padrão): a pasta `data\` fica, e uma nova instalação na mesma pasta aproveita o histórico, os
  backups e os projetos;
- **apagar tudo**: apaga a pasta inteira e os sandboxes do estúdio fora dela (só os que têm a marca dele).
  Depois disso não é possível desfazer as alterações anteriores.

**Nunca é apagado:** o servidor, o cliente do jogo, o MariaDB e o banco do jogo, qualquer arquivo seu. O banco do
sandbox, `l2sandbox`, permanece no MariaDB: apague-o em “Banco de dados” antes de desinstalar o estúdio.

Proteção contra erros:
- ele se recusa se o servidor, o cliente ou o MariaDB estiver dentro da pasta do estúdio (em Configurações isso
  aparece como aviso vermelho): mova-os antes;
- ele se recusa se houver um processo do servidor ou do banco rodando a partir da pasta do estúdio (eles usam o
  Java do estúdio): pare-os, senão o servidor seria encerrado sem salvar;
- ele não apaga a pasta do código-fonte do estúdio nem uma pasta sem a marca de instalação, como um pacote
  extraído;
- um atalho só é removido se apontar para esta instalação.

Opções para scripts: `Uninstall.bat -Silent -Data keep|delete [-Lang ru|en|pt-BR]`.

## 7. Se algo der errado

| Sintoma | Causa e solução |
|---|---|
| O `L2Studio.bat` não abre nada | Veja `data\studio.log` na pasta do estúdio. Confira se o pacote foi extraído por completo (existe `runtime\bin\javaw.exe`) |
| A janela não abriu, mas o serviço está rodando | Abra `http://127.0.0.1:7788` no Chrome. Em alguns PCs o Edge fecha sozinho no modo aplicativo; nesse caso o estúdio tenta o Chrome |
| A janela abriu em outro endereço (7789…7798) | A porta 7788 está em uso por outro programa, e o estúdio pegou a próxima livre. Para um endereço fixo, defina uma `port` livre em `data\config.json` |
| “Encontrar automaticamente” não achou nada | O servidor ou o cliente está muito fundo no disco: escolha com o botão da pasta |
| O cliente está em execução e a gravação fica bloqueada | Feche o jogo (`l2.exe`). Os arquivos do cliente não podem ser alterados com o jogo aberto |
| “Banco de dados” diz que o banco não está rodando | Inicie o banco em “Servidor” |
| A pasta do MariaDB não está definida em Configurações | Informe a pasta `bin` do MariaDB em Configurações |
| A pasta do sandbox não está vazia e não é um sandbox | Escolha uma pasta vazia ou nova: o estúdio não apaga arquivos alheios |
| O DAT não abre | Confira “Motor L2ClientDat” em Configurações (no pacote: `engine\L2ClientDat`) |
| “Aplicar no jogo” não funciona | O game server precisa estar rodando neste PC com a mesma conta do Windows |
| Algo quebrou depois de uma alteração | “Histórico” → “Desfazer” na entrada correspondente |
