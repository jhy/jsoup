package org.jsoup.helper;

import org.jsoup.Jsoup;
import org.jsoup.integration.ParseTest;
import org.jsoup.internal.ControllableInputStream;
import org.jsoup.nodes.Document;
import org.jsoup.parser.Parser;
import org.jsoup.parser.StreamParser;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.charset.UnsupportedCharsetException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.jsoup.integration.ParseTest.getFile;
import static org.jsoup.integration.ParseTest.getPath;
import static org.junit.jupiter.api.Assertions.*;

public class DataUtilTest {
    @Test
    public void testCharset() {
        assertEquals("utf-8", DataUtil.getCharsetFromContentType("text/html;charset=utf-8 "));
        assertEquals("UTF-8", DataUtil.getCharsetFromContentType("text/html; charset=UTF-8"));
        assertEquals("ISO-8859-1", DataUtil.getCharsetFromContentType("text/html; charset=ISO-8859-1"));
        assertNull(DataUtil.getCharsetFromContentType("text/html"));
        assertNull(DataUtil.getCharsetFromContentType(null));
        assertNull(DataUtil.getCharsetFromContentType("text/html;charset=Unknown"));
    }

    @Test
    public void testQuotedCharset() {
        assertEquals("utf-8", DataUtil.getCharsetFromContentType("text/html; charset=\"utf-8\""));
        assertEquals("UTF-8", DataUtil.getCharsetFromContentType("text/html;charset=\"UTF-8\""));
        assertEquals("ISO-8859-1", DataUtil.getCharsetFromContentType("text/html; charset=\"ISO-8859-1\""));
        assertNull(DataUtil.getCharsetFromContentType("text/html; charset=\"Unsupported\""));
        assertEquals("UTF-8", DataUtil.getCharsetFromContentType("text/html; charset='UTF-8'"));
    }

    private ControllableInputStream stream(String data) {
        return ControllableInputStream.wrap(new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)), 0);
    }

    private ControllableInputStream stream(String data, String charset) {
        return ControllableInputStream.wrap(new ByteArrayInputStream(data.getBytes(Charset.forName(charset))), 0);
    }

    @Test
    public void discardsSpuriousByteOrderMark() throws IOException {
        String html = "\uFEFF<html><head><title>One</title></head><body>Two</body></html>";
        Document doc = DataUtil.parseInputStream(stream(html), "UTF-8", "http://foo.com/", Parser.htmlParser());
        assertEquals("One", doc.head().text());
    }

    @Test
    public void discardsSpuriousByteOrderMarkWhenNoCharsetSet() throws IOException {
        String html = "\uFEFF<html><head><title>One</title></head><body>Two</body></html>";
        Document doc = DataUtil.parseInputStream(stream(html), null, "http://foo.com/", Parser.htmlParser());
        assertEquals("One", doc.head().text());
        assertEquals("UTF-8", doc.outputSettings().charset().displayName());
    }

    @Test
    public void shouldNotThrowExceptionOnEmptyCharset() {
        assertNull(DataUtil.getCharsetFromContentType("text/html; charset="));
        assertNull(DataUtil.getCharsetFromContentType("text/html; charset=;"));
    }

    @Test
    public void shouldSelectFirstCharsetOnWeirdMultileCharsetsInMetaTags() {
        assertEquals("ISO-8859-1", DataUtil.getCharsetFromContentType("text/html; charset=ISO-8859-1, charset=1251"));
    }

    @Test
    public void shouldCorrectCharsetForDuplicateCharsetString() {
        assertEquals("iso-8859-1", DataUtil.getCharsetFromContentType("text/html; charset=charset=iso-8859-1"));
    }

    @Test
    public void shouldReturnNullForIllegalCharsetNames() {
        assertNull(DataUtil.getCharsetFromContentType("text/html; charset=$HJKDF§$/("));
    }

    @Test
    public void generatesMimeBoundaries() {
        String m1 = DataUtil.mimeBoundary();
        String m2 = DataUtil.mimeBoundary();

        assertEquals(DataUtil.boundaryLength, m1.length());
        assertEquals(DataUtil.boundaryLength, m2.length());
        assertNotSame(m1, m2);
    }

    @Test
    public void wrongMetaCharsetFallback() throws IOException {
        String html = "<html><head><meta charset=iso-8></head><body></body></html>";

        Document doc = DataUtil.parseInputStream(stream(html), null, "http://example.com", Parser.htmlParser());

        final String expected = "<html>\n" +
                " <head>\n" +
                "  <meta charset=\"iso-8\">\n" +
                " </head>\n" +
                " <body></body>\n" +
                "</html>";

        assertEquals(expected, doc.toString());
    }

    @Test
    public void secondMetaElementWithContentTypeContainsCharsetParameter() throws Exception {
        String html = "<html><head>" +
                "<meta http-equiv=\"Content-Type\" content=\"text/html\">" +
                "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=euc-kr\">" +
                "</head><body>한국어</body></html>";

        Document doc = DataUtil.parseInputStream(stream(html, "euc-kr"), null, "http://example.com", Parser.htmlParser());

        assertEquals("한국어", doc.body().text());
    }

    @Test
    public void firstMetaElementWithCharsetShouldBeUsedForDecoding() throws Exception {
        String html = "<html><head>" +
                "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=iso-8859-1\">" +
                "<meta http-equiv=\"Content-Type\" content=\"text/html; charset=koi8-u\">" +
                "</head><body>Übergrößenträger</body></html>";

        Document doc = DataUtil.parseInputStream(stream(html, "iso-8859-1"), null, "http://example.com", Parser.htmlParser());

        assertEquals("Übergrößenträger", doc.body().text());
    }

    @Test
    public void parseSequenceInputStream() throws IOException {
        // https://github.com/jhy/jsoup/pull/1671
        File in = getFile("/htmltests/medium.html");
        String fileContent = new String(Files.readAllBytes(in.toPath()));
        int halfLength = fileContent.length() / 2;
        String firstPart = fileContent.substring(0, halfLength);
        String secondPart = fileContent.substring(halfLength);
        SequenceInputStream sequenceStream = new SequenceInputStream(
                stream(firstPart),
                stream(secondPart)
        );
        ControllableInputStream stream = ControllableInputStream.wrap(sequenceStream, 0);
        Document doc = DataUtil.parseInputStream(stream, null, "", Parser.htmlParser());
        assertEquals(fileContent, doc.outerHtml());
    }

    @Test
    public void supportsBOMinFiles() throws IOException {
        // test files from http://www.i18nl10n.com/korean/utftest/
        File in = getFile("/bomtests/bom_utf16be.html");
        Document doc = Jsoup.parse(in, null, "http://example.com");
        assertTrue(doc.title().contains("UTF-16BE"));
        assertTrue(doc.text().contains("가각갂갃간갅"));

        in = getFile("/bomtests/bom_utf16le.html");
        doc = Jsoup.parse(in, null, "http://example.com");
        assertTrue(doc.title().contains("UTF-16LE"));
        assertTrue(doc.text().contains("가각갂갃간갅"));

        in = getFile("/bomtests/bom_utf32be.html");
        doc = Jsoup.parse(in, null, "http://example.com");
        assertTrue(doc.title().contains("UTF-32BE"));
        assertTrue(doc.text().contains("가각갂갃간갅"));

        in = getFile("/bomtests/bom_utf32le.html");
        doc = Jsoup.parse(in, null, "http://example.com");
        assertTrue(doc.title().contains("UTF-32LE"));
        assertTrue(doc.text().contains("가각갂갃간갅"));
    }

    @Test
    public void streamerSupportsBOMinFiles() throws IOException {
        // test files from http://www.i18nl10n.com/korean/utftest/
        Path in = getFile("/bomtests/bom_utf16be.html").toPath();
        Parser parser = Parser.htmlParser();
        Document doc = DataUtil.streamParser(in, null, "http://example.com", parser).complete();
        assertTrue(doc.title().contains("UTF-16BE"));
        assertTrue(doc.text().contains("가각갂갃간갅"));

        in = getFile("/bomtests/bom_utf16le.html").toPath();
        doc = DataUtil.streamParser(in, null, "http://example.com", parser).complete();
        assertTrue(doc.title().contains("UTF-16LE"));
        assertTrue(doc.text().contains("가각갂갃간갅"));

        in = getFile("/bomtests/bom_utf32be.html").toPath();
        doc = DataUtil.streamParser(in, null, "http://example.com", parser).complete();
        assertTrue(doc.title().contains("UTF-32BE"));
        assertTrue(doc.text().contains("가각갂갃간갅"));

        in = getFile("/bomtests/bom_utf32le.html").toPath();
        doc = DataUtil.streamParser(in, null, "http://example.com", parser).complete();
        assertTrue(doc.title().contains("UTF-32LE"));
        assertTrue(doc.text().contains("가각갂갃간갅"));
    }

    @Test
    public void streamParserWorksWhenCharsetDetectionFullyReadsFile() throws IOException {
        // small enough to be fully consumed during charset sniffing
        Path in = getPath("/htmltests/charset-base.html");
        Document doc = DataUtil.streamParser(in, null, "http://example.com", Parser.htmlParser()).complete();
        assertEquals("http://example.com/foo.jpg", doc.select("img").first().absUrl("src"));
    }

    @Test
    public void supportsUTF8BOM() throws IOException {
        File in = getFile("/bomtests/bom_utf8.html");
        Document doc = Jsoup.parse(in, null, "http://example.com");
        assertEquals("OK", doc.head().select("title").text());
    }

    @Test
    public void noExtraNULLBytes() throws IOException {
    	final byte[] b = "<html><head><meta charset=\"UTF-8\"></head><body><div><u>ü</u>ü</div></body></html>".getBytes(StandardCharsets.UTF_8);

    	Document doc = Jsoup.parse(new ByteArrayInputStream(b), null, "");
    	assertFalse( doc.outerHtml().contains("\u0000") );
    }

    @Test
    public void supportsZippedUTF8BOM() throws IOException {
        File in = getFile("/bomtests/bom_utf8.html.gz");
        Document doc = Jsoup.parse(in, null, "http://example.com");
        assertEquals("OK", doc.head().select("title").text());
        assertEquals("There is a UTF8 BOM at the top (before the XML decl). If not read correctly, will look like a non-joining space.", doc.body().text());
    }

    @Test
    public void streamerSupportsZippedUTF8BOM() throws IOException {
        Path in = getFile("/bomtests/bom_utf8.html.gz").toPath();
        Document doc = DataUtil.streamParser(in, null, "http://example.com", Parser.htmlParser()).complete();
        assertEquals("OK", doc.head().select("title").text());
        assertEquals("There is a UTF8 BOM at the top (before the XML decl). If not read correctly, will look like a non-joining space.", doc.body().text());
    }

    @Test
    public void supportsXmlCharsetDeclaration() throws IOException {
        String encoding = "iso-8859-1";
        InputStream soup = new ByteArrayInputStream((
                "<?xml version=\"1.0\" encoding=\"iso-8859-1\"?>" +
                        "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Strict//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-strict.dtd\">" +
                        "<html xmlns=\"http://www.w3.org/1999/xhtml\" lang=\"en\" xml:lang=\"en\">Hellö Wörld!</html>"
        ).getBytes(Charset.forName(encoding)));

        Document doc = Jsoup.parse(soup, null, "");
        assertEquals("Hellö Wörld!", doc.body().text());
    }


    @Test
    public void loadsGzipFile() throws IOException {
        File in = getFile("/htmltests/gzip.html.gz");
        Document doc = Jsoup.parse(in, null);
        assertEquals("Gzip test", doc.title());
        assertEquals("This is a gzipped HTML file.", doc.selectFirst("p").text());
    }

    @Test
    public void loadsGzipPath() throws IOException {
        Path in = getPath("/htmltests/gzip.html.gz");
        Document doc = Jsoup.parse(in, null);
        assertEquals("Gzip test", doc.title());
        assertEquals("This is a gzipped HTML file.", doc.selectFirst("p").text());
    }

    @Test
    public void loadsZGzipFile() throws IOException {
        // compressed on win, with z suffix
        File in = getFile("/htmltests/gzip.html.z");
        Document doc = Jsoup.parse(in, null);
        assertEquals("Gzip test", doc.title());
        assertEquals("This is a gzipped HTML file.", doc.selectFirst("p").text());
    }

    @Test
    public void loadsZGzipPath() throws IOException {
        // compressed on win, with z suffix
        Path in = getPath("/htmltests/gzip.html.z");
        Document doc = Jsoup.parse(in, null);
        assertEquals("Gzip test", doc.title());
        assertEquals("This is a gzipped HTML file.", doc.selectFirst("p").text());
    }

    @Test
    public void handlesFakeGzipFile() throws IOException {
        File in = getFile("/htmltests/fake-gzip.html.gz");
        Document doc = Jsoup.parse(in, null);
        assertEquals("This is not gzipped", doc.title());
        assertEquals("And should still be readable.", doc.selectFirst("p").text());
    }

    @Test
    public void handlesFakeGzipPath() throws IOException {
        Path in = getPath("/htmltests/fake-gzip.html.gz");
        Document doc = Jsoup.parse(in, null);
        assertEquals("This is not gzipped", doc.title());
        assertEquals("And should still be readable.", doc.selectFirst("p").text());
    }

    // an input stream to give a range of output sizes, that changes on each read
    static class VaryingReadInputStream extends InputStream {
        final InputStream in;
        int stride = 0;

        VaryingReadInputStream(InputStream in) {
            this.in = in;
        }

        public int read() throws IOException {
            return in.read();
        }

        public int read(byte[] b) throws IOException {
            return in.read(b, 0, Math.min(b.length, ++stride));
        }

        public int read(byte[] b, int off, int len) throws IOException {
            return in.read(b, off, Math.min(len, ++stride));
        }
    }

    @Test
    void handlesChunkedInputStream() throws IOException {
        File inputFile = ParseTest.getFile("/htmltests/large.html");
        String input = ParseTest.getFileAsString(inputFile);
        VaryingReadInputStream stream = new VaryingReadInputStream(ParseTest.inputStreamFrom(input));

        Document expected = Jsoup.parse(input, "https://example.com");
        Document doc = Jsoup.parse(stream, null, "https://example.com");
        assertTrue(doc.hasSameValue(expected));
    }

    @Test
    void handlesUnlimitedRead() throws IOException {
        File inputFile = ParseTest.getFile("/htmltests/large.html");
        String input = ParseTest.getFileAsString(inputFile);
        VaryingReadInputStream stream = new VaryingReadInputStream(ParseTest.inputStreamFrom(input));

        ByteBuffer byteBuffer = DataUtil.readToByteBuffer(stream, 0);
        String read = new String(byteBuffer.array(), 0, byteBuffer.limit(), StandardCharsets.UTF_8);

        assertEquals(input, read);
    }

    @Test void controllableInputStreamAllowsNull() throws IOException {
        ControllableInputStream is = ControllableInputStream.wrap(null, 0);
        assertNotNull(is);
        assertTrue(is.baseReadFully());
        is.close();
    }

    @Test void streamParserSurrogateAcrossBuffer() throws IOException {
        // https://github.com/jhy/jsoup/issues/2353
        try (StreamParser parser = DataUtil.streamParser(ParseTest.getPath("/fuzztests/2353.html.gz"), DataUtil.UTF_8, "", Parser.htmlParser())) {
            Document doc = parser.complete();
            String html = doc.html();
            assertTrue(html.contains("Read-Fully!"));
        }
    }

    @Test void parseSurrogateAcrossBuffer() throws IOException {
        Document doc = Jsoup.parse(ParseTest.getPath("/fuzztests/2353.html.gz"));
        assertTrue(doc.html().contains("Read-Fully!"));
    }

    @Test
    void charsetSniffingCanReuseTruncatedPreParse() throws IOException {
        // #2448: when available() reports buffered bytes after the first read, the sniffed pre-parse may be reused while capped, leading to truncation

        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html><head><title>t</title></head><body><pre>");
        while (sb.length() < 6200) {
            sb.append("0123456789 abcdefghijklmnopqrstuvwxyz\n");
        }
        sb.append("</pre><main>list</main><hr></body></html>");
        String html = sb.toString();


        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        ControllableInputStream in = ControllableInputStream.wrap(new BufferedOnceAvailableStream(bytes), 0);

        DataUtil.CharsetDoc charsetDoc = DataUtil.detectCharset(in, null, "http://example.com/", Parser.htmlParser());
        Document doc = DataUtil.parseInputStream(charsetDoc, "http://example.com/", Parser.htmlParser());

        assertNotNull(doc.selectFirst("hr"), "hr should survive the sniff + full parse");
    }

    // delivers all bytes in the first read, then signals available()>0 once to trigger a second read and baseReadFully=true
    static final class BufferedOnceAvailableStream extends InputStream {
        private final byte[] data;
        private int pos = 0;
        private boolean extraSignal = true;

        BufferedOnceAvailableStream(byte[] data) {
            this.data = data;
        }

        @Override
        public int read(byte[] b, int off, int len) {
            if (pos >= data.length) return -1;
            int take = Math.min(len, data.length - pos);
            System.arraycopy(data, pos, b, off, take);
            pos += take;
            return take;
        }

        @Override
        public int read() {
            return pos < data.length ? (data[pos++] & 0xff) : -1;
        }

        @Override
        public int available() {
            if (pos < data.length)
                return data.length - pos;
            if (extraSignal) {
                extraSignal = false;
                return 1; // nudge SimpleBufferedInput.fill() to try another read
            }
            return 0;
        }
    }

    @Test
    void charsetSniffingIgnoresAdvisoryAvailableIOException() throws IOException {
        // https://github.com/jhy/jsoup/issues/2474
        // JDK 8's HttpURLConnection stream may throw from available() once the peer has closed the socket;
        // that advisory failure does not mean we can't still consume bytes already buffered or read to clean EOF.
        String html = "<!doctype html><html><head><title>One</title></head><body>Two</body></html>";
        byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
        InputStream stream = new FilterInputStream(new ByteArrayInputStream(bytes)) {
            @Override
            public int available() throws IOException {
                throw new IOException("Stream closed.");
            }
        };
        ControllableInputStream in = ControllableInputStream.wrap(stream, 0);

        Document doc = DataUtil.parseInputStream(in, null, "http://example.com/", Parser.htmlParser());

        assertEquals("One", doc.title());
        assertEquals("Two", doc.body().text());
    }

    static class FailingInput extends InputStream {
        final IOException failure = new IOException("test read failure");
        int closeCalls;

        @Override public int read() throws IOException {
            throw failure;
        }

        @Override public void close() {
            closeCalls++;
        }
    }

    @Test
    void closesInputStreamOnReadFailure() {
        FailingInput input = new FailingInput();

        IOException exception = assertThrows(IOException.class, () -> {
            Jsoup.parse(input, null, "");
        });

        assertSame(input.failure, exception);
        assertEquals(1, input.closeCalls);
    }

    static class TrackingInput extends ByteArrayInputStream {
        int closeCalls;

        TrackingInput(byte[] input) {
            super(input);
        }

        @Override public void close() {
            closeCalls++;
        }
    }

    @Test
    void closesInputStreamOnUnsupportedCharset() {
        TrackingInput input = new TrackingInput(new byte[] {65, 66, 67});

        assertThrows(UnsupportedCharsetException.class, () -> {
            Jsoup.parse(input, "x-jsoup-test-unknown", "");
        });

        assertEquals(1, input.closeCalls);
    }

    static class FailingCloseInput extends ByteArrayInputStream {
        int closeCalls;
        FailingCloseInput(byte[] input) {
            super(input);
        }

        final IOException exception = new IOException("Close Error");

        @Override
        public void close() throws IOException {
            closeCalls++;
            throw exception;
        }
    }

    @Test
    void failedCloseStreamThrowsException() {
        FailingCloseInput input = new FailingCloseInput(new byte[] {65, 66, 67});

        IOException exception = assertThrows(IOException.class, () -> {
            Jsoup.parse(input, null, "");
        });

        assertSame(input.exception, exception);
        assertEquals(1, input.closeCalls);
    }

    private static class FailingReadAndCloseInput extends InputStream {
        final IOException readFailure = new IOException("read failed");
        final IOException closeFailure = new IOException("close failed");
        int closeCalls;

        @Override public int read() throws IOException {
            throw readFailure;
        }

        @Override public void close() throws IOException {
            closeCalls++;
            throw closeFailure;
        }
    }

    @Test
    void failedReadAndCloseStreamSuppressesClose() {
        final FailingReadAndCloseInput input = new FailingReadAndCloseInput();

        IOException exception = assertThrows(IOException.class, () -> {
            Jsoup.parse(input, null, "");
        });

        Throwable[] suppressed = exception.getSuppressed();

        assertEquals(1, suppressed.length);
        assertSame(input.readFailure, exception);
        assertSame(input.closeFailure, suppressed[0]);
        assertEquals(1, input.closeCalls);
    }
}
