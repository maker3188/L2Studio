# Como relatar erros e enviar mudanças

[English](CONTRIBUTING.md) · Português (Brasil) · [Русский](CONTRIBUTING.ru.md)

Escreva para MakerKlaus: MakerKlausDev@proton.me, ou responda no tópico do fórum
onde você baixou o estúdio.

## Um erro

Informe, por favor:

- a versão do estúdio (`VERSION.txt` na pasta dele) e do Windows;
- a build do servidor e a data da revisão;
- o que você fez, o que esperava e o que aconteceu;
- o final do `data\studio.log` e uma captura de tela, se houver.

**Leia o log antes de enviar.** Ele pode conter caminhos e nomes do seu PC. Nunca
envie senhas, o `Database.ini` nem cópias do banco.

Se o erro permite acessar o servidor, o banco ou os arquivos de fora, escreva
primeiro por e-mail, não no fórum.

## Uma mudança

1. Compile o estúdio: [BUILDING.pt-BR.md](BUILDING.pt-BR.md).
2. Mantenha no arquivo o cabeçalho com o autor e a licença. Se a mudança for
   grande, acrescente a sua linha de copyright.
3. Textos novos da interface precisam dos três idiomas: a compilação para se
   faltar uma tradução ou uma dica.
4. Execute `build.ps1 -Test`. Os testes trabalham em cópias dos arquivos.
5. Envie um patch e diga o que verificou, de preferência dentro do jogo.

Ao enviar uma mudança, você concorda que ela seja distribuída sob a
GPL-3.0-or-later.
