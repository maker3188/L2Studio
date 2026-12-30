# L2 Studio: recursos

Os números dos exemplos são da build padrão L2J Mobius CT 2.6 High Five e do cliente dela.
Em outra build eles serão diferentes.

Como ler esta página:
- **Lê**: de onde vêm os dados.
- **Grava**: quais arquivos a alteração modifica. Toda gravação tem backup e desfazer, veja
  [05-data-safety.md](05-data-safety.md).
- **No jogo**: como a alteração chega ao servidor em execução.

---

## 1. Comum a todas as seções

- **Uma janela.** O estúdio abre em janela própria, sem barra de endereço (modo aplicativo do
  Chrome ou do Edge). As seções ficam à esquerda e a barra de status embaixo.
- **Abas.** Cada seção e cada ficha abre em sua própria aba. O link não fecha o lugar onde você estava:
  a rolagem, a busca e as edições não salvas ficam. “Voltar” leva para onde você estava. Duas abas podem
  ficar lado a lado. O estúdio pergunta antes de fechar uma aba com edições não salvas.
- **Busca Ctrl+K.** NPCs, itens, skills, quests, configs, HTML, texturas, arquivos DAT e seções em um só
  campo, por nome ou id.
- **Ligações em todo lugar.** Do item para o NPC que o dropa; do NPC para o diálogo, a loja ou a
  skill dele; da skill para o item que a concede. O ícone abre em “Texturas” e a linha do cliente em
  “Dados (DAT)”.
- **Histórico e desfazer.** Toda alteração aparece em “Histórico” e se desfaz com um botão. Depois de
  salvar, surge uma notificação com o botão “Desfazer”.
- **“Aplicar no jogo”.** Recarrega os dados dentro do game server em execução, como o comando de GM
  `//reload`. Não é preciso o cliente do jogo nem permissão de GM. Funciona para:
  - HTML (um arquivo ou todos);
  - configs;
  - itens, NPCs, skills;
  - multisells e lojas;
  - teleportes;
  - árvores de skills, lista de classes;
  - sets de armadura.
- **Dicas.** Aponte para um link para ver uma ficha curta, para um botão ou campo para ver a explicação. A
  ajuda (F1) conta o que dá para fazer na seção; ali também se desligam as dicas. Nas telas vazias e depois de salvar, o estúdio diz o que fazer em seguida, por exemplo que
  ainda falta “Aplicar no jogo” ou que a nova skill não tem linha no cliente.
- **Três idiomas:** português do Brasil, inglês e russo. A lista fica na parte de baixo da janela, na
  barra de status. Tudo é traduzido: interface, mensagens e resultados das verificações. Depois da troca
  de idioma o estúdio reinicia sozinho. Os nomes de itens, NPCs e skills continuam como estão nos seus
  arquivos.
- **Tema escuro no estilo de Lineage II.**

## 2. Texturas

**Lê:** os pacotes de texturas do cliente (`*.utx` e outros), 548 pacotes, 45.277 texturas.

- Grade de miniaturas que não trava com milhares de texturas. A lista de pacotes é agrupada
  (SysTextures / Textures) e mostra quantas texturas há em cada um.
- Busca em um pacote ou em todos.
- Filtros por formato, tamanho e grupo.
- **Inspetor de textura:**
  - zoom 1–8×, fundo xadrez, escuro ou claro;
  - RGBA / RGB / só alfa;
  - escolha do nível de mip;
  - modo “como no jogo, 1:1”;
  - baixar em PNG, copiar o nome.
- **Substituir a textura pelo seu PNG:**
  - arraste o arquivo ou escolha-o;
  - antes de gravar aparece “antes / depois”;
  - DXT1, DXT3, DXT5 e RGBA8 são aceitos, o que cobre 98% das texturas do cliente;
  - se as proporções da imagem não baterem com as da textura, o estúdio recusa.
- **Grava:** o pacote de texturas no cliente. Não é possível com o `l2.exe` aberto.

## 3. Dados do cliente (DAT)

**Lê:** 52 arquivos criptografados `system\*.dat` do cliente High Five (itemname, weapongrp, armorgrp,
etcitemgrp, skillname, skillgrp, npcname, npcgrp, systemmsg, zonename e outros).

- Lista de arquivos por grupo.
- **Editor em tabela:** rápido até com 65 mil linhas (skillgrp). Ordenação e busca com consultas como:
  - `campo=valor`;
  - `campo:texto`;
  - `campo>N`.
- Edição na própria célula ou na ficha do registro.
- “Copiar linha”: um novo registro com base no selecionado.
- Prévia dos ícones com as texturas do cliente na própria tabela.
- **Gravação segura:**
  1. As alterações ficam em um rascunho.
  2. O estúdio monta o arquivo e o lê de volta na hora.
  3. Os registros não alterados são comparados com o original. Se algo divergir, o arquivo não é gravado.
  4. Se o jogo estiver aberto ou o arquivo tiver mudado no disco, nada é gravado.
- Testado nos 52 arquivos: 46 ficam idênticos ao original byte a byte. Em 5 o texto é o mesmo, mas parte das
  strings é codificada de outra forma; o cliente lê as duas.
- Um arquivo alterado por um addon ou um cliente de outra crônica? O estúdio encontra a estrutura sozinho,
  veja “Estudo do cliente”.
- **Grava:** o `.dat` escolhido do cliente.

## 4. Itens

**Lê:** `stats/items` do servidor (custom sobrepõe a base), itemname, weapongrp, armorgrp e etcitemgrp do
cliente, ícones. São 19.200 itens.

- Lista com ícones, filtros e busca.
- **Ficha do item:**
  - dados do cliente: nome, descrição, gráficos;
  - dados do servidor: tipo, slot, atributos, parâmetros;
  - **“Onde aparece”**: drop e spoil de NPCs, multisells, lojas, receitas, skills de itens. Cada linha leva à
    origem.
- **“Editar”:** nome, nome adicional e descrição no cliente, além de parâmetros e atributos no servidor. Só as
  linhas necessárias do XML mudam; comentários e recuos permanecem.
- **“Criar com base em…”:** um novo item em uma só operação. São criadas a cópia do XML, a linha do itemname e a
  linha de gráficos. Se algum passo falhar, tudo é revertido.
- **Grava:** `stats/items/...` (itens novos em `stats/items/custom/l2studio.xml`), `itemname-e.dat`,
  `*grp.dat`.
- **No jogo:** “No jogo” (= `//reload item`). As alterações do cliente aparecem depois de reiniciá-lo.

## 5. Sets de armadura

**Lê:** `stats/armorsets/*.xml`. A lógica segue o código do servidor: o set é encontrado pelo peitoral, e as
outras partes podem ter variantes equivalentes.

- Lista de todos os sets (o servidor tem 204), busca por nome, id de item ou arquivo, filtro “Com problemas”.
- **Verificações** das armadilhas que o servidor ignora em silêncio:
  - o set não tem peitoral, então nunca é ativado;
  - vários peitorais em um set (só o último conta);
  - **um peitoral em dois sets**: o segundo set substitui o primeiro em silêncio;
  - **armadura inteiriça e calça no mesmo set**: o set nunca se completa;
  - o item não existe, não é armadura ou está no slot errado;
  - a skill não existe ou o nível está acima do máximo;
  - bônus de escudo sem escudos;
  - o set não dá nada;
  - bônus de atributo grande demais.
- **Editor do set:**
  - partes por slot, com ícones;
  - três tipos de bônus: set completo, escudo, +6;
  - bônus de STR/DEX/CON/INT/WIT/MEN.

  Há uma proteção: se o arquivo tiver mudado nesse meio-tempo, a gravação é recusada.
- **Novo set** e **exclusão de set**.
- **Grava:** o arquivo do set (novos em `stats/armorsets/studio.xml`).
- **No jogo:** “Aplicar no jogo” → Sets de armadura (= `//reload sets`).

## 6. Receitas

**Lê:** o `Recipes.xml` do servidor, o esquema `xsd/Recipes.xsd`, os pergaminhos de receita entre os itens e o livro
de receitas do cliente, `Recipe-c.dat`. A lógica segue `RecipeData` e `RecipeManager` do servidor.

- Lista de todas as receitas (o servidor tem 1.000): busca por nome, resultado, id da receita, do pergaminho ou do
  ingrediente; filtros “Anão / Comuns” e “Com problemas”.
- **Verificações:**
  - pergaminho, ingrediente, resultado ou masterwork não existem;
  - o pergaminho não tem `handler="Recipes"`, então usá-lo não faz nada;
  - **um pergaminho para duas receitas**: o servidor decide ao acaso qual será aprendida;
  - id repetido (só o último funciona);
  - sem ingredientes, chance zero, `type` ou `statUse` inválidos;
  - nível acima do que Create Item / Create Common Item tem;
  - masterwork com `CraftMasterwork = False` no Player.ini;
  - **erros em relação ao esquema do servidor** (chance fora de 10/25/60/70/95/100, ordem errada das tags): o
    servidor registra no log, mas carrega a receita, por isso o estúdio mostra como aviso;
  - **o livro de receitas do cliente difere do servidor** ou não tem a receita;
  - **pergaminhos sem receita** (handler “Recipes”, mas sem receita).
- **Editor:** nome, tipo, nível (com o máximo da skill como dica), chance (valores do esquema como dica), MP/HP,
  pergaminho, ingredientes, resultado, masterwork (rarity e a chance final com `CraftMasterworkChanceRate`),
  altStatChange. Abaixo do formulário há o cálculo do que uma tentativa consome e entrega.
- **Nova receita** (id = o próximo livre) e **exclusão**.
- **Comparação com o cliente:** servidor e `Recipe-c.dat` lado a lado, com as diferenças destacadas. “Gravar no
  cliente” atualiza a linha do livro (ou adiciona uma) com backup e desfazer.
- **Grava:** `Recipes.xml`, só o bloco de uma receita, na ordem do esquema; `Recipe-c.dat`, pelo botão.
- **No jogo:** “Aplicar no jogo” → Receitas (= `//reload recipe`).

## 7. Classes

**Lê:** `stats/players/classList.xml`, os templates de classe `stats/players/templates`, as árvores de skills
`stats/players/skillTrees`, os itens iniciais `initialEquipment.xml` e as configurações do servidor que mudam o início
do personagem. A lógica segue `SkillTreeData` e a criação de personagem do servidor.

- **Árvore de profissões** (103 classes): a hierarquia é a que o servidor usa para herdar skills, o `parentClassId` da
  árvore de skills. Para isso o servidor não usa o pai do `classList.xml`; onde eles divergem (no Mobius HF: Bladedancer
  e Elemental Master) o estúdio mostra uma observação, não um erro.
- **Árvore completa de skills da classe**, como o servidor a monta: as árvores de toda a cadeia desde a classe inicial; a
  mesma skill no mesmo nível vinda de uma profissão posterior substitui a anterior (isso é indicado). Para cada skill:
  nível, level do personagem, SP, como obter (automática / em NPC / Forgotten Scroll), itens exigidos, skills
  pré-requisito, de onde ela vem.
- **Verificações:**
  - a skill ou o nível não existe no servidor;
  - **nível pulado** (existe o nv. 4, falta o nv. 3): o servidor só ensina um nível depois do anterior, então ele não
    pode ser aprendido;
  - skill sem forma de obter (nem autoGet, nem learnedByNpc, nem learnedByFS);
  - o item exigido para aprender não existe;
  - falta o template, a árvore própria ou o `parentClassId` na árvore da profissão;
  - a classe inicial **não tem pontos de início**: a criação do personagem falha;
  - itens iniciais: item inexistente (o servidor pula), “equipar” em item que não se equipa, dois itens no mesmo slot.
- **Configurações que sobrepõem o início:** `CustomStartingLocation`, facções, `StartingAdena / Level / SP` e raças
  proibidas aparecem acima da ficha.
- **Itens iniciais** da classe inicial: lista, quantidade, “equipar”, ordem; o bloco da classe é criado se não existia.
- **Pontos de início** da classe inicial: X / Y / Z, colar a saída do `/loc`.
- Os atributos base do template são somente leitura.
- **Grava:** `initialEquipment.xml` (só o bloco da classe) e o arquivo do template (só `<creationPoints>`). Protegido
  contra edição desatualizada: se o arquivo mudou depois de abrir a ficha, a gravação é recusada.
- **No jogo:** “Aplicar no jogo” → itens iniciais / templates de classe. Vale só para personagens novos.
- **Edição da árvore de skills da classe:** alterar ou remover uma linha própria (id, nível da skill, level do
  personagem 1–85, SP, forma de obter, itens exigidos, skills pré-requisito), adicionar uma nova. Uma linha herdada pode
  ser **sobreposta**: a cópia vai para a árvore desta classe e vale para ela e para as profissões seguintes; nada muda
  na classe pai. A nova linha entra na ordem do level do personagem. Dicas durante a digitação: nível pulado, nenhuma
  forma de obter.
  É recusado: linha repetida, nível acima do que a skill tem, skill ou item inexistente, excluir a última linha do bloco
  (o esquema do servidor exige pelo menos uma). Só essa linha `<skill>` é gravada; as outras tags dela (race,
  socialClass…) e atributos desconhecidos são mantidos.
- **No jogo** para as árvores: “Aplicar no jogo” → Árvores de skills. As skills já aprendidas pelos personagens não são
  retiradas.

## 8. Skills

**Lê:** `stats/skills` (custom sobrepõe), tabelas de valores por nível, rotas de encantamento, árvores de skills das
classes, skills de pets, skillname e skillgrp do cliente. São 8.144 skills.

- Lista com filtros: ativas, passivas, toggle, com problemas.
- **Ficha da skill:**
  - escolha do nível, incluindo os níveis de encantamento por rota;
  - valores do servidor nesse nível, com a tabela de origem;
  - efeitos, dados do cliente;
  - **quem aprende** (classe, nível da skill, level do personagem) e **quem usa** (itens, NPCs, pets).
- **Edição no servidor:**
  - **tabelas por nível** (`#power`, `#mpConsume` etc.) com gráfico “antes / depois”;
  - ferramenta **×, +, =** em um intervalo de níveis. Tabelas de inteiros continuam inteiras;
  - campos simples: alcance, tempo de cast, reuse etc.;
  - **mudança do número de níveis**, continuando o passo ou repetindo o último valor. O estúdio não salva se alguma tabela
    não alcançar o novo número de níveis;
  - se você aumentou o poder da skill e a tabela de encantamento ficou igual, o estúdio avisa.
- **Em massa:** a mesma operação de tabela em muitas skills de uma vez, por parte do nome ou lista de ids. Primeiro a
  prévia, depois a gravação. Exemplo: “×1.1 `#power` em todas as Slash” encontrou 15 skills.
- **Criar skill com base em outra:** cópia com id livre e novo nome em `stats/skills/custom/studio-skills.xml`.
- **Grava:** o XML da skill.
- **No jogo:** “Aplicar no jogo” → Skills (= `//reload skill`).

## 9. NPC

**Lê:** `stats/npcs` (custom sobrepõe), `spawns/`, npcname e npcgrp do cliente. São 10.486 NPCs.

- Lista com filtros: monstros, bosses, NPCs, com problemas.
- **Ficha do NPC:**
  - atributos, AI, skills;
  - drop e spoil com as chances finais;
  - minions, pontos de spawn, modelo do cliente;
  - diálogos (páginas HTML do NPC).
- **“Editar”:** qualquer parâmetro, o drop (grupos, chances, spoil) e a lista de skills. A chance não passa de 100, o mínimo
  não passa do máximo, e o grupo mostra a soma das chances.
- **“Simulador”:** mata o mob 10.000 vezes pela fórmula do servidor (seção “Laboratório”).
- **“Cópia”: um novo NPC com base em outro:**
  - a cópia usa o modelo do NPC original (`displayId`) e mostra o nome e o título do servidor. **Não é preciso alterar o
    cliente**;
  - com as caixas de seleção são copiados os diálogos (`html/.../<id>*.htm`), o novo NPC ganha acesso às mesmas lojas e
    multisells, e a tabela de teleportes é copiada;
  - o estúdio avisa sobre scripts ligados ao id do original, porque a cópia não recebe esse comportamento;
  - antes de criar é mostrado o plano: quais arquivos serão criados ou alterados.
- **Grava:** XML do NPC (novos em `stats/npcs/custom/studio-npcs.xml`), HTML, lojas, teleportes.
- **No jogo:** “No jogo” (= `//reload npc`). NPCs já presentes no mundo são atualizados depois do respawn.

## 10. Mapa do mundo

**Lê:** os mapas de altura das regiões do cliente (`Textures/T_XX_YY`, textura `Height`), `spawns/`, `teleporters/` e
`zones/` do servidor, e as tabelas do banco `raidboss_spawnlist` e `grandboss_data`.

- **O fundo é o relevo do mundo**, montado com os mapas de altura do cliente (203 regiões). Cada região XX_YY corresponde
  exatamente às coordenadas do servidor, por isso os pontos caem no lugar certo sem ajuste manual. O mar aberto é azul.
- **Camadas:** monstros e NPCs (pontos de spawn), territórios de spawn (com a lista de NPCs e quantidades), territórios
  proibidos, raids e épicos do banco (com nomes), teleportes (com rótulos ao aproximar), listas de spawn desativadas
  (`enabled="false"`), zonas de `zones/` com escolha do tipo (2.860 zonas; as de água são preenchidas de azul, as grandes têm
  contorno tracejado: nelas a água é tudo abaixo de `maxZ`).
- **Busca de NPC** por nome ou id: mostra todos os pontos, territórios e a posição no banco; “Mostrar todos” aproxima o mapa
  deles.
- Um clique em um ponto, território, teleporte ou boss mostra os detalhes à direita: coordenadas (copiar / aproximar),
  respawn, arquivo, botão “Ficha do NPC”. Embaixo ficam as coordenadas e a região sob o cursor.
- **Observações sobre spawns:** território citado por um bloco, mas ausente em `spawns/`; NPC sem coordenadas e sem
  território (não vai aparecer); NPC de um spawn que não existe no servidor.
- **Edição de spawns** (botão “Editar spawns”):
  - o ponto pode ser arrastado com o mouse, digitado em x/y/z ou apagado. O estúdio dá uma dica sobre o Z: monstros são
    corrigidos pelo servidor com a geodata (se o erro for de até 300), os outros NPCs ficam exatamente nesse Z;
  - no território dá para arrastar vértices, adicionar um (círculo amarelo no lado) ou apagar (botão direito no vértice).
    São necessários no mínimo 3 vértices; `minZ`/`maxZ` não mudam;
  - “Novo ponto”: id do NPC, clique no mapa; o Z vem do ponto mais próximo (confira no jogo com `/loc`). É gravado em
    `spawns/l2studio/studio.xml`, bloco `<spawn name="l2studio">`;
  - se o arquivo mudou depois de carregar o mapa, a edição é recusada e é pedido que você atualize o mapa;
  - o backup e o desfazer ficam no Histórico.
- **Grava:** somente `data/spawns/`.
- **No jogo:** os spawns são lidos na inicialização do game server, então é preciso reiniciar. As zonas só são mostradas no
  mapa; a edição é em “Zonas”.

## 11. Spawns

Tabela com todos os registros `<npc>` de `data/spawns`.

- **Busca e filtros:** id do NPC, nome, zona/bloco, arquivo; região (pasta em `spawns`); tipo: áreas (mobs em território ou
  zona), pontos (coordenadas próprias), arquivos desativados.
- **Edição na célula:** quantidade, respawn (segundos), variação, perseguição. Enter grava, Esc cancela. Variação ou perseguição
  vazia remove o atributo.
- **Em massa** (para todos os encontrados): respawn ×, quantidade ×, respawn =, quantidade =. Primeiro a prévia: quantos
  registros e arquivos mudam, quantos são ignorados (o registro não tem `respawnDelay` próprio), exemplos “antes → depois”.
- **Adicionar NPC** a um bloco existente com território, **excluir** um registro, **desativar** ou ativar um arquivo inteiro
  (`<list enabled>`, só em builds anteriores a 12/12/2026: o servidor novo não lê esse atributo).
- Os dois formatos de arquivo: o antigo (`respawnDelay`) e o novo (`respawnTime="45sec"`). A tabela sempre mostra segundos; a
  unidade do arquivo é mantida.
- Só a tag necessária é editada: comentários, ordem, recuos e quebras de linha do resto do arquivo são mantidos. A tabela
  desatualizada é detectada: se o arquivo mudou depois do carregamento, a edição é recusada.
- Tudo passa pelo Histórico (um backup por arquivo, desfazer). O servidor lê os spawns na inicialização, então reinicie o game
  server depois das alterações.
- Os pontos e as formas dos territórios são movidos no “Mapa do mundo”.

## 12. Raid bosses

Os NPCs do tipo RaidBoss do servidor e os locais onde ficam. Nas builds a partir de 12/12/2026 são os arquivos de `data/spawns`
(registros com `dbSave="true"`); nas mais antigas, a tabela `raidboss_spawnlist` do banco. O estúdio detecta qual é o seu caso. Para os bosses épicos veja “Laboratório →
Épicos e bosses”.

- Para cada boss: quantidade, x/y/z, respawn e variação (segundos e horas), estado. Edição na célula (Enter grava).
- **Respawn para todos:** × um número (0.5 é duas vezes mais rápido) ou “=” um valor, com prévia “antes → depois”.
- **Spawn:** adicionar para um boss sem linha (coordenadas do `/loc` ou do mapa), excluir. Bosses que têm linha na tabela mas não
  são do tipo RaidBoss aparecem na lista e não se perdem.
- **Zerar timers:** todos os bosses estão vivos na inicialização. Só com o game server parado.
- **Builds novas:** as alterações passam pelo Histórico e podem ser desfeitas. O banco só é necessário para os timers e o HP (tabela
  `npc_respawns`).
- **Builds antigas:** o MariaDB precisa estar rodando. Antes de gravar é feita uma cópia do banco (como em “Banco de dados”).
- O servidor lê os bosses na inicialização; reinicie-o depois das alterações.

## 13. Zonas

**Lê:** `data/zones/*.xml`, cerca de 3.000 zonas: paz, PvP, água, dano, efeitos, cidades, respawns, pesca, restrições e sieges.

- **Busca e filtros:** nome, id, arquivo, tipo de zona, arquivos desativados.
- **Ficha da zona:** altura (`minZ` / `maxZ`), raio do cilindro, parâmetros (`<stat>`: dano por segundo, período, chance,
  restrições etc.), vértices. Um parâmetro pode ser alterado, adicionado ou removido.
- Os **vértices** são digitados em linhas “X, Y”; o estúdio confere a quantidade para a forma: Cuboid exatamente 2, NPoly 3 ou mais,
  Cylinder 1 e um raio. É prático pegar as coordenadas no “Mapa do mundo”.
- **Em massa** para todas as encontradas: parâmetro ×, parâmetro =, altura =. Primeiro a prévia “antes → depois”. Exemplo: dano em
  todas as DamageZone × 0.5.
- **Nova zona** (tipo entre os existentes no servidor), **exclusão**, desativação de um arquivo inteiro.
- O nome, o tipo e a forma de uma zona existente não mudam: os scripts dependem deles.
- **Grava:** `data/zones/`, só as tags afetadas. **No jogo:** depois de reiniciar o game server.

## 14. Quests

**Lê:** os scripts em `data/scripts/quests`.

Uma quest no L2J é um script Java, por isso o estúdio não altera a lógica (quem diz o quê e em que ordem). Ele edita os
**números**:

- valores com nome: level mínimo, quantos itens entregar, chance, limites;
- recompensas no código: adena, experiência, SP, quantidade de itens, com o nome e o ícone do item;
- as demais constantes (ids de NPCs, mobs e itens) são somente leitura.

Só os dígitos mudam; o resto do script fica como estava. Se o arquivo mudou nesse meio-tempo, a edição é recusada. As rates do
`Rates.ini` são aplicadas sobre esses números. Os nomes e as descrições das quests que o jogador vê ficam em `questname-e` (seção
“Dados (DAT)”). **No jogo:** depois de reiniciar o game server; os scripts são compilados na inicialização.

As referências de todas as quests (NPCs, itens, páginas) são verificadas em “Laboratório → Quests”.

## 15. HTML (diálogos)

**Lê:** `data/html`, 4.073 arquivos.

- Editor que destaca os erros enquanto você digita.
- **Prévia com as texturas reais do cliente:** botões, ícones, Community Board. Cores e fontes são aproximadas.
- Navegação pelos links Chat, Link, multisell e Buy na própria prévia.
- Verificação de todos os arquivos:
  - página maior que o limite do cliente (17.200);
  - link para uma página inexistente;
  - textura não encontrada;
  - tags não fechadas etc.
- A gravação não sobrescreve alterações de terceiros; as quebras de linha ficam como estavam.
- **No jogo:** “Aplicar no jogo” para o arquivo atual.

## 16. Alt+B: construtor do Community Board

Monta o menu e a página inicial do Community Board com blocos, sem escrever HTML.

- **Menu à esquerda:** itens com ícone, texto e ação; ordem pelas setas.
- **Botões rápidos** abaixo do menu: até três por linha.
- **Página:** título, blocos de rates, cartões com ícone e botão, dica, rodapé. Cores da paleta ou por código.
- **Ícones** são encontrados pelo nome do item ou da skill. **Ações** vêm de uma lista pronta (páginas, cura, buffs, auto farm) ou
  são o seu próprio comando `bypass …`.
- **“Do Rates.ini”** preenche os blocos com as rates do seu servidor. Eles não se atualizam sozinhos: depois de mudar as rates, clique
  de novo.
- **Prévia** com as texturas do cliente e avisos: a página não cabe na janela, o texto é maior que o botão, letras não latinas.
- Se o servidor tiver outro design, o estúdio avisa: a gravação substitui as duas páginas por inteiro. As anteriores voltam pelo
  Histórico.
- **Grava:** `CommunityBoard/Custom/navigation.html` e `home.html`. As páginas de loja, teleporte e buffer são editadas em “HTML”.
- Exige `CustomCommunityBoard = True` em `Custom/CommunityBoard.ini`; cura, buffs e teleportes são ativados no mesmo arquivo. Os
  botões de auto farm funcionam com `EnableAutoPlay = True` em `Custom/AutoPlay.ini`.
- **No jogo:** “Aplicar no jogo” → HTML ou `//reload html`.

## 17. Lojas

**Lê:** `multisell/**` e `buylists/**`, 1.133 arquivos.

- Busca pelo número do arquivo, por item (`item:57`: onde o item é usado) e por NPC (`npc:30001`).
- **Edição:**
  - quais NPCs abrem a loja;
  - flags de impostos e de manter o encantamento;
  - linhas de troca (o que entregar, o que receber);
  - linhas da loja (preço, estoque, reposição).

  Os nomes de itens e NPCs são gravados como comentários.
- **No jogo:** “Aplicar no jogo” → Multisells / Lojas.

## 18. Verificação de integridade

Relatório geral com as abas “Itens”, “NPC”, “Skills” e “HTML”. Cada ocorrência leva à ficha do objeto.

O que é procurado:
- itens e skills sem nome, gráficos ou ícone no cliente;
- multisells, lojas e drops que citam itens inexistentes;
- referências a skills e níveis inexistentes;
- níveis de skill que o cliente não tem;
- ids duplicados;
- links mortos em diálogos.

Exemplo: 18 itens citam um nível de skill que não existe e por isso não funcionam.

## 19. Laboratório: simuladores e dossiês

Os cálculos seguem as fórmulas do código-fonte do L2J Mobius.

| Aba | O que faz |
|---|---|
| **Prontidão** | Semáforo “dá para abrir o servidor?” em 11 áreas: cópias do banco, logs do game, NPCs, itens, skills, HTML, clicador, quests, épicos, sieges, craft. Uma área que não pôde ser verificada aparece como “ignorado” e nunca fica verde |
| **Drop do mob** | “Matar N vezes” com as rates do Rates.ini (inclusive por id de item), diferença de level, raids, champions, premium. Tabela: o que caiu, quanto, chance por kill. Compara uma edição de drop ainda não salva com o arquivo |
| **Onde farmar** | Para um item: todos os mobs com drop e spoil dele, a chance real com as suas rates, o número de spawns no mundo. **Calculadora de farm:** quantos mobs matar para conseguir a quantidade desejada com probabilidade de 50 / 90 / 99% e quanto tempo leva na sua velocidade de kill |
| **Upar** | O melhor mob para cada level 1→85, kills e tempo por level, adena por kill. Exemplo: em x55 o caminho 1→85 dá cerca de 860 kills |
| **Encantamento** | A chance de chegar a +N, a média exata de pergaminhos e itens quebrados, percentis 50/90/99; pergaminhos normais, abençoados e de cristal. Exemplo: arma +16 leva cerca de 1.315 pergaminhos |
| **Craft** | 1.000 receitas: custo, disponibilidade do pergaminho e dos ingredientes, arbitragem com NPC (sai mais barato craftar do que o NPC paga). Exemplo: foram encontradas 48 receitas com arbitragem |
| **Calendário** | 7/30/60 dias: sieges, respawns de épicos e raids, olimpíada, resets, sieges que coincidem com a olimpíada |
| **Jogador clicador** | Percorre os diálogos de todos os NPCs pelas regras do servidor: páginas vazias, botões mortos, lojas vazias, teleportes para lugar nenhum. Na build padrão encontra 3 problemas |
| **Quests** | Dossiê de 509 scripts de quests: NPCs iniciais, mobs, itens e páginas são comparados com os dados do servidor; quests desativadas |
| **Drop em massa** | Alterar o drop de muitos mobs de uma vez (por item, level, tipo, nome): ×K na chance, definir a chance, adicionar ou remover item, definir a quantidade. Prévia → gravação, até 1.000 NPCs por vez |
| **Sandbox** | Cópia completa do servidor e do banco em outras portas, rodando ao lado do servidor real sem risco para ele. Pode ser recriado com um botão |
| **Épicos e bosses** | Dossiê do boss: parâmetros, respawn (fórmula do script), condições de entrada do script, instâncias, portas, calculadora do tempo de kill, drop. Verificação das referências do script |
| **Castelos e sieges** | Os 9 castelos: agenda comparada com o banco, torres dentro do campo de batalha, zonas de armadilha, portas, NPCs do castelo, imposto, mercenários, inscrições, calendário de sieges para 5 semanas |

Exemplos do que foi encontrado na build padrão:
- Aden não tem as zonas de armadilha citadas no Siege.ini;
- Frintezza não tem linha de status no banco;
- Baylor não tem 4 portas usadas pelo script.

## 20. Configurações do servidor

**Lê:** todos os `config/**/*.ini` do game e do login, 70 arquivos. O `Database.ini` fica oculto porque contém senhas.

- Descrição de cada parâmetro a partir dos comentários do arquivo.
- **Marca das diferenças em relação ao padrão da build**, com botão para voltar ao padrão.
- Só os valores das chaves existentes mudam; o resto do arquivo fica como estava.
- **No jogo:** “Aplicar no jogo” (= `//reload config`).

## 21. Servidor

- Iniciar, parar e reiniciar **MariaDB, LoginServer e GameServer** sem janelas de console. “Iniciar tudo” e “Parar tudo” usam a ordem
  certa.
- **Parada normal que salva os personagens**, como no desligamento comum do servidor. “Forçar” é um botão à parte.
- Proteção contra ordem errada: não dá para parar o banco com o game server rodando nem iniciar o game server sem o banco e o login.
- Também enxerga servidores iniciados pelos seus próprios `.bat`.
- Logs com filtro e atualização automática.
- **“Problemas no log”:** WARNING e SEVERE agrupados, com a pilha de erros e um link para o arquivo certo no estúdio.
- Painel “Aplicar no jogo” para todos os tipos de dados.

## 22. Banco de dados

- 116 tabelas: visualização, busca em todas as colunas, páginas.
- **Console SQL:**
  - leitura: até 1.000 linhas;
  - gravação (UPDATE / INSERT / DELETE): só no modo de gravação, com confirmação e cópia automática do banco se não houver uma recente.
    Mudar a estrutura e executar várias consultas de uma vez é proibido.
- **Personagens:** lista, conceder e retirar GM (só de personagem que não está no jogo).
- **Cópias:** criar um `.sql`, restaurar de uma cópia. A restauração só é possível com o servidor parado, e antes dela o próprio estúdio
  faz uma cópia “antes da restauração”.
- **Cópias automáticas:** a cada N horas (1–168), manter as últimas K (1–200). A cópia é pulada se houver pouco espaço em disco. Funcionam
  enquanto o estúdio está aberto.
- Registro das ações no banco.

## 23. Pacotes

Um pacote é um arquivo `.l2pack` com as suas alterações, que pode ser aplicado em outro servidor.

- **Montar.** A lista traz as alterações do histórico: elementos de itens, NPCs e skills por id (`game/data/stats`), arquivos de texto de
  `game/data` (HTML, spawns etc.), registros de `.dat` (itemname-e, weapongrp, armorgrp, etcitemgrp, recipe-c, npcname-e, npcgrp,
  skillname-e, skillgrp, pela chave do registro), texturas do cliente. Os outros `.dat` aparecem como ainda não possíveis. Marque o que
  precisa, informe título, autor e descrição, e o arquivo é baixado.
- **Aplicar.** Escolha ou arraste um `.l2pack`: o estúdio compara cada alteração com os seus arquivos, mostra a situação (pode ser aplicada,
  nova, já existe, conflito, proibida, você não tem) e avisa se a crônica do pacote for diferente da sua. Nada muda até você clicar no botão
  de aplicar. Conflitos só são gravados com a caixa “sobrescrever”. O resultado fica no histórico e se desfaz como qualquer alteração.
- **Proteção contra pacotes de terceiros.** Só são gravados arquivos de texto em `game/data` (xml, htm, html, txt), sem a pasta `scripts`;
  caminhos com `..`, caminhos absolutos, outros tipos de arquivo e checksums errados são bloqueados; as texturas precisam existir no seu
  cliente. Se você não conhece o autor do pacote, não aplique.

## 24. Projetos

O estúdio não fica preso a um servidor e um cliente. Um **projeto** é o par “servidor + cliente” com suas próprias configurações, histórico,
backups, cópias do banco e cache. O seletor de projetos fica no alto do painel lateral.
- **Adicionar projeto:** o estúdio procura servidores e clientes nos discos, diz o que são (build, crônica, “Testado” / “Não testado”,
  `l2.exe`) e quais já são usados por outros projetos. Marque o par ou escolha as pastas manualmente. Uma pasta que não é servidor nem
  cliente, ou que está dentro do estúdio, é recusada com o motivo.
- **A troca** reinicia o serviço do estúdio e a janela se recarrega sozinha. Rascunhos não salvos (por exemplo, DAT) se perdem.
- **Renomear, tirar da lista.** Tirar um projeto não apaga os arquivos dele (histórico, backups e cópias do banco ficam no disco).
- “Desfazer” em um projeto não afeta os arquivos de outro: históricos e backups são separados.
- Um projeto novo herda os caminhos do computador (MariaDB, motor DAT), mas tem o próprio sandbox.

## 25. Histórico e Configurações

- **Histórico:** todas as alterações de arquivos (o quê, quando, qual arquivo). Cada entrada tem o botão “Desfazer”. Desfazer a criação de um
  arquivo apaga o arquivo.
- **Configurações:** todos os caminhos deste PC (servidor, cliente, MariaDB e o `my.ini` dele, motor DAT, sandbox, arquivo com a senha do root,
  código-fonte da build, Java do servidor) com verificação de cada campo. “Encontrar automaticamente”, escolha da pasta ou do arquivo com o mouse,
  opções encontradas para um campo. A configuração inicial abre sozinha se os caminhos não forem encontrados.
- **O que foi reconhecido:** a build do servidor (pelo `GameServer.jar` e pelos protocolos), o cliente, as portas do banco, do login e do game
  lidas das configs do servidor. Uma build não testada aparece como “Não testado”.

## 26. Assistente de IA

Responde a perguntas sobre o seu servidor em palavras comuns. Funciona no seu PC pelo programa Ollama, sem internet.

- **O que ele faz:** encontra um item, NPC ou skill e mostra os atributos; diz de onde um item dropa; encontra uma configuração do
  servidor; consulta os arquivos do servidor e os erros do log; explica como fazer algo no estúdio.
- **Alterações** são apenas sugeridas: uma configuração, o respawn dos mobs ou raid bosses, um texto em XML e HTML. O cartão mostra
  “antes → depois”; quem grava é o botão “Aplicar”. A alteração vai para o Histórico, com desfazer.
- **Conferir a resposta:** acima dela aparece o que o assistente consultou. Clique na linha para ver os dados exatos. Os links para as
  fichas ficam abaixo da resposta.
- Os nomes no servidor são em inglês, então “Wolf” funciona melhor.
- **Descarregar da memória** libera a memória e a placa de vídeo antes de jogar.
- Os arquivos com senhas (`Database.ini`, `hexid`) e tudo fora da pasta do servidor ficam fechados para o assistente.

**Preparação (uma vez, com internet).** Quando falta o Ollama ou um modelo, a própria seção mostra três
passos: baixar o Ollama, iniciá-lo, baixar um modelo. Ela também diz qual modelo serve para o seu PC. Depois,
o botão “Modelos” abre esta página. Testado com `llama3.1:8b`; outro modelo com suporte a tools também serve. O
estúdio não mostra os modelos em nuvem do Ollama.

## 27. Estudo do cliente

O estúdio decifra os `.dat` que não têm descrição pronta: de addons, mods e clientes de outras crônicas.

- **Começa sozinho** quando você indica a pasta do cliente. Um cliente com 52 arquivos leva alguns segundos.
- **Como funciona.** O estúdio compara o arquivo com as estruturas de todas as crônicas, encontra uma parecida e
  descobre as mudanças: campos a mais, novos e movidos. A estrutura só é aceita se o arquivo for lido até o último
  byte e remontado sem perdas.
- **Confiança.** As estruturas confiáveis funcionam na hora. As duvidosas esperam por você: o estúdio mostra as linhas
  da tabela, e você aceita ou recusa. Os campos podem ser renomeados.
- **Ao vivo.** O estúdio observa a pasta do cliente. Coloque um arquivo novo e em alguns segundos já dá para abrir e
  editar.
- **O que mudou.** Quais registros um addon adicionou, removeu e alterou, com os nomes de itens, NPCs e skills.
- Arquivos protegidos com a chave de outra pessoa não são abertos à força; aparecem como “protegido”.
- **Grava:** nada no cliente. As estruturas ficam em `data\structures\`.

## 28. Atualizações Mobius

**Atualizar meu servidor.** O estúdio pega as novas correções do repositório aberto do L2J Mobius e as leva para o seu
servidor sem perder as suas edições.

1. “Verificar atualizações”: o que a equipe fez depois da sua versão.
2. “Preparar a atualização”: o estúdio baixa o código-fonte, compara três versões (a antiga, a nova e a sua), compila
   os novos jars e mostra o plano. Nada é gravado no servidor ainda.
3. Arquivos editados por você e pela equipe são mesclados linha a linha. Os conflitos aparecem lado a lado; por padrão
   fica a sua versão.
4. “Atualizar o servidor”: o servidor precisa estar parado. Os arquivos antigos ficam em um só arquivo zip, e
   “Desfazer a atualização” traz tudo de volta.

- **Seu próprio núcleo Java.** Se os seus jars têm código próprio, o estúdio avisa. Indique a pasta do código-fonte, e
  ele mescla o seu código com o novo e compila um jar comum.
- **Banco de dados.** O estúdio mostra quais tabelas mudaram, mas não mexe no banco.
- **Baixar uma build limpa.** Um servidor de qualquer das 42 crônicas em uma pasta nova. Não precisa de JDK nem de Ant.
- O GitLab limita o número de requisições por endereço. Quando o limite acaba, o estúdio informa a hora de tentar de
  novo.
