# L2 Studio: requisitos técnicos

## 1. O que é suportado

| Componente | Versão | Observação |
|---|---|---|
| Servidor | **L2J Mobius CT 2.6 High Five** e **CT 0 Interlude**; as outras 40 builds L2J Mobius são reconhecidas, mas não foram testadas | As fórmulas vêm do código-fonte do High Five; a diferença no drop dos raid bosses em Interlude, C1, C4 e C5 é considerada. L2OFF não é suportado |
| Cliente | **Lineage II High Five**, arquivos dat Ver413. Os clientes de outras crônicas o estúdio estuda sozinho | É preciso a pasta completa do cliente com `system\` e `Textures\` / `SysTextures\` |
| Banco | **MariaDB 11.8** (versão testada) | Acesso pelos programas de console `mariadb.exe` e `mariadb-dump.exe`, sem JDBC |
| Sistema | **Windows 10 / 11, 64 bits** | Testado no Windows 11 Pro. Linux e macOS não são suportados: o controle do servidor usa recursos do Windows |

## 2. Requisitos do PC

| Recurso | Mínimo | Recomendado | De onde vem o número |
|---|---|---|---|
| Processador | 4 núcleos x64 | 6+ núcleos | Os índices e simuladores usam várias threads |
| Memória | 8 GB, sem o sandbox | **16 GB** | Estúdio com os índices carregados ≈ 1,7 GB; game server até 4 GB pelo `java.cfg`; banco ≈ 0,5 GB; cliente do jogo 1–2 GB; sandbox mais ≈ 2 GB |
| Disco para o estúdio | 1 GB | 5 GB | Cache de miniaturas ≈ 140 MB; backups e cópias do banco crescem com o tempo |
| Espaço livre para as cópias automáticas do banco | 1 GB | — | A cópia é pulada se houver menos de 1 GB ou menos de três vezes o tamanho da última cópia |
| Tela | 1600 × 900 | 1920 × 1080 | A janela abre em 1600 × 960 |

A primeira execução completa da “Prontidão” em um PC com Windows 11 e 16 GB leva cerca de 20 s.
Abrir as fichas de novo é instantâneo.

## 3. Programas

| O quê | Para quê | De onde vem |
|---|---|---|
| **Java 27** | Executa o estúdio e (por padrão) o servidor | **Incluído** (`runtime\`, OpenJDK 27.0.1 via `jlink`). Não é preciso instalar; o Java do sistema não é usado |
| **Google Chrome ou Microsoft Edge** | A janela do estúdio (modo aplicativo) | Instalação comum. O Chrome é tentado primeiro, depois o Edge |
| **MariaDB** (`mariadbd.exe`, `mariadb.exe`, `mariadb-dump.exe`, `mariadb-admin.exe`; testado com 11.8) | “Banco de dados”, “Servidor”, cópias automáticas, sandbox | Qualquer pasta; encontrado automaticamente (pelo processo em execução, `Program Files`, `PATH`) ou escolhido em Configurações |
| **Motor L2ClientDat** com correções (GPL-3.0) | Leitura e gravação dos `.dat` do cliente | **Incluído** (`engine\L2ClientDat`) |
| **Ollama** e um modelo com suporte a ferramentas (opcional; testado com 0.35.0 e `llama3.1:8b`) | “Assistente de IA” | [ollama.com](https://ollama.com); o modelo ocupa ≈ 5 GB em disco. Mais uns 6 GB de memória livre; a placa de vídeo acelera as respostas |
| **Código-fonte / dist da build L2J Mobius** (opcional) | Valores de referência das configs (“diferente do padrão”) | Qualquer pasta, definida em Configurações |

> Todos os caminhos são definidos nas Configurações do estúdio e ficam em
> `data\config.json`; não há caminhos no código. Detalhes:
> [02-install.md](02-install.md), seção 3.

## 4. Rede e portas

| Porta | Quem | Acesso |
|---|---|---|
| **7788** | L2 Studio (definida em `data\config.json`) | Só `127.0.0.1`. Inacessível de outros computadores |
| das configs do servidor | O servidor real (login / game / ligação login↔game / banco). O estúdio lê de `login\config\Server.ini`, `game\config\Server.ini` e da URL em `game\config\Database.ini` | O estúdio só verifica se estão abertas e controla os processos |
| 11434 | Ollama (“Assistente de IA”) | O estúdio só acessa `127.0.0.1` |
| 12108 / 17779 / 19014 | Sandbox (login / game / ligação) | Só com o sandbox em execução |

Só a seção “Atualizações Mobius” precisa de internet: ela acessa o gitlab.com quando você
clica no botão ou ativa a verificação diária. Nada sobre o seu servidor é enviado. Não há
estatísticas de uso.

## 5. Arquitetura

```
Atalho / .bat ──► javaw (JDK 27) studio.jar ──► http://127.0.0.1:7788
                         │                            ▲
                         │ abre a janela              │ /api/* (JSON)
                         ▼                            │
               Chrome/Edge --app ── janela ── interface (React, web\dist)
                         │
   studio.jar ──► dat-bridge.jar (processo separado, GPL) ──► *.dat do cliente
              ──► mariadb.exe / mariadb-dump.exe ───────────► banco
              ──► Attach API ──► GameServer em execução (recarga de dados, parada normal)
              ──► arquivos do servidor (XML, ini, html) e do cliente (utx, dat)
```

| Parte | Tecnologia |
|---|---|
| Backend | Java (JDK 27), servidor HTTP embutido, sem frameworks e sem dependências de terceiros além dos formatos de arquivo |
| Formatos do cliente | l2io 2.2.5, l2tool, jsquish (MIT) para texturas; L2ClientDat (GPL-3.0, processo separado) para dat |
| Interface | React 18 + TypeScript (strict) + Tailwind 4 + Vite |
| Ligação com o servidor em execução | Java Attach API: um pequeno agente é carregado no processo do game e chama os mesmos métodos que o `//reload` e o desligamento normal |

## 6. Segurança

- **Somente local.** O serviço escuta em `127.0.0.1`. O cabeçalho `Host` é verificado, o que protege
  contra DNS rebinding.
- **Proteção contra outros sites.** Toda requisição a `/api/*` exige um cabeçalho especial. O navegador não
  deixa outro site enviá-lo sem permissão, e o estúdio não dá essa permissão.
- **Caminhos sob controle.** Os arquivos são indicados como “pacote + nome” ou por caminho relativo dentro das
  pastas configuradas. Sair das pastas do cliente, do servidor e dos dados do estúdio é proibido.
- **Senhas do banco:**
  - são lidas do `Database.ini` do servidor e do arquivo com a senha do root;
  - são passadas aos programas do MariaDB somente por variável de ambiente;
  - não aparecem na interface, nos logs nem no histórico;
  - o `Database.ini` fica oculto no editor de configs.
- **Ações perigosas** pedem confirmação e fazem uma cópia antes: gravar no banco, restaurar o banco, alterações em
  massa.
- **O sandbox** só pode apagar a própria pasta e se recusa a iniciar se o `Database.ini` dele não apontar para o banco
  de testes.

## 7. Onde o estúdio guarda os dados

| Caminho (dentro da pasta do estúdio) | O quê | Pode apagar? |
|---|---|---|
| `data\config.json` | Caminhos do cliente e do servidor, porta | Não, são as configurações |
| `data\language.txt` | Idioma do estúdio | Sim, passa a valer o idioma do Windows |
| `data\history.jsonl` | Histórico de alterações | Não, o desfazer seria perdido |
| `data\backups\` | Arquivos antes das alterações | Sim, mas não será possível desfazer alterações antigas |
| `data\db-backups\` | Cópias `.sql` do banco (manuais e `*-auto.sql`) | As manuais, como quiser; as automáticas giram sozinhas |
| `data\db-actions.jsonl` | Registro das ações no banco | Não recomendado |
| `data\structures\`, `data\learn\` | Estruturas aprendidas dos arquivos do cliente e cópias originais para comparação | Sim, o estúdio estuda o cliente de novo |
| `data\mobius\` | Arquivos do Mobius e os arquivos antes da atualização (`backup-*.zip`) | Sim, mas não será possível desfazer a atualização |
| `data\logs\`, `data\studio.log` | Logs do estúdio e dos servidores iniciados por ele | Sim |
| `data\chrome-profile\`, `edge-profile\` | Perfil da janela do estúdio | Sim |
| `cache\` | Índices e miniaturas | Sim, são recriados ao iniciar |
