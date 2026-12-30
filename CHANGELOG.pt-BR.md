# Novidades

## 0.10.0

- **Crônicas diferentes.** Além do High Five, o estúdio trabalha com o servidor Interlude e
  reconhece as outras 40 builds L2J Mobius. O que foi testado e o que não foi:
  [docs/pt-BR/07-limitations.md](docs/pt-BR/07-limitations.md).
- **Estudo do cliente.** Nova seção. O estúdio decifra sozinho os `.dat` alterados e fora do
  padrão: encontra a estrutura, confere remontando o arquivo e já abre para edição. Mostra
  quais itens, NPCs e skills um addon adicionou ou alterou. Arquivos novos são notados na hora.
- **Atualizações Mobius.** Nova seção. As correções recentes da equipe L2J Mobius vão para o seu
  servidor e as suas edições ficam. Há um plano antes de gravar, uma cópia e um botão para
  desfazer. O seu código Java é mesclado com o novo.
- **Build limpa.** O estúdio baixa e compila um servidor de qualquer crônica em uma pasta nova.
- **O drop dos raid bosses** no simulador segue as regras de Interlude, C1, C4 e C5.
- **Os arquivos `.dat`** são gravados com mais exatidão: 46 dos 52 arquivos do High Five são
  remontados byte a byte (antes, 42).
- **Corrigido:** quando o estúdio não entendia os arquivos do cliente, as seções do servidor
  também não abriam.
- **Corrigido:** a atualização não para mais quando outro programa, um antivírus por
  exemplo, segura um arquivo por um instante.

## 0.9.2

- **Assistente de IA:** a alteração preparada vem com um texto claro do próprio
  estúdio, e os endereços inventados pelo modelo são removidos das respostas.
- **Arquivos de licença:** `NOTICE.txt`, `AUTHORS.txt`, `CONTRIBUTING.pt-BR.md` e a
  licença da biblioteca l2io. Cada arquivo-fonte indica o autor e a licença.

## 0.9.1

- **Assistente de IA: conexão passo a passo.** O estúdio mostra o que baixar, qual
  modelo serve para o seu PC e qual comando executar. O botão “Modelos” abre a
  mesma página.
- **Corrigido:** a prévia do Alt+B não cabia na janela e a parte direita da página
  ficava cortada. As prévias agora têm barras de rolagem escuras.

## 0.9.0

- **Abas.** Cada link abre em sua própria aba. A aba de onde você veio fica como
  estava: com a rolagem, a busca e as edições não salvas.
- **Voltar e avançar** (Alt+← e Alt+→, botões laterais do mouse). A seta mostra
  para onde leva. As abas abrem de novo depois de reiniciar o estúdio.
- **Duas abas lado a lado.** Alt+clique em um link ou Ctrl+\.
- **Novos links.** O NPC leva às suas quests, ao mapa, aos spawns e às lojas. A
  quest leva aos seus NPCs, mobs e itens. O item leva às lojas, receitas, sets e
  quests.
- **A busca Ctrl+K** encontra NPCs, itens, skills, quests, configs, HTML e
  texturas.
- **Dicas.** Ficha curta ao apontar para um link, explicação em cada botão e
  campo, ajuda de cada seção (F1).
- **Corrigido:** Ctrl+S e Ctrl+K não funcionavam com o teclado em russo; o estúdio
  enchia o log do MariaDB com linhas “Aborted connection”.

## 0.8.0

- **Assistente de IA.** Nova seção: perguntas sobre o servidor em palavras comuns.
  Funciona no seu PC pelo Ollama, sem internet. Ele só sugere alterações; quem
  grava é o botão “Aplicar”.
- **Novo formato do L2J Mobius** (builds a partir de 12/12/2026): spawns, raid
  bosses, portas e skills. As builds antigas continuam funcionando como antes.
- **Corrigido:** o estúdio não percebia o cliente iniciado como administrador e
  permitia gravar nos arquivos dele.
- **Raid bosses** nas builds novas são editados nos arquivos, e cada alteração pode
  ser desfeita.

## 0.7.0

- **Inglês e português do Brasil.** Interface, mensagens, verificações, instalador
  e documentação em três idiomas. O idioma é escolhido na parte de baixo da
  janela.

## 0.6.0

- **Construtor do Alt+B.** O menu e a página inicial do Community Board são
  montados com blocos: itens com ícones, botões rápidos, blocos de rates, cartões.
  Com prévia e aviso quando a página não cabe.
- **Zonas.** Tabela com todas as zonas do servidor: altura, parâmetros, vértices,
  alterações em massa com prévia, novas zonas, desativação de arquivos.
- **Quests.** Edição dos números nos scripts de quests: level mínimo, quantidade de
  itens, chances, recompensas.
- **Calculadora de farm** em “Laboratório → Onde farmar”: quantos mobs matar e
  quanto tempo leva para juntar a quantidade de itens necessária.

## 0.5.0

- **Pacotes** (`.l2pack`): suas alterações em um único arquivo, que pode ser
  aplicado em outro servidor, com prévia e desfazer.
- **Spawns:** todos os spawns do servidor em uma tabela, alteração em massa de
  respawn e quantidade.
- **Raid bosses:** local, quantidade e respawn dos raid bosses, zerar timers.

## 0.4.1

- Corrigida a busca automática do servidor, do cliente e do MariaDB no estúdio
  instalado.

## 0.4.0

- **Projetos:** vários servidores e clientes, cada um com suas configurações,
  histórico e backups.
- **Instalador e desinstalador** com atalhos e registro em “Aplicativos” do Windows.
- Aviso quando o servidor ou o cliente está dentro da pasta do estúdio.

## 0.3.0

- **Receitas**, **Classes**, **Mapa do mundo** com edição de spawns pelo mouse.

## 0.2.0

- Pacote com o Java incluído, busca automática de pastas, portas lidas das configs do
  servidor, reconhecimento da build.

## 0.1.0

- Texturas, DAT, itens, NPCs, skills, sets de armadura, HTML, lojas, verificação de
  integridade, laboratório, configurações do servidor, controle do servidor e do
  banco, histórico com desfazer.
