# L2 Studio: visão geral

O **L2 Studio** é uma ferramenta gratuita de desktop para o administrador de um
servidor Lineage II baseado em L2J Mobius: High Five, Interlude e outras crônicas. Ele abre o servidor, o
cliente e o banco de dados em uma só janela, mostra as ligações entre os dados, edita,
aplica as alterações no servidor em execução e verifica o servidor antes da abertura.

## Que problema ele resolve

Um servidor de Lineage II são milhares de arquivos XML, dezenas de `.dat`
criptografados do cliente, centenas de pacotes de texturas e um banco de dados.
Normalmente tudo isso é editado à mão e com várias ferramentas, e quem encontra os erros
são os jogadores: um item sem ícone, um NPC com a loja vazia, uma quest que não dá para
começar, um set que nunca completa.

| Antes | Agora |
|---|---|
| Cinco ferramentas e o Bloco de Notas | Uma janela: cliente + servidor + banco |
| Editar às cegas | Ficha de cada objeto: servidor, cliente, ícone, quem usa |
| Reiniciar a cada alteração | “Aplicar no jogo” (como o `//reload`) para a maioria dos dados |
| Os jogadores encontram os erros | Verificações de integridade e o semáforo “Prontidão” |
| “Quanto vai dropar?” no chute | Simuladores com as fórmulas do servidor |
| Medo de quebrar um arquivo | Toda alteração tem backup e se desfaz com um clique |

O estúdio entende as **ligações**: item → sua linha no cliente → ícone; NPC → seus
diálogos → lojas → drop; skill → quem aprende e usa. Por isso ele encontra erros que um
editor isolado não mostra.

## Seções

| Seção | Em resumo |
|---|---|
| Texturas | ver e buscar em todos os pacotes do cliente, substituir por PNG |
| Dados (DAT) | arquivos do cliente: editor em tabela com gravação segura |
| Estudo do cliente | decifra arquivos alterados e fora do padrão, mostra o que um addon trouxe |
| Itens | servidor + cliente + ícone, edição, “criar com base em” |
| Sets de armadura | verificação pela lógica do servidor, edição, criação |
| Receitas | verificação, edição, criação, gravação do livro de receitas do cliente |
| Classes | árvore de skills com verificação e edição, itens iniciais, pontos de início |
| Mapa do mundo | relevo, spawns, territórios, zonas, raids, teleportes; mover pontos com o mouse |
| Spawns | todos os spawns em tabela: quantidade, respawn, operações em massa |
| Raid bosses | locais e respawn dos raid bosses do banco |
| Zonas | altura, parâmetros e vértices das zonas, operações em massa, novas zonas |
| Quests | levels, quantidades, chances e recompensas das quests |
| Skills | valores por nível, edição com gráfico, “criar com base em” |
| NPC | atributos, drop, skills, diálogos, spawn, edição, “cópia” |
| HTML | editor de diálogos com prévia nas texturas do cliente e verificação |
| Alt+B | construtor do Community Board: menu, botões, cartões, rates |
| Lojas | multisells e lojas: busca, edição |
| Verificação | relatório de integridade de itens, NPCs, skills e HTML |
| Laboratório | simuladores e dossiês: prontidão, drop, farm, level up, encantamento, craft, bosses, sieges, sandbox |
| Config. do servidor | todos os `.ini` com descrições e diferenças do padrão |
| Servidor | iniciar e parar banco, login e game, logs |
| Banco de dados | tabelas, personagens, GM, console SQL, cópias |
| Atualizações Mobius | novas correções da equipe Mobius mantendo as suas edições, build limpa |
| Pacotes | suas alterações em um arquivo, para outro servidor |
| Histórico | todas as alterações, com desfazer |

## Documentos

| Arquivo | Conteúdo |
|---|---|
| [02-install.md](02-install.md) | Instalação, primeiro uso, atualização, desinstalação, solução de problemas |
| [03-quickstart.md](03-quickstart.md) | Tarefas comuns passo a passo |
| [04-features.md](04-features.md) | Todas as seções em detalhes |
| [05-data-safety.md](05-data-safety.md) | Backups, desfazer, o que é gravado e onde, senhas |
| [06-requirements.md](06-requirements.md) | Requisitos do PC, portas, arquitetura, segurança |
| [07-limitations.md](07-limitations.md) | Limitações e o que não foi testado |
| [08-third-party.md](08-third-party.md) | Componentes de terceiros e licenças |
| [CHANGELOG.pt-BR.md](../../CHANGELOG.pt-BR.md) | Novidades |
