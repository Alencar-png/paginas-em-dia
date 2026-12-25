# Páginas em Dia

Leitor de EPUB para Android 8.0 ou superior. Baixe clássicos em domínio público no Acervo, leia offline virando as páginas como num livro, retome no ponto em que parou e acompanhe sua meta de cinco páginas por dia. O app guarda a biblioteca e o progresso no aparelho e funciona sem conta. A internet só é usada no Acervo.

**[Baixar o APK 2.1](https://github.com/Alencar-png/paginas-em-dia/releases/download/v2.1/Paginas-em-Dia-2.1.apk)** · [Ver versões](https://github.com/Alencar-png/paginas-em-dia/releases) · [Licença MIT](LICENSE)

<p align="center">
  <img alt="Biblioteca com a meta diária e o progresso por livro" src="docs/biblioteca.png" width="31%">
  <img alt="Busca por saudade no livro Dom Casmurro" src="docs/busca.png" width="31%">
  <img alt="Navegação direta pelo número da página" src="docs/navegacao.png" width="31%">
</p>

## Comece a ler

1. Baixe o APK no celular e abra o arquivo para instalar.
2. Abra a aba **Acervo** e baixe um livro, ou toque em **Importar EPUB** e escolha um arquivo do aparelho.
3. Abra o livro e vire as páginas arrastando para o lado ou tocando nas bordas da tela. Toque em **Aa** para ajustar o texto e a animação.

O leitor aceita EPUB 2 e 3 com texto ajustável e sem DRM. Livros com layout fixo e arquivos PDF não são compatíveis. A numeração das páginas é própria do aplicativo e pode diferir da edição impressa.

## Recursos

- **Acervo** com livros gratuitos e em domínio público, sem DRM:
  - **Em português** e **Mais lidos no mundo**, do [Project Gutenberg](https://www.gutenberg.org), pelo catálogo OPDS oficial;
  - **Wikisource Brasil**, com romances brasileiros e outras obras da [Wikisource em português](https://pt.wikisource.org), convertidos em EPUB pelo [ws-export](https://github.com/wikimedia/ws-export).

  Busque por título ou autor, veja a ficha e baixe com um toque. O livro vai direto para a biblioteca e passa a funcionar sem internet.
- **Leitura paginada**, sem rolagem: o texto ocupa a tela inteira e vira com animação de **folhear** (a página gira pela lombada) ou de **deslizar**. Também há a opção **sem animação**. Temas claro, escuro e sépia, duas opções de fonte e ajustes de tamanho e espaçamento. A leitura biônica destaca o início das palavras.
- **Navegação** por sumário, marcadores ou número da página. A busca encontra palavras mesmo quando você digita sem acentos.
- **Progresso** por livro, com retomada da posição de leitura. Ao importar um livro já iniciado, você pode registrar as páginas anteriores sem ganhar XP retroativo.
- **Conquistas** com meta diária, sequência de dias de leitura, XP, níveis e medalhas.

## Compilar e testar no Windows

Use PowerShell 7, JDK 21, Python 3 disponível como `python` e o Android SDK com a plataforma 35 e Build Tools 35.0.0. Configure `JAVA_HOME` com a pasta do JDK e `ANDROID_HOME` com a pasta do SDK.

Na raiz do repositório, execute o comando abaixo para compilar e rodar os testes.

```powershell
./build.ps1 -Test
```

Na primeira execução, o script baixa o [jsoup 1.21.2](https://jsoup.org/) do Maven Central e verifica o SHA-256. Os testes geram livros de exemplo e conferem a importação, a busca, a navegação, os marcadores e as estatísticas. Para compilar sem os testes, execute `./build.ps1`.

O arquivo gerado em `build/Paginas-em-Dia-local.apk` usa uma chave de desenvolvimento local. Para testar sem afetar a biblioteca da versão oficial, use um emulador ou outro aparelho. O Android exige a mesma assinatura para atualizar uma instalação existente.

## Licença

O código do Páginas em Dia é distribuído sob a [licença MIT](LICENSE). O APK inclui a licença do jsoup em `assets/licenses/jsoup.txt`.
