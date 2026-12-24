from io import BytesIO
from pathlib import Path
from zipfile import ZipFile, ZIP_STORED, ZIP_DEFLATED
import struct
import zlib

folder = Path(__file__).parent
header = """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" lang="pt-BR">
<head><title>Caderno de viagens</title></head><body>"""

container = """<?xml version="1.0" encoding="utf-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
<rootfiles><rootfile full-path="Livro/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>"""

package = """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
<metadata xmlns:d="http://purl.org/dc/elements/1.1/">
<d:identifier id="uid">urn:uuid:0a32559a-9bd6-11f1-9666-80ce26c75292</d:identifier>
<d:title>Caderno de viagens</d:title><d:creator>Ana Ribeiro</d:creator><d:language>pt-BR</d:language>
<meta property="dcterms:modified">2026-12-17T00:00:00Z</meta></metadata>
<manifest>
<item id="nav" href="sumario.xhtml" media-type="application/xhtml+xml" properties="nav"/>
<item id="c1" href="texto/cap%C3%ADtulo%20um.xhtml" media-type="application/xhtml+xml"/>
<item id="c2" href="texto/capitulo2.xhtml" media-type="application/xhtml+xml"/>
<item id="c3" href="texto/capitulo3.xhtml" media-type="application/xhtml+xml"/>
<item id="cover" href="imagens/capa.png" media-type="image/png" properties="cover-image"/>
</manifest>
<spine><itemref idref="c1"/><itemref idref="c2"/><itemref idref="c3"/></spine>
</package>"""

navigation = header + """
<nav epub:type="toc"><h1>Sumário</h1><ol>
<li><a href="texto/cap%C3%ADtulo%20um.xhtml#partida">Na estação</a></li>
<li><a href="texto/capitulo2.xhtml#ponte">Do outro lado da ponte</a></li>
<li><a href="texto/capitulo3.xhtml#casa">De volta para casa</a></li></ol></nav>
</body></html>"""

paragraphs = [
    "Na estação, Clara encontrou um mapa dobrado dentro do bolso do casaco. Sulcos de lápis riscavam o caminho até a praça, onde a banca azul abria antes do sol. Ela agradeceu ao vendedor, guardou a primeira folha do caderno e seguiu devagar. Queria lembrar o cheiro do café, a luz nos vidros e o modo como o rio devolvia o azul da manhã.",
    "Depois da curva, as casas ficaram mais baixas e o trilho sumiu no mato. Um cachorro acompanhou Clara durante alguns minutos, até ouvir um chamado do outro lado da cerca. Ela anotou os nomes que lia nas placas e parou à sombra de uma figueira. O vento levantava as folhas como quem procura uma passagem secreta entre as páginas de um livro.",
    "A ponte de madeira rangia a cada passo. Do outro lado havia um banco amarelo, quase escondido pela buganvília do quintal. Clara sentou para ouvir a água e reparou que um barquinho de papel seguia preso na margem. Soltou o barco com um graveto e esperou até que ele contornasse a pedra que marcava o caminho da correnteza.",
    "Quando chegou à praça, a tarde tinha ficado cor de mel. Clara abriu o caderno e releu as primeiras linhas. Embaixo, acrescentou o nome da ponte e desenhou o cachorro. As coisas que pareciam pequenas pela manhã agora formavam uma lembrança inteira. Ela voltou para casa com vontade de caminhar pelo mesmo trajeto mais uma vez, só para descobrir o que havia escapado ao olhar.",
]

def section(label, key, count):
    return header + f'<main><h1 id="{key}">{label}</h1>' + "".join(
        f"<p>{paragraphs[i % len(paragraphs)]}</p>" for i in range(count)) + "</main></body></html>"

def chunk(kind, content):
    return struct.pack(">I", len(content)) + kind + content + struct.pack(">I", zlib.crc32(kind + content))

def png():
    width, height = 240, 290
    rows = []
    for y in range(height):
        row = bytearray([0])
        for x in range(width):
            if (x - 174) ** 2 + (y - 71) ** 2 < 24 ** 2:
                color = (255, 197, 108)
            elif y > 158 + abs(x - 100) * .42 or y > 175 + abs(x - 187) * .64:
                color = (61, 105, 94)
            else:
                color = (239, 161 - int(y / 9), 139 + int(x / 10))
            row.extend(color)
        rows.append(row)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(b"".join(rows))) + chunk(b"IEND", b"")

def write_book(destination, version=3, fixed=False, length=12):
    with ZipFile(destination, "w", ZIP_DEFLATED) as epub:
        epub.writestr("mimetype", "application/epub+zip", ZIP_STORED)
        epub.writestr("META-INF/container.xml", container)
        content = package
        if fixed:
            content = content.replace("</metadata>", '<meta property="rendition:layout">pre-paginated</meta></metadata>')
        if version == 2:
            content = content.replace('version="3.0"', 'version="2.0"').replace("Caderno de viagens", "Caderno de viagens · EPUB 2")
            content = content.replace('<spine>', '<spine toc="ncx">').replace('properties="nav"', '').replace('properties="cover-image"', '')
            content = content.replace("</metadata>", '<meta name="cover" content="cover"/></metadata>')
            content = content.replace("</manifest>", '<item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/></manifest>')
            epub.writestr("Livro/toc.ncx", '<ncx><navMap><navPoint id="n1"><navLabel><text>Na estação</text></navLabel>'
                          '<content src="texto/cap%C3%ADtulo%20um.xhtml#partida"/></navPoint></navMap></ncx>')
        epub.writestr("Livro/content.opf", content)
        epub.writestr("Livro/sumario.xhtml", navigation)
        first = section("Na estação", "partida", length)
        first = first.replace("</p>", '</p><figure><img src="../imagens/capa.png" alt="Paisagem ilustrada"/></figure>', 1)
        first = first.replace("<main>", '<main><script>INTRUSO</script><a href="https://example.com">Referência externa</a>'
                              '<p><a href="capitulo2.xhtml#ponte">Ir até a ponte</a></p>')
        epub.writestr("Livro/texto/capítulo um.xhtml", first)
        epub.writestr("Livro/texto/capitulo2.xhtml", section("Do outro lado da ponte", "ponte", 15))
        epub.writestr("Livro/texto/capitulo3.xhtml", section("De volta para casa", "casa", 10))
        epub.writestr("Livro/imagens/capa.png", png())

write_book(folder / "Caderno.epub")
write_book(folder / "Caderno-2.epub", version=2)
write_book(folder / "Fixo.epub", fixed=True)
(folder / "Invalido.epub").write_bytes(b"Arquivo de teste")
write_book(folder / "Longo.epub", length=630)
