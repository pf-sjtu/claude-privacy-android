package dev.phoneroot.claudeprivacy;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import org.xml.sax.Attributes;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.parsers.SAXParserFactory;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Builds new outputs from rendered pages or a strict subset of main-body text. */
final class DocumentSanitizer {
    static final int INPUT_LIMIT = 24 * 1024 * 1024;
    private static final int XML_LIMIT = 4 * 1024 * 1024;
    private static final int MAX_PAGES = 24;
    private static final int MAX_SIDE = 1800;
    private static final int MAX_PIXELS = 12 * 1024 * 1024;
    private static final String WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private DocumentSanitizer() {}

    static String outputSuffix(String sourceSuffix) {
        return ".docx".equals(sourceSuffix) ? ".txt" : sourceSuffix;
    }

    static void sanitize(File source, File output, String sourceSuffix) throws IOException {
        if (source.equals(output) || output.exists()) throw new IOException("Expected a fresh output");
        if (!source.isFile() || source.length() <= 0 || source.length() > INPUT_LIMIT) {
            throw new IOException("Document exceeds supported size");
        }
        boolean success = false;
        try {
            if (".pdf".equals(sourceSuffix)) {
                rasterPdf(source, output);
            } else if (".docx".equals(sourceSuffix)) {
                try (FileOutputStream stream = new FileOutputStream(output)) {
                    stream.write(extractWord(source).getBytes(StandardCharsets.UTF_8));
                }
            } else {
                throw new IOException("No sanitization for this document type");
            }
            if (output.length() == 0 || output.length() > 64L * 1024 * 1024) {
                throw new IOException("Sanitized document size unsupported");
            }
            success = true;
        } catch (RuntimeException failure) {
            throw new IOException("Document could not be sanitized", failure);
        } finally {
            if (!success) output.delete();
        }
    }

    private static void rasterPdf(File source, File output) throws IOException {
        List<Bitmap> pages = new ArrayList<>();
        PdfDocument document = new PdfDocument();
        try (ParcelFileDescriptor input = ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(input)) {
            int count = renderer.getPageCount();
            if (count < 1 || count > MAX_PAGES) throw new IOException("PDF page limit");
            int remaining = MAX_PIXELS;
            for (int index = 0; index < count; index++) {
                try (PdfRenderer.Page page = renderer.openPage(index)) {
                    int width = page.getWidth();
                    int height = page.getHeight();
                    if (width < 1 || height < 1 || width > 2500 || height > 2500) {
                        throw new IOException("PDF dimension limit");
                    }
                    float scale = Math.min(1.5f, MAX_SIDE / (float) Math.max(width, height));
                    int pixelsWide = Math.max(1, Math.round(width * scale));
                    int pixelsHigh = Math.max(1, Math.round(height * scale));
                    remaining -= pixelsWide * pixelsHigh;
                    if (remaining < 0) throw new IOException("PDF rendering budget");
                    Bitmap bitmap = Bitmap.createBitmap(pixelsWide, pixelsHigh, Bitmap.Config.ARGB_8888);
                    pages.add(bitmap);
                    bitmap.eraseColor(Color.WHITE);
                    Matrix transform = new Matrix();
                    transform.setScale(pixelsWide / (float) width, pixelsHigh / (float) height);
                    page.render(bitmap, null, transform, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    PdfDocument.Page rendered = document.startPage(
                            new PdfDocument.PageInfo.Builder(width, height, index + 1).create());
                    try {
                        rendered.getCanvas().drawBitmap(bitmap, null, new RectF(0, 0, width, height),
                                new Paint(Paint.FILTER_BITMAP_FLAG));
                    } finally {
                        document.finishPage(rendered);
                    }
                }
            }
            try (FileOutputStream stream = new FileOutputStream(output)) {
                document.writeTo(stream);
            }
        } finally {
            try {
                document.close();
            } finally {
                for (Bitmap bitmap : pages) bitmap.recycle();
            }
        }
    }

    static String extractWord(File source) throws IOException {
        try (ZipFile archive = new ZipFile(source)) {
            if (archive.size() > 1024) throw new IOException("DOCX package too large");
            ZipEntry main = null;
            ZipEntry styles = null;
            boolean types = false;
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                switch (entry.getName()) {
                    case "[Content_Types].xml":
                        if (types || entry.isDirectory()) throw new IOException("Invalid content type part");
                        types = true;
                        break;
                    case "word/document.xml":
                        if (main != null || entry.isDirectory()) throw new IOException("Invalid body part");
                        main = entry;
                        break;
                    case "word/styles.xml":
                        if (styles != null || entry.isDirectory()) throw new IOException("Invalid styles part");
                        styles = entry;
                        break;
                    default:
                        break;
                }
            }
            if (!types || main == null) throw new IOException("Missing DOCX body");
            if (styles != null) parsePart(archive, styles, new WordText(false));
            WordText handler = new WordText(true);
            parsePart(archive, main, handler);
            String text = handler.output.toString();
            if (!handler.bodySeen || text.trim().isEmpty()) throw new IOException("No safe DOCX text");
            return text;
        }
    }

    private static void parsePart(ZipFile archive, ZipEntry part, WordText handler) throws IOException {
        if (part.getSize() > XML_LIMIT) throw new IOException("Oversized DOCX XML");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = archive.getInputStream(part)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                if (bytes.size() + read > XML_LIMIT) throw new IOException("Oversized DOCX XML");
                bytes.write(buffer, 0, read);
            }
        }
        String xml = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes.toByteArray())).toString();
        // Forbid declarations, including DTDs, before passing text to any parser.
        if (xml.contains("<!") || xml.indexOf('\0') >= 0) throw new IOException("Unsupported XML declaration");
        SAXParserFactory factory = SAXParserFactory.newInstance();
        factory.setNamespaceAware(true);
        try {
            XMLReader reader = factory.newSAXParser().getXMLReader();
            reader.setEntityResolver((publicId, systemId) -> { throw new SAXException("External XML rejected"); });
            reader.setContentHandler(handler);
            reader.parse(new InputSource(new StringReader(xml)));
        } catch (SAXException | ParserConfigurationException failure) {
            throw new IOException("Unsupported DOCX content", failure);
        }
    }

    private static final class WordText extends DefaultHandler {
        private final boolean collect;
        private final StringBuilder output = new StringBuilder();
        private int depth;
        private int skipped;
        private int body;
        private int paragraph;
        private int run;
        private int text;
        private boolean bodySeen;

        WordText(boolean collect) { this.collect = collect; }

        @Override public void startElement(String uri, String name, String qualified, Attributes attrs)
                throws SAXException {
            if (++depth > 128) throw new SAXException("XML depth limit");
            if (collect && depth == 1 && (!WORD.equals(uri) || !"document".equals(name))) {
                throw new SAXException("Invalid DOCX root");
            }
            if (skipped != 0) return;
            if (WORD.equals(uri) && ("vanish".equals(name) || "webHidden".equals(name)
                    || "specVanish".equals(name))) throw new SAXException("Hidden text unsupported");
            if (WORD.equals(uri) && "background".equals(name)) {
                throw new SAXException("Custom document background unsupported");
            }
            if (!collect) return;
            if (depth == 2 && WORD.equals(uri) && "body".equals(name)) {
                body = depth;
                bodySeen = true;
                return;
            }
            if (body == 0) return;
            if (!WORD.equals(uri)) {
                skipped = depth;
                return;
            }
            switch (name) {
                case "p":
                    if (paragraph == 0) paragraph = depth;
                    else skipped = depth;
                    return;
                case "r":
                    if (paragraph > 0 && run == 0) run = depth;
                    else skipped = depth;
                    return;
                case "ins": case "del": case "moveFrom": case "moveTo":
                case "drawing": case "pict": case "object": case "sdt":
                case "fldSimple": case "customXml": case "subDoc":
                case "instrText": case "delText":
                    skipped = depth;
                    return;
                case "fldChar":
                    throw new SAXException("Complex field unsupported");
                case "t":
                    if (run != 0 && depth == run + 1) text = depth;
                    return;
                case "tab":
                    if (run != 0 && depth == run + 1) output.append('\t');
                    return;
                case "br":
                    if (run != 0 && depth == run + 1) output.append('\n');
                    return;
                default:
                    break;
            }
        }

        @Override public void characters(char[] chars, int start, int length) {
            if (text == depth && text > 0 && skipped == 0) output.append(chars, start, length);
        }

        @Override public void endElement(String uri, String name, String qualified) {
            if (skipped == depth) {
                skipped = 0;
            } else if (paragraph == depth) {
                output.append('\n');
                paragraph = 0;
            }
            if (text == depth) text = 0;
            if (run == depth) run = 0;
            if (body == depth) body = 0;
            depth--;
        }
    }
}
