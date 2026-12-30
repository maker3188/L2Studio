# L2 Studio: componentes de terceiros e licenças

## 1. Dentro do estúdio

| Componente | Versão | Licença | Onde é usado |
|---|---|---|---|
| l2io (acmi) | 2.2.5 | MIT | Leitura e gravação dos pacotes de texturas do cliente |
| l2tool (acmi), classes de imagem e texconv | — | MIT | Decodificação e codificação de texturas |
| jsquish (porte do libsquish) | 1.0 | MIT (declarada no POM; o libsquish original é MIT) | Compressão DXT ao substituir texturas |
| React, React DOM | 18 | MIT | Interface |
| lucide-react | 1.x | ISC | Ícones da interface |
| Tailwind CSS | 4 | MIT | Estilos da interface |

Somente para compilar (não fazem parte do programa): TypeScript (Apache-2.0), Vite (MIT),
@vitejs/plugin-react (MIT).

## 2. Programas separados

| Componente | Licença | Como se liga ao estúdio |
|---|---|---|
| **dat-bridge** (pasta `dat-bridge\`) | **GPL-3.0-or-later** | Processo separado. O estúdio o chama pela linha de comando e por arquivos |
| **L2ClientDat** (MobiusDevelopment) com correções | GPL-3.0 | O motor usado pelo dat-bridge. As correções estão em `dat-bridge\l2clientdat-fixes.patch` |
| Java 27 (OpenJDK, build da Eclipse Adoptium) | GPL-2.0 com Classpath Exception | Ambiente de execução, incluído no pacote (`runtime\`). As licenças estão em `runtime\legal`; código-fonte: https://github.com/adoptium/jdk (e https://openjdk.org) |
| MariaDB 11.8 | GPL-2.0 | Usado como programa externo (ferramentas de console) |
| Google Chrome / Microsoft Edge | licenças dos fabricantes | A janela do estúdio; instalado pelo usuário |

## 3. Dados do jogo

- O estúdio **não contém** arquivos do jogo. O cliente de Lineage II e seus recursos (texturas, dat)
  pertencem ao titular do jogo, e a build do servidor aos seus autores (L2J Mobius). O estúdio só abre
  arquivos que o usuário já tem.
- Lineage II é marca registrada do seu titular. O L2 Studio é uma ferramenta independente, sem ligação com
  o titular.

## 4. Licença do estúdio e código aberto

Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>.

O código do estúdio (`backend`, `web`, `installer`, scripts de compilação, documentação) é distribuído sob a
**GPL-3.0-or-later**; o texto completo está em `LICENSE`. O estúdio é gratuito e o código-fonte é totalmente
aberto. As condições das licenças de terceiros (MIT, ISC, Apache-2.0, todas compatíveis com a GPL-3.0) são
cumpridas.

- Os textos das licenças estão na pasta `LICENSES\` do pacote, e as licenças do Java em `runtime\legal`.
- A licença MIT do porte jsquish é declarada pelo distribuidor; o autor do porte não a confirmou
  pessoalmente. O libsquish original é MIT.
- O código do dat-bridge (`dat-bridge\src`), o código alterado do motor L2ClientDat
  (`engine\L2ClientDat-src`) e o patch (`dat-bridge\l2clientdat-fixes.patch`) estão no pacote.
- O código-fonte do estúdio está em `L2Studio-<versão>-src.zip`; a compilação é descrita em
  `BUILDING.pt-BR.md`.
