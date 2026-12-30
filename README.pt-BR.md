# L2 Studio

[English](README.md) · Português (Brasil) · [Русский](README.ru.md)

![L2 Studio](docs/images/cover.png)

**[Baixar](../../releases/latest)** · [Documentação](docs/pt-BR/01-overview.md) · [O que foi testado](docs/pt-BR/07-limitations.md) · [Relatar um erro](../../issues)

O servidor e o cliente de Lineage II em uma só janela. O L2 Studio mostra como os
dados estão ligados, edita, encontra erros e calcula drop e progressão antes dos
seus jogadores. Feito para as builds **L2J Mobius**: High Five, Interlude e outras
crônicas.

Windows 10/11. Interface em português do Brasil, inglês e russo. Gratuito e de
código aberto (GPL-3.0-or-later).

## O que ele faz

- **Tudo está ligado.** Item → quem dropa → em qual loja é vendido → qual é o
  ícone. Cada link abre em sua própria aba.
- **Edição.** Itens, NPCs, drop, skills, sets de armadura, receitas, lojas,
  spawns, zonas, quests, diálogos de NPC, a janela Alt+B, texturas e tabelas
  `.dat` do cliente, configurações do servidor.
- **Estudo do cliente.** O estúdio decifra sozinho os `.dat` alterados e fora do
  padrão: reconhece a crônica, encontra campos novos, mostra o que um addon trouxe
  e já permite editar.
- **Atualizações Mobius.** As novas correções da equipe L2J Mobius são
  instaladas no seu servidor e as suas edições ficam. Um botão desfaz tudo. O
  estúdio também baixa e compila um servidor limpo de qualquer crônica.
- **Verificação de erros.** Diálogos quebrados, itens sem ícone, sets que não
  fecham, lojas vazias, quests que não podem ser iniciadas.
- **Simuladores.** Drop, farm, progressão, encantamento e craft pelas fórmulas do
  servidor com as suas rates.
- **Controle do servidor.** Iniciar e parar o banco, o login e o game server, ver
  os logs, aplicar edições sem reiniciar.
- **Assistente de IA (opcional).** Responde sobre o seu servidor e sugere
  edições. Roda no seu PC com o Ollama; nada é enviado à internet.
- **Seguro.** Backup antes de cada gravação em arquivo e desfazer no Histórico.

## Telas

| | |
|---|---|
| ![](docs/images/03-split.jpg)<br>Um NPC e a missão dele lado a lado | ![](docs/images/01-map.jpg)<br>Mapa do mundo: spawns, zonas, chefes |
| ![](docs/images/06-where.jpg)<br>Onde farmar um item, com as suas taxas | ![](docs/images/17-learn.jpg)<br>Estudo do cliente: arquivos `.dat` alterados |
| ![](docs/images/18-updates.jpg)<br>Atualizações do Mobius com as suas edições | ![](docs/images/04-item.jpg)<br>Ficha do item: drop, lojas, conjuntos, ícone |

## Instalação

1. Extraia o `L2Studio-<versão>.zip` em qualquer pasta.
2. Execute o `Install.bat`. O Java já vem dentro; não precisa de direitos de
   administrador.
3. Em Configurações clique em “Encontrar automaticamente”, confira as pastas do
   servidor e do cliente e clique em “Salvar”.

Sem instalar: execute o `L2Studio.bat` direto da pasta extraída. O servidor, o
cliente do jogo e o MariaDB não estão incluídos. Detalhes:
[docs/pt-BR/02-install.md](docs/pt-BR/02-install.md).

O trabalho com High Five foi testado dentro do jogo. Faça uma cópia antes da
primeira edição de um servidor real. O que foi testado em outras crônicas e o que o
estúdio não faz: [docs/pt-BR/07-limitations.md](docs/pt-BR/07-limitations.md).

## Documentação

Tudo em uma página: `docs/L2Studio-docs-pt-BR.html`.

| Arquivo | O que é |
|---|---|
| [docs/pt-BR/01-overview.md](docs/pt-BR/01-overview.md) | Visão geral e lista de seções |
| [docs/pt-BR/02-install.md](docs/pt-BR/02-install.md) | Instalar, atualizar, desinstalar, resolver problemas |
| [docs/pt-BR/03-quickstart.md](docs/pt-BR/03-quickstart.md) | Tarefas comuns passo a passo |
| [docs/pt-BR/04-features.md](docs/pt-BR/04-features.md) | Todas as seções em detalhe |
| [docs/pt-BR/05-data-safety.md](docs/pt-BR/05-data-safety.md) | Backups, desfazer, senhas |
| [docs/pt-BR/06-requirements.md](docs/pt-BR/06-requirements.md) | Requisitos, portas, estrutura |
| [docs/pt-BR/07-limitations.md](docs/pt-BR/07-limitations.md) | O que foi testado e limitações |
| [docs/pt-BR/08-third-party.md](docs/pt-BR/08-third-party.md) | Componentes de terceiros |
| [CHANGELOG.pt-BR.md](CHANGELOG.pt-BR.md) | Novidades |
| [BUILDING.pt-BR.md](BUILDING.pt-BR.md) | Compilar a partir do código-fonte |
| [CONTRIBUTING.pt-BR.md](CONTRIBUTING.pt-BR.md) | Como relatar erros e enviar mudanças |

## Precisa de algo sob medida?

O estúdio é gratuito. O autor também aceita trabalho pago para o seu servidor: um
cliente com arquivos fora do comum, mudança para uma versão nova do Mobius com as
suas edições, montagem de um servidor, uma função que só o seu projeto precisa.
Diga a crônica e o que você quer; o preço é combinado antes de começar.

Contato: Telegram [@makerklaus](https://t.me/makerklaus), MakerKlausDev@proton.me
ou mensagem privada no fórum.

## Autor e licença

Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>

O L2 Studio é software livre sob a GNU General Public License, versão 3 ou
posterior: veja [LICENSE](LICENSE). Você pode usar, alterar e compartilhar; se
distribuir uma versão alterada, publique o código-fonte dela sob a mesma licença.
Não há garantia. O código-fonte está em `L2Studio-<versão>-src.zip`. As partes de
terceiros mantêm seus autores e licenças: veja [NOTICE.txt](NOTICE.txt).

Lineage II é marca registrada do seu titular. O L2 Studio é uma ferramenta
independente, sem ligação com o titular, e não contém arquivos do jogo.
