# L2 Studio: início rápido

Tarefas comuns passo a passo. A mesma regra vale para todas: **salvar → “Aplicar no jogo” →
conferir no jogo**. Se algo der errado: “Histórico” → “Desfazer”.

---

## 1. Verificar o servidor antes da abertura

1. **Laboratório → Prontidão.**
2. Espere de 10 a 20 s até o semáforo ser preenchido.
3. Abra as seções em vermelho: cada linha diz o que está errado e onde corrigir. Os links levam à
   ficha certa.
4. Se uma seção estiver como “ignorado”, a verificação não pôde ser feita, por exemplo porque o banco não
   está rodando. Resolva a causa e verifique de novo.

## 2. Alterar um item (nome, atributos, preço)

1. **Itens** → encontre o item pelo nome ou id.
2. **“Editar”** → altere os campos → “Salvar”.
3. Clique em **“No jogo”** na ficha. A parte do servidor é aplicada na hora.
4. As alterações do cliente (nome, descrição) são vistas pelos jogadores que receberem o `itemname-e.dat`
   alterado. O seu cliente mostra depois de reiniciar.

## 3. Criar um item novo a partir de outro

1. Abra um item parecido → **“Criar com base em…”**.
2. O estúdio sugere um id livre. Informe o nome → “Criar”.
3. O novo item aparece na hora no servidor e no cliente (nome e gráficos são copiados).

## 4. Aumentar a chance de drop de um grupo de mobs

1. **Laboratório → Drop em massa.**
2. “Quem alterar”: por exemplo “dropa o item #1458”, level 40–60, tipo Monster, “só os presentes no mundo”.
3. “O que fazer”: “× chance”, multiplicador 2.
4. **“Prévia”** mostra “antes → depois” para cada mob. Se a chance já estiver no limite (100% ou o limite do
   grupo), a linha é marcada.
5. **“Gravar”** → “Aplicar no jogo” → NPC.
6. Confira o resultado: **Laboratório → Drop do mob** ou o botão “Simulador” na ficha do mob.

## 5. Enfraquecer ou fortalecer uma skill

1. **Skills** → abra a skill → bloco **“Edição no servidor”**.
2. Escolha a tabela (por exemplo `#power`), a operação “×”, o valor `1.1`, níveis de e até → **“Aplicar à
   tabela”**. No gráfico aparecem o “antes” em cinza e o “depois” em dourado.
3. “Salvar” → “Aplicar no jogo” → Skills.
4. Para fazer o mesmo em muitas skills, informe no bloco em massa parte do nome ou a lista de ids → “Prévia” →
   “Gravar”.

## 6. Criar um novo NPC vendedor

1. **NPC** → abra um vendedor adequado → **“Cópia”**.
2. Informe o nome e o título. Deixe marcado “copiar diálogos” e “permitir nas mesmas lojas”.
3. **“Plano”** mostra quais arquivos serão criados e alterados → **“Criar”**.
4. “Aplicar no jogo” → NPC, depois coloque o NPC no mundo: no **Mapa do mundo** (veja o item 7) ou no jogo com
   `//spawn <id>`.

## 7. Colocar ou mover um NPC no mapa

1. **Mapa do mundo** → encontre o NPC pelo nome ou id → **“Editar spawns”**.
2. Clique em um ponto e arraste (ou digite x/y/z). Confira o Z no jogo com `/loc`: monstros são corrigidos pelo
   servidor com a geodata; os outros NPCs ficam exatamente nesse Z.
3. Novo ponto: **“Novo ponto”** → id do NPC → clique no mapa. O território é editado pelos vértices: arraste; o
   círculo amarelo no lado adiciona um; o botão direito apaga.
4. “Salvar”. Os spawns são lidos na inicialização: **reinicie o game server**. O desfazer fica no Histórico.

## 8. Editar o diálogo de um NPC

1. **HTML** → encontre o arquivo (ou na ficha do NPC → “Diálogos”).
2. Edite o texto. À direita há uma prévia com as texturas do cliente; os erros são destacados na hora.
3. “Salvar” → “Aplicar no jogo”.

## 9. Alterar rates e configurações do servidor

1. **Config. do servidor** → um arquivo (por exemplo `Rates.ini`).
2. Os parâmetros diferentes do padrão da build ficam marcados. A descrição de cada um vem dos comentários do
   arquivo.
3. “Salvar” → “Aplicar no jogo”. Alguns parâmetros só valem depois de reiniciar o game server.

## 10. Montar o seu próprio menu Alt+B

1. Confira se em “Config. do servidor” → `Custom/CommunityBoard.ini` está `CustomCommunityBoard = True`.
2. **Alt+B** → altere o título, os itens do menu e os cartões. O resultado aparece na hora à direita.
3. “Do Rates.ini” preenche as suas rates.
4. **“Gravar no servidor”** → “Aplicar no jogo” → HTML.

## 11. Alterar o respawn de mobs ou raid bosses

1. **Spawns** → filtro (por exemplo, região) → “Em massa”: “Respawn ×”, `0.5`.
2. **“Ver o que vai mudar”** → aplique.
3. Com os raid bosses é igual, na seção **Raid bosses** (o banco precisa estar rodando).
4. Reinicie o game server.

## 12. Alterar uma zona ou a recompensa de uma quest

1. **Zonas** → encontre a zona → altere a altura, os parâmetros ou os vértices.
2. **Quests** → encontre a quest → altere o level, a quantidade ou a recompensa; Enter grava.
3. Reinicie o game server.

## 13. Saber quanto farmar de um item

1. **Laboratório → Onde farmar** → escolha o item.
2. Informe de quantos você precisa e quantos mobs mata por minuto.
3. A tabela mostra o número de kills para 50 / 90 / 99% e o tempo para cada mob.

## 14. Fazer uma cópia do banco e restaurar

1. **Banco de dados → Cópias → “Fazer cópia”.**
2. Para restaurar: pare o game e o login (“Servidor”), escolha a cópia → “Restaurar”. Antes disso o próprio estúdio
   faz uma cópia “antes da restauração”.
3. As cópias automáticas são ativadas no mesmo lugar: a cada N horas, manter as últimas K.

---

## Atalhos de teclado

| Teclas | Ação |
|---|---|
| **Ctrl+K** | Encontrar qualquer coisa: NPC, item, skill, quest, arquivo, seção |
| **Alt+←, Alt+→** | Voltar e avançar |
| **Ctrl+Tab** | Aba anterior |
| **Ctrl+1…9** | Aba pelo número |
| **Ctrl+W, Ctrl+Shift+T** | Fechar a aba, reabrir a fechada |
| **Ctrl+\** | Duas abas lado a lado |
| **Ctrl+B** | Recolher a lista à esquerda |
| **Ctrl+S** | Salvar o que está aberto |
| **F1** | Ajuda da seção |
| **Clique em um link com Ctrl ou Alt** | Abrir em segundo plano ou lado a lado |

## Bom saber

- Enquanto o jogo (`l2.exe`) está aberto, os arquivos do cliente não podem ser alterados: feche o cliente.
- “Aplicar no jogo” vale para a maioria das alterações do servidor. Spawns, raid bosses, zonas e quests exigem
  reiniciar o game server.
- Se não tiver certeza de uma alteração, teste no **sandbox** (Laboratório → Sandbox). É uma cópia do servidor e do
  banco que não afeta o mundo real.
