# L2 Studio: o que foi testado e limitações

Leia antes de trabalhar com um servidor real.

## 1. Instalação e ambiente

- Somente Windows 10/11 x64. O instalador foi testado no Windows 11.
- Somente builds L2J Mobius; L2OFF não é suportado.
- A busca automática olha lugares típicos e alguns níveis a partir da raiz do disco. O que está mais fundo é
  escolhido com o botão da pasta.
- Depois de trocar a pasta do servidor, reinicie o estúdio.
- O estúdio não se atualiza sozinho: execute o `Install.bat` da nova versão na mesma pasta; os dados são mantidos.
- O estúdio é feito para um usuário em um PC.
- As traduções para inglês e português não foram revisadas por falantes nativos. Se alguma frase soar estranha,
  avise e nós corrigimos.

## 2. O que foi testado

| Crônica | Servidor | Cliente |
|---|---|---|
| **High Five** | testado, também no jogo | testado, também no jogo |
| **Interlude** | leitura, edição e desfazer testados; um servidor compilado pelo estúdio inicia | testado com tabelas no formato do Interlude, não com um cliente original; não testado no jogo |
| as outras 40 builds L2J Mobius | reconhecidas, não testadas | o estúdio estuda os arquivos sozinho, não testado |

- **O estudo do cliente** foi testado em um cliente High Five e em arquivos alterados feitos para o teste. Addons prontos
  de outros autores não foram testados.
- **As atualizações do Mobius** foram testadas em um servidor Interlude: trazer a nova versão, manter as edições, código
  próprio no jar, desfazer. Verifique você mesmo como o servidor atualizado funciona com o seu banco.

Faça uma cópia do servidor real antes da primeira edição.

## 3. O que o estúdio não faz

| Não há | Comentário |
|---|---|
| Lógica de quests | Só os números são editados. O “Laboratório” verifica as referências das quests (NPCs, itens, páginas) |
| Pontos de respawn e raças nas zonas | A ficha da zona mostra quantos são; edite no arquivo, à mão |
| Parâmetro repetido da zona | Se um parâmetro aparece várias vezes (por exemplo `affectedRace`), edite no arquivo |
| Outras páginas do Alt+B no construtor | Loja, teleporte e buffer ficam em “HTML” |
| Linhas do cliente para uma nova skill | O estúdio avisa; as linhas são adicionadas em “Dados (DAT)” |
| Nova classe de personagem | A lista de classes é fixa no código do servidor |
| Modelos e animações de NPCs | Não há prévia |
| Número de levels da skill nas builds a partir de 12/12/2026 | Os valores por level são editáveis; o número de levels, só no arquivo, à mão |
| `RideData.dat` | Não há descrição pronta. O estúdio propõe a própria estrutura; aceite-a em “Estudo do cliente” |
| Curva de experiência (`experience.xml`) | Editada à mão |

## 4. Precisão

- **Prévia de HTML e Alt+B:** fontes e cores são aproximadas; o layout, os links e as texturas são reais.
- **Os simuladores** seguem as fórmulas do servidor High Five, mas calculam pelos arquivos. Onde a crônica tem outro código de drop, o estúdio avisa que o resultado é aproximado. Scripts e mods que mudam drop ou
  experiência em tempo real não são considerados.
- **A calculadora de farm** usa a quantidade média por drop quando você precisa de vários itens, então é uma estimativa.
- **Quests e jogador clicador:** links que o script monta dinamicamente não podem ser verificados; eles aparecem como
  informação.
- **Mapa:** lagos e água costeira aparecem como relevo; dungeons são desenhadas sobre a superfície; NPCs colocados por
  scripts não aparecem. A altura de um ponto novo vem do mais próximo: confira no jogo.

- **Assistente de IA:** um modelo de 8 bilhões de parâmetros erra: pode traduzir mal um nome, trocar linhas ou dar um conselho impreciso.
  Confira os dados nas linhas acima da resposta e as alterações no cartão “antes → depois”.

## 5. Particularidades da edição

- Drop e lista de skills do NPC, set de armadura e linhas de loja são reescritos em bloco: os seus comentários dentro deles se
  perdem.
- Um NPC escrito em uma única tag `<npc … />` não pode receber drop nem skills.
- Os comentários que descrevem níveis nos arquivos de skills não são atualizados depois de editar as tabelas. Isso não afeta o
  jogo.
- As cópias automáticas do banco só são feitas enquanto o estúdio está aberto.
- Se o servidor está rodando há muito tempo, “Aplicar no jogo” para tipos de dados mais novos pode não funcionar até reiniciar o
  game server.
- “Spawns” edita os arquivos de `spawns/`; spawns de scripts e instâncias não são afetados.
- Os pacotes aceitam registros de nove `.dat` (nomes, armas, armaduras, outros itens, receitas, NPCs, skills). As texturas são
  comprimidas de novo ao aplicar, então são possíveis pequenas diferenças de cor.
