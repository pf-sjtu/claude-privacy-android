package dev.phoneroot.claudeprivacy;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class DocumentSanitizerTest {
    private static final String START = "<w:document xmlns:w='http://schemas.openxmlformats.org/"
            + "wordprocessingml/2006/main'><w:body>";
    private static final String END = "</w:body></w:document>";

    public static void main(String[] args) throws IOException {
        File directory = new File(args[0]);
        String xml = START + "<w:p><w:r><w:t>Safe synthetic words</w:t><w:tab/><w:t>2 &amp; 3</w:t></w:r>"
                + "<w:del><w:r><w:delText>REMOVED_REVISION</w:delText></w:r></w:del>"
                + "<w:ins><w:r><w:t>REMOVED_INSERTION</w:t></w:r></w:ins>"
                + "<w:sdt><w:sdtContent><w:r><w:t>REMOVED_EMBED</w:t></w:r></w:sdtContent></w:sdt>"
                + "<w:r><w:instrText>REMOVED_FIELD</w:instrText></w:r></w:p>" + END;
        File document = fixture(directory, "document.docx", xml, null);
        if (!".txt".equals(DocumentSanitizer.outputSuffix(".docx"))) throw new AssertionError("Wrong output MIME suffix");
        File output = new File(directory, "clean-document.txt");
        DocumentSanitizer.sanitize(document, output, ".docx");
        String actual = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
        if (!"Safe synthetic words\t2 & 3\n".equals(actual)) throw new AssertionError("Incorrect DOCX projection");

        reject(directory, "entity.docx",
                "<!DOCTYPE w:document [<!ENTITY hidden SYSTEM 'file:///nonexistent'>]>"
                        + START + "<w:p><w:r><w:t>&hidden;</w:t></w:r></w:p>" + END, null);
        reject(directory, "hidden.docx",
                START + "<w:p><w:r><w:rPr><w:vanish/></w:rPr><w:t>HIDDEN</w:t></w:r></w:p>" + END, null);
        reject(directory, "styled-hidden.docx", xml, "<w:styles xmlns:w='http://schemas.openxmlformats.org/"
                + "wordprocessingml/2006/main'><w:style><w:rPr><w:webHidden/></w:rPr></w:style></w:styles>");
        reject(directory, "field.docx",
                START + "<w:p><w:r><w:fldChar/><w:t>FIELD_RESULT</w:t></w:r></w:p>" + END, null);
        reject(directory, "empty.docx", START + "<w:p/>" + END, null);
        System.out.println("Document sanitization: strict DOCX text, discarded package parts and fail-closed cases verified");
    }

    private static File fixture(File directory, String name, String xml, String styles) throws IOException {
        File document = new File(directory, name);
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(document))) {
            write(zip, "[Content_Types].xml", "<Types/>");
            write(zip, "word/document.xml", xml);
            write(zip, "docProps/core.xml", "PRIVATE_AUTHOR");
            write(zip, "word/comments.xml", "PRIVATE_COMMENT");
            write(zip, "word/header1.xml", "PRIVATE_HEADER");
            write(zip, "word/embeddings/fixture", "PRIVATE_EMBEDDED_DOCUMENT");
            if (styles != null) write(zip, "word/styles.xml", styles);
        }
        return document;
    }

    private static void reject(File directory, String name, String xml, String styles) throws IOException {
        File source = fixture(directory, name, xml, styles);
        File output = new File(directory, name + ".txt");
        try {
            DocumentSanitizer.sanitize(source, output, ".docx");
        } catch (IOException expected) {
            if (output.exists()) throw new AssertionError("Failure left a public output");
            return;
        }
        throw new AssertionError("Unsafe document accepted");
    }

    private static void write(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
