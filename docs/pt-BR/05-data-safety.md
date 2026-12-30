# L2 Studio: segurança dos dados

A regra principal do estúdio: **nenhuma alteração pode ser irreversível**.

## 1. Como funciona qualquer gravação em arquivo

```
verificações ──► backup do arquivo atual ──► gravação ──► registro no histórico ──► botão “Desfazer”
```

1. **Verificações antes de gravar.** Os valores estão dentro dos limites. O XML alterado
   continua sendo um XML válido. O jogo está fechado, se for um arquivo do cliente. O arquivo
   não mudou desde que foi aberto; caso contrário a edição é recusada para não perder
   alterações de terceiros.
2. **Backup.** Uma cópia do arquivo antes da alteração vai para `data\backups\`.
3. **Gravação.** Se falhar, o arquivo é restaurado na hora a partir do backup.
4. **Histórico.** Registro em `data\history.jsonl`: o quê, quando, qual arquivo.
5. **Desfazer.** “Histórico” → “Desfazer” devolve o arquivo ao estado anterior à alteração. Se
   ela criou um arquivo novo, desfazer o apaga.

O desfazer devolve o arquivo inteiro. Se o mesmo arquivo foi alterado outra vez depois, essas
alterações posteriores também são desfeitas. O estúdio as marca no histórico.

## 2. Edição pontual em vez de reescrever

Sempre que possível, o estúdio altera só o trecho necessário do arquivo: o valor de um atributo,
uma linha, um bloco. Comentários, recuos, ordem e quebras de linha ficam como estavam.

Exceções, sobre as quais o estúdio avisa:
- **Drop do NPC, lista de skills do NPC, set de armadura, linhas de loja.** Esses blocos são
  reescritos por inteiro e bem formatados, com os nomes de itens e skills em comentários. Os seus
  próprios comentários dentro deles não são mantidos.
- **Arquivos DAT.** São montados de novo por inteiro, mas só depois de uma comparação: os registros
  não alterados precisam coincidir com o original, senão a gravação é cancelada.

## 3. Banco de dados

| Ação | Proteção |
|---|---|
| Leitura, visualização | Sem restrições, até 1.000 linhas por consulta |
| Gravação pelo console SQL | Só no modo de gravação + confirmação + cópia automática do banco se não houver uma recente (menos de 10 minutos). Mudar a estrutura e executar várias consultas de uma vez é proibido |
| Conceder e retirar GM | Só de personagem que não está no jogo |
| Restaurar de uma cópia | Só com game e login parados, depois de uma cópia “antes da restauração” |
| Cópias automáticas | Por agenda; só as cópias automáticas antigas (`*-auto.sql`) são apagadas, as manuais não são tocadas |

Todas as ações no banco são registradas em `data\db-actions.jsonl`.

## 4. Servidor

- **A parada normal** do game e do login funciona como um desligamento comum: os personagens são
  salvos. Um processo só é encerrado à força pelo botão separado “Forçar”.
- O estúdio não deixa parar o banco com o game server rodando e não inicia o game server sem o banco
  e o login.
- **O sandbox** é uma cópia separada do servidor e do banco em outras portas:
  - o estúdio só pode apagar a pasta do sandbox definida em Configurações, e só se ela tiver a marca
    dele (`.l2studio-sandbox` ou `sandbox.json`); a raiz do disco e as pastas do servidor, do cliente
    e do estúdio não podem ser escolhidas;
  - ele não inicia se as configurações dele apontarem para o banco real.

## 5. Senhas

- O estúdio lê a senha do banco no `Database.ini` do servidor e a senha do root em um arquivo separado.
- As senhas são passadas aos programas do banco somente por variável de ambiente do processo. Elas
  **nunca** aparecem na interface, nos logs, no histórico nem nas respostas do serviço.
- O `Database.ini` fica oculto no editor de configs.

## 6. O que guardar ao mudar de PC ou reinstalar

| Guardar | Para quê |
|---|---|
| `data\config.json`, `data\language.txt` | Caminhos e idioma |
| `data\history.jsonl` + `data\backups\` | Poder desfazer alterações anteriores |
| `data\db-backups\` | Cópias do banco |

Todo o resto (`cache\`, perfis da janela, logs) é recriado.

## 7. Recomendações

- Ative as **cópias automáticas do banco** (Banco de dados → Cópias), por exemplo a cada 6 horas,
  mantendo 20.
- Antes de grandes alterações faça uma cópia manual do banco e guarde a pasta do servidor, por exemplo
  compactada. O histórico do estúdio desfaz as alterações uma a uma; a cópia externa protege também do
  que foi feito fora do estúdio.
- Teste primeiro as ideias arriscadas no **sandbox**.
