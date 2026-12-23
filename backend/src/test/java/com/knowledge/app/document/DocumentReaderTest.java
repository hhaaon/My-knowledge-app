package com.knowledge.app.document;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import com.knowledge.app.document.DocumentReader.Content;
import com.knowledge.app.document.DocumentReader.Part;
import com.knowledge.app.document.DocumentReader.UnreadableException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DocumentReaderTest {
    @TempDir Path folder;

    @Test
    void readsPdfPagesWithoutHeadersAndSplitWords() throws IOException {
        Path file = pdf(List.of("MY BOOK", "Learning needs repeti-", "tion and a well-", "known plan.", "Repetition is dull but it works, year after year.", "a", "b", "1"),
                List.of("MY BOOK", "The second page says a little more about it.", "2"),
                List.of("MY BOOK", "The third page says a little more about it.", "3"),
                List.of("MY BOOK", "The fourth page says a little more about it.", "4"));
        Content content = DocumentReader.read(file, "Plain Learning (Ann Lee) (z-library.sk, 1lib.sk, z-lib.sk).pdf");
        assertThat(content.title()).isEqualTo("Plain Learning");
        assertThat(content.author()).isEqualTo("Ann Lee");
        assertThat(content.parts()).hasSize(4).contains(
                new Part("PDF p. 1", "Learning needs repetition and a well-known plan. Repetition is dull but it works, year after year. a b"),
                new Part("PDF p. 2", "The second page says a little more about it."));
    }

    @Test
    void readsBooksChapterByChapter() throws IOException {
        Path file = zip(Map.of(
                "META-INF/container.xml", "<container><rootfiles><rootfile full-path='OEBPS/book.opf'/></rootfiles></container>",
                "OEBPS/book.opf", """
                        <package xmlns:dc="http://purl.org/dc/elements/1.1/"><metadata><dc:title>Sống chậm</dc:title>
                        <dc:creator>Lan</dc:creator></metadata>
                        <manifest><item id="b" href="../OEBPS/./text/two%20b.xhtml#x"/><item id="a" href="text/one.xhtml"/></manifest>
                        <spine><itemref idref="a"/><itemref idref="b"/><itemref idref="missing"/></spine></package>""",
                "OEBPS/text/one.xhtml", "<html><body><h1>Chương 1</h1><p>Đi&nbsp;chậm\n thôi.</p>Thở<script>x()</script><p>Nghỉ<br/>ngơi.</p></body></html>",
                "OEBPS/text/two b.xhtml", "<html><body><p>Tiếp.</p></body></html>"));
        assertThat(DocumentReader.read(file, "x.epub")).isEqualTo(new Content("Sống chậm", "Lan", List.of(
                new Part("Chương 1", "Chương 1\nĐi chậm thôi.\nThở\nNghỉ\nngơi."), new Part("Chương 1", "Tiếp."))));
    }

    @Test
    void readsWordAndPlainText() throws IOException {
        Path word = zip(Map.of("word/document.xml",
                "<w:document><w:body><w:p><w:r><w:t>Rest </w:t></w:r><w:r><w:t>well.</w:t></w:r></w:p><w:p><w:pPr><w:tabs><w:tab/></w:tabs></w:pPr><w:r><w:t>Work</w:t><w:br/><w:t>less.</w:t></w:r></w:p></w:body></w:document>"));
        assertThat(DocumentReader.read(word, "My_notes.docx")).isEqualTo(new Content("My notes", null, List.of(new Part(null, "Rest well.\nWork less."))));
        Path text = Files.writeString(folder.resolve("t"), "\uFEFFCON ĐƢỜNG\r\n\r\ndài");
        assertThat(DocumentReader.read(text, "My way (demo).MD")).isEqualTo(new Content("My way (demo)", null, List.of(new Part(null, "CON ĐƯỜNG\ndài"))));
    }

    @Test
    void explainsWhatCannotBeRead() throws IOException {
        Path scanned = pdf(List.of(), List.of());
        assertThatThrownBy(() -> DocumentReader.read(scanned, "a.pdf")).isInstanceOf(UnreadableException.class).hasMessageContaining("pictures of pages");
        Path rubbish = Files.writeString(folder.resolve("r"), "hello");
        for (String name : List.of("a.pdf", "a.epub", "a.docx", "a.azw3", "a.exe", "a")) {
            assertThatThrownBy(() -> DocumentReader.read(rubbish, name)).isInstanceOf(UnreadableException.class);
        }
        Path empty = Files.writeString(folder.resolve("e"), " \n");
        assertThatThrownBy(() -> DocumentReader.read(empty, "a.txt")).hasMessageContaining("no text");
    }

    @SafeVarargs
    private Path pdf(List<String>... pages) throws IOException {
        Path file = folder.resolve("p" + System.nanoTime());
        try (var pdf = new PDDocument()) {
            for (List<String> lines : pages) {
                var page = new PDPage();
                pdf.addPage(page);
                try (var out = new PDPageContentStream(pdf, page)) {
                    out.beginText();
                    out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    out.setLeading(16);
                    out.newLineAtOffset(50, 700);
                    for (String line : lines) {
                        out.showText(line);
                        out.newLine();
                    }
                    out.endText();
                }
            }
            pdf.save(file.toFile());
        }
        return file;
    }

    private Path zip(Map<String, String> files) throws IOException {
        Path file = folder.resolve("z" + System.nanoTime());
        try (var out = new ZipOutputStream(Files.newOutputStream(file))) {
            for (var f : files.entrySet()) {
                out.putNextEntry(new ZipEntry(f.getKey()));
                out.write(f.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return file;
    }
}
