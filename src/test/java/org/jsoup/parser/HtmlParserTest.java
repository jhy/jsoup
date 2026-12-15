package org.jsoup.parser;

import org.jsoup.Jsoup;
import org.jsoup.TextUtil;
import org.jsoup.integration.ParseTest;
import org.jsoup.internal.StringUtil;
import org.jsoup.nodes.*;
import org.jsoup.safety.Safelist;
import org.jsoup.select.Elements;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.jsoup.parser.HtmlTreeBuilder.MaxFormattingElements;
import static org.jsoup.parser.HtmlTreeBuilder.MaxUsedFormattingElements;
import static org.jsoup.parser.ParseSettings.preserveCase;
import static org.jsoup.parser.Token.Tag.MaxAttributes;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the Parser
 *
 * @author Jonathan Hedley, jonathan@hedley.net
 */
public class HtmlParserTest {

    @Test public void parsesSimpleDocument() {
        String html = "<html><head><title>First!</title></head><body><p>First post! <img src=\"foo.png\" /></p></body></html>";
        Document doc = Jsoup.parse(html);
        // need a better way to verify these:
        Element p = doc.body().child(0);
        assertEquals("p", p.tagName());
        Element img = p.child(0);
        assertEquals("foo.png", img.attr("src"));
        assertEquals("img", img.tagName());
    }

    @Test public void parsesRoughAttributes() {
        String html = "<html><head><title>First!</title></head><body><p class=\"foo > bar\">First post! <img src=\"foo.png\" /></p></body></html>";
        Document doc = Jsoup.parse(html);

        // need a better way to verify these:
        Element p = doc.body().child(0);
        assertEquals("p", p.tagName());
        assertEquals("foo > bar", p.attr("class"));
    }

    @ParameterizedTest @MethodSource("dupeAttributeData")
    public void dropsDuplicateAttributes(String html, String expected) {
        Parser parser = Parser.htmlParser().setTrackErrors(10);
        Document doc = parser.parseInput(html, "");

        Element el = doc.expectFirst("body > *");
        assertEquals(expected, el.outerHtml()); // normalized names due to lower casing
        String tag = el.normalName();

        assertEquals(1, parser.getErrors().size());
        assertEquals("Dropped duplicate attribute(s) in tag [" + tag + "]", parser.getErrors().get(0).getErrorMessage());
    }

    private static Stream<Arguments> dupeAttributeData() {
        return Stream.of(
            Arguments.of("<p One=One ONE=Two Two=two one=Three One=Four two=Five>Text</p>", "<p one=\"One\" two=\"two\">Text</p>"),
            Arguments.of("<img One=One ONE=Two Two=two one=Three One=Four two=Five>", "<img one=\"One\" two=\"two\">"),
            Arguments.of("<form One=One ONE=Two Two=two one=Three One=Four two=Five></form>", "<form one=\"One\" two=\"two\"></form>")
        );
    }

    @Test public void retainsAttributesOfDifferentCaseIfSensitive() {
        String html = "<p One=One One=Two one=Three two=Four two=Five Two=Six>Text</p>";
        Parser parser = Parser.htmlParser().settings(preserveCase);
        Document doc = parser.parseInput(html, "");
        assertEquals("<p One=\"One\" one=\"Three\" two=\"Four\" Two=\"Six\">Text</p>", doc.selectFirst("p").outerHtml());
    }

    @Test public void parsesQuiteRoughAttributes() {
        String html = "<p =a>One<a <p>Something</p>Else";
        // this gets a <p> with attr '=a' and an <a tag with an attribute named '<p'; and then auto-recreated
        Document doc = Jsoup.parse(html);

        // =a is output as _a
        assertEquals("<p _a>One<a <p>Something</a></p><a <p>Else</a>", TextUtil.stripNewlines(doc.body().html()));
        Element p = doc.expectFirst("p");
        assertNotNull(p.attribute("=a"));

        doc = Jsoup.parse("<p .....>");
        assertEquals("<p .....></p>", doc.body().html());
    }

    @Test public void parsesComments() {
        String html = "<html><head></head><body><img src=foo><!-- <table><tr><td></table> --><p>Hello</p></body></html>";
        Document doc = Jsoup.parse(html);

        Element body = doc.body();
        Comment comment = (Comment) body.childNode(1); // comment should not be sub of img, as it's an empty tag
        assertEquals(" <table><tr><td></table> ", comment.getData());
        Element p = body.child(1);
        TextNode text = (TextNode) p.childNode(0);
        assertEquals("Hello", text.getWholeText());
    }

    @Test public void parsesUnterminatedComments() {
        String html = "<p>Hello<!-- <tr><td>";
        Document doc = Jsoup.parse(html);
        Element p = doc.getElementsByTag("p").get(0);
        assertEquals("Hello", p.text());
        TextNode text = (TextNode) p.childNode(0);
        assertEquals("Hello", text.getWholeText());
        Comment comment = (Comment) p.childNode(1);
        assertEquals(" <tr><td>", comment.getData());
    }

    @Test void allDashCommentsAreNotParseErrors() {
        // https://github.com/jhy/jsoup/issues/1667
        // <!-----> is not a parse error
        String html = "<!------>";
        Parser parser = Parser.htmlParser().setTrackErrors(10);
        Document doc = Jsoup.parse(html, parser);
        Comment comment = (Comment) doc.childNode(0);
        assertEquals("--", comment.getData());
        assertEquals(0, parser.getErrors().size());
    }

    @Test public void dropsUnterminatedTag() {
        // jsoup used to parse this to <p>, but whatwg, webkit will drop.
        String h1 = "<p";
        Document doc = Jsoup.parse(h1);
        assertEquals(0, doc.getElementsByTag("p").size());
        assertEquals("", doc.text());

        String h2 = "<div id=1<p id='2'";
        doc = Jsoup.parse(h2);
        assertEquals("", doc.text());
    }

    @ParameterizedTest @ValueSource(strings = {"<p id=", "<p id=foo", "<p id=\"foo", "<p id=\"foo\""})
    public void dropsUnterminatedAttribute(String html) {
        assertEquals(0, Jsoup.parse(html).body().childNodeSize());
    }

    @Test public void keepsTagWithMissingAttributeValue() {
        Element p = Jsoup.parse("<p id=>").expectFirst("p");
        assertTrue(p.hasAttr("id"));
        assertEquals("", p.attr("id"));
    }

    @Test public void parsesUnterminatedTextarea() {
        Document doc = Jsoup.parse("<body><p><textarea>one<p>two");
        Element t = doc.select("textarea").first();
        assertEquals("one<p>two", t.text());
        assertEquals(1, doc.select("p").size());
    }

    @Test public void parsesUnterminatedOption() {
        Document doc = Jsoup.parse("<body><p><select><option>One<option>Two</p><p>Three</p>");
        Elements options = doc.select("option");
        assertEquals(2, options.size());
        assertEquals("One", options.first().text());
        assertEquals("Two Three", options.last().text());
    }

    @Test void parsesSelectContentUsingInBodyRules() {
        Document doc = Jsoup.parse("<select><div>One</div><button>Two</button><datalist><option>Three</option></datalist></select>");
        Element select = doc.expectFirst("select");

        assertEquals("<div>One</div><button>Two</button><datalist><option>Three</option></datalist>",
            TextUtil.stripNewlines(select.html()));
    }

    @Test void hrClosesOpenOptionAndOptgroup() {
        Document doc = Jsoup.parse("<select><optgroup><option>One<hr>");

        assertEquals("<select><optgroup><option>One</option></optgroup><hr></select>",
            TextUtil.stripNewlines(doc.body().html()));
    }

    @Test void inputClosesOpenSelect() {
        Document doc = Jsoup.parse("<select><option>One<input>");

        assertEquals("<select><option>One</option></select><input>",
            TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void testSelectWithOption() {
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);
        Document document = parser.parseInput("<select><option>Option 1</option></select>", "http://jsoup.org");
        assertEquals(0, parser.getErrors().size());
    }

    @Test public void testSpaceAfterTag() {
        Document doc = Jsoup.parse("<div > <a name=\"top\"></a ><p id=1 >Hello</p></div>");
        assertEquals("<div><a name=\"top\"></a><p id=\"1\">Hello</p></div>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void createsDocumentStructure() {
        String html = "<meta name=keywords /><link rel=stylesheet /><title>jsoup</title><p>Hello world</p>";
        Document doc = Jsoup.parse(html);
        Element head = doc.head();
        Element body = doc.body();

        assertEquals(1, doc.children().size()); // root node: contains html node
        assertEquals(2, doc.child(0).children().size()); // html node: head and body
        assertEquals(3, head.children().size());
        assertEquals(1, body.children().size());

        assertEquals("keywords", head.getElementsByTag("meta").get(0).attr("name"));
        assertEquals(0, body.getElementsByTag("meta").size());
        assertEquals("jsoup", doc.title());
        assertEquals("Hello world", body.text());
        assertEquals("Hello world", body.children().get(0).text());
    }

    @Test public void createsStructureFromBodySnippet() {
        // the bar baz stuff naturally goes into the body, but the 'foo' goes into root, and the normalisation routine
        // needs to move into the start of the body
        String html = "foo <b>bar</b> baz";
        Document doc = Jsoup.parse(html);
        assertEquals("foo bar baz", doc.text());
    }

    @Test public void handlesEscapedData() {
        String html = "<div title='Surf &amp; Turf'>Reef &amp; Beef</div>";
        Document doc = Jsoup.parse(html);
        Element div = doc.getElementsByTag("div").get(0);

        assertEquals("Surf & Turf", div.attr("title"));
        assertEquals("Reef & Beef", div.text());
    }

    @Test public void handlesDataOnlyTags() {
        String t = "<style>font-family: bold</style>";
        List<Element> tels = Jsoup.parse(t).getElementsByTag("style");
        assertEquals("font-family: bold", tels.get(0).data());
        assertEquals("", tels.get(0).text());

        String s = "<p>Hello</p><script>obj.insert('<a rel=\"none\" />');\ni++;</script><p>There</p>";
        Document doc = Jsoup.parse(s);
        assertEquals("Hello There", doc.text());
        assertEquals("obj.insert('<a rel=\"none\" />');\ni++;", doc.data());
    }

    @Test public void handlesTextAfterData() {
        String h = "<html><body>pre <script>inner</script> aft</body></html>";
        Document doc = Jsoup.parse(h);
        assertEquals("<html><head></head><body>pre<script>inner</script>aft</body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test public void handlesTextArea() {
        Document doc = Jsoup.parse("<textarea>Hello</textarea>");
        Elements els = doc.select("textarea");
        assertEquals("Hello", els.text());
        assertEquals("Hello", els.val());
    }

    @Test public void preservesSpaceInTextArea() {
        // preserve because the tag is marked as preserve white space
        Document doc = Jsoup.parse("<textarea>\n\tOne\n\tTwo\n\tThree\n</textarea>");
        String expect = "One\n\tTwo\n\tThree"; // the leading and trailing spaces are dropped as a convenience to authors
        Element el = doc.expectFirst("textarea");
        assertEquals(expect, el.text());
        assertEquals(expect, el.val());
        assertEquals(expect, el.html());
        assertEquals("<textarea>\t" + expect + "\n</textarea>", el.outerHtml()); // the parser consumes only the initial LF
    }

    @Test public void preservesSpaceInScript() {
        // preserve because it's content is a data node
        Document doc = Jsoup.parse("<script>\nOne\n\tTwo\n\tThree\n</script>");
        String expect = "\nOne\n\tTwo\n\tThree\n";
        Element el = doc.select("script").first();
        assertEquals(expect, el.data());
        assertEquals("One\n\tTwo\n\tThree", el.html());
        assertEquals("<script>" + expect + "</script>", el.outerHtml());
    }

    @Test public void doesNotCreateImplicitLists() {
        // old jsoup used to wrap this in <ul>, but that's not to spec
        String h = "<li>Point one<li>Point two";
        Document doc = Jsoup.parse(h);
        Elements ol = doc.select("ul"); // should NOT have created a default ul.
        assertEquals(0, ol.size());
        Elements lis = doc.select("li");
        assertEquals(2, lis.size());
        assertEquals("body", lis.first().parent().tagName());

        // no fiddling with non-implicit lists
        String h2 = "<ol><li><p>Point the first<li><p>Point the second";
        Document doc2 = Jsoup.parse(h2);

        assertEquals(0, doc2.select("ul").size());
        assertEquals(1, doc2.select("ol").size());
        assertEquals(2, doc2.select("ol li").size());
        assertEquals(2, doc2.select("ol li p").size());
        assertEquals(1, doc2.select("ol li").get(0).children().size()); // one p in first li
    }

    @Test public void discardsNakedTds() {
        // jsoup used to make this into an implicit table; but browsers make it into a text run
        String h = "<td>Hello<td><p>There<p>now";
        Document doc = Jsoup.parse(h);
        assertEquals("Hello<p>There</p><p>now</p>", TextUtil.stripNewlines(doc.body().html()));
        // <tbody> is introduced if no implicitly creating table, but allows tr to be directly under table
    }

    @Test public void handlesNestedImplicitTable() {
        Document doc = Jsoup.parse("<table><td>1</td></tr> <td>2</td></tr> <td> <table><td>3</td> <td>4</td></table> <tr><td>5</table>");
        assertEquals("<table><tbody><tr><td>1</td></tr><tr><td>2</td></tr><tr><td><table><tbody><tr><td>3</td><td>4</td></tr></tbody></table></td></tr><tr><td>5</td></tr></tbody></table>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesWhatWgExpensesTableExample() {
        // http://www.whatwg.org/specs/web-apps/current-work/multipage/tabular-data.html#examples-0
        Document doc = Jsoup.parse("<table> <colgroup> <col> <colgroup> <col> <col> <col> <thead> <tr> <th> <th>2008 <th>2007 <th>2006 <tbody> <tr> <th scope=rowgroup> Research and development <td> $ 1,109 <td> $ 782 <td> $ 712 <tr> <th scope=row> Percentage of net sales <td> 3.4% <td> 3.3% <td> 3.7% <tbody> <tr> <th scope=rowgroup> Selling, general, and administrative <td> $ 3,761 <td> $ 2,963 <td> $ 2,433 <tr> <th scope=row> Percentage of net sales <td> 11.6% <td> 12.3% <td> 12.6% </table>");
        assertEquals("<table><colgroup><col></colgroup><colgroup><col><col><col></colgroup><thead><tr><th></th><th>2008</th><th>2007</th><th>2006</th></tr></thead><tbody><tr><th scope=\"rowgroup\">Research and development</th><td>$ 1,109</td><td>$ 782</td><td>$ 712</td></tr><tr><th scope=\"row\">Percentage of net sales</th><td>3.4%</td><td>3.3%</td><td>3.7%</td></tr></tbody><tbody><tr><th scope=\"rowgroup\">Selling, general, and administrative</th><td>$ 3,761</td><td>$ 2,963</td><td>$ 2,433</td></tr><tr><th scope=\"row\">Percentage of net sales</th><td>11.6%</td><td>12.3%</td><td>12.6%</td></tr></tbody></table>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesTbodyTable() {
        Document doc = Jsoup.parse("<html><head></head><body><table><tbody><tr><td>aaa</td><td>bbb</td></tr></tbody></table></body></html>");
        assertEquals("<table><tbody><tr><td>aaa</td><td>bbb</td></tr></tbody></table>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesImplicitCaptionClose() {
        Document doc = Jsoup.parse("<table><caption>A caption<td>One<td>Two");
        assertEquals("<table><caption>A caption</caption><tbody><tr><td>One</td><td>Two</td></tr></tbody></table>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void noTableDirectInTable() {
        Document doc = Jsoup.parse("<table> <td>One <td><table><td>Two</table> <table><td>Three");
        assertEquals("<table><tbody><tr><td>One</td><td><table><tbody><tr><td>Two</td></tr></tbody></table><table><tbody><tr><td>Three</td></tr></tbody></table></td></tr></tbody></table>",
            TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void ignoresDupeEndTrTag() {
        Document doc = Jsoup.parse("<table><tr><td>One</td><td><table><tr><td>Two</td></tr></tr></table></td><td>Three</td></tr></table>"); // two </tr></tr>, must ignore or will close table
        assertEquals("<table><tbody><tr><td>One</td><td><table><tbody><tr><td>Two</td></tr></tbody></table></td><td>Three</td></tr></tbody></table>",
            TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesBaseTags() {
        // only listen to the first base href
        String h = "<a href=1>#</a><base href='/2/'><a href='3'>#</a><base href='http://bar'><a href=/4>#</a>";
        Document doc = Jsoup.parse(h, "http://foo/");
        assertEquals("http://foo/2/", doc.baseUri()); // gets set once, so doc and descendants have first only

        Elements anchors = doc.getElementsByTag("a");
        assertEquals(3, anchors.size());

        assertEquals("http://foo/2/", anchors.get(0).baseUri());
        assertEquals("http://foo/2/", anchors.get(1).baseUri());
        assertEquals("http://foo/2/", anchors.get(2).baseUri());

        assertEquals("http://foo/2/1", anchors.get(0).absUrl("href"));
        assertEquals("http://foo/2/3", anchors.get(1).absUrl("href"));
        assertEquals("http://foo/4", anchors.get(2).absUrl("href"));
    }

    @Test public void handlesProtocolRelativeUrl() {
        String base = "https://example.com/";
        String html = "<img src='//example.net/img.jpg'>";
        Document doc = Jsoup.parse(html, base);
        Element el = doc.select("img").first();
        assertEquals("https://example.net/img.jpg", el.absUrl("src"));
    }

    @Test public void handlesCdataAsBogusCommentInHtml() {
        String h = "<div id=1><![CDATA[<html>\n <foo><&amp;]]></div>";
        Parser parser = Parser.htmlParser().setTrackErrors(1);
        Document doc = Jsoup.parse(h, "", parser);
        Element div = doc.expectFirst("#1");

        Comment comment = assertInstanceOf(Comment.class, div.childNode(0));
        assertEquals("[CDATA[<html", comment.getData()); // closes at the first '>'
        Element foo = div.expectFirst("foo"); // remaining source continues as HTML
        assertEquals("<&]]>", foo.text());

        // reports after the recognized CDATA opener
        assertEquals(1, parser.getErrors().size());
        ParseError error = parser.getErrors().get(0);
        assertEquals(h.indexOf("<html>"), error.getPosition());
        assertEquals("1:20", error.getCursorPos());
    }

    @Test void cdataParsingDependsOnNamespaceAndParser() {
        String htmlInput =
            "<div id=html><![CDATA[Html > tail]]></div>" +
            "<svg><![CDATA[Svg > data]]><foreignObject><![CDATA[Integrated SVG > data]]>" +
            "<p><![CDATA[Foreign HTML > tail]]></p></foreignObject>" +
            "<g><![CDATA[Nested SVG > data]]></g></svg>" +
            "<math><![CDATA[Math > data]]></math>";
        Document html = Jsoup.parse(htmlInput);

        // in the HTML namespace this is a bogus comment, which closes at the first '>'
        Element div = html.expectFirst("#html");
        Comment comment = assertInstanceOf(Comment.class, div.childNode(0));
        assertEquals("[CDATA[Html ", comment.getData());
        assertEquals(" tail]]>", assertInstanceOf(TextNode.class, div.childNode(1)).getWholeText());

        // foreign content recognizes CDATA, including after returning from an HTML integration point
        Element svg = html.expectFirst("svg");
        assertEquals("Svg > data", assertInstanceOf(CDataNode.class, svg.childNode(0)).getWholeText());
        Element nestedSvg = svg.expectFirst("g");
        assertEquals(Parser.NamespaceSvg, nestedSvg.tag().namespace());
        assertEquals("Nested SVG > data",
            assertInstanceOf(CDataNode.class, nestedSvg.childNode(0)).getWholeText());
        Element math = html.expectFirst("math");
        assertEquals(Parser.NamespaceMathml, math.tag().namespace());
        assertEquals("Math > data", assertInstanceOf(CDataNode.class, math.childNode(0)).getWholeText());

        // direct content uses the SVG namespace, while HTML children return to bogus comment parsing
        Element foreignObject = svg.expectFirst("foreignObject");
        assertEquals("Integrated SVG > data",
            assertInstanceOf(CDataNode.class, foreignObject.childNode(0)).getWholeText());
        Element foreignHtml = foreignObject.expectFirst("p");
        assertEquals(Parser.NamespaceHtml, foreignHtml.tag().namespace());
        Comment foreignComment = assertInstanceOf(Comment.class, foreignHtml.childNode(0));
        assertEquals("[CDATA[Foreign HTML ", foreignComment.getData());
        assertEquals(" tail]]>",
            assertInstanceOf(TextNode.class, foreignHtml.childNode(1)).getWholeText());

        // the XML parser recognizes CDATA even when the element is in the HTML namespace
        String xmlInput = String.format(
            "<p xmlns='%s'><![CDATA[Nine > Ten]]></p>", Parser.NamespaceHtml);
        Document xml = Jsoup.parse(xmlInput, "", Parser.xmlParser());
        assertEquals(Parser.NamespaceHtml, xml.expectFirst("p").tag().namespace());
        assertEquals("Nine > Ten",
            assertInstanceOf(CDataNode.class, xml.expectFirst("p").childNode(0)).getWholeText());
    }

    @Test void fragmentParsingUsesContextNamespace() {
        String fragment = "<![CDATA[One > Two]]><child />";

        Element html = Jsoup.parse("<div></div>").expectFirst("div");
        html.html(fragment);
        Comment comment = assertInstanceOf(Comment.class, html.childNode(0));
        assertEquals("[CDATA[One ", comment.getData());
        assertEquals(" Two]]>", assertInstanceOf(TextNode.class, html.childNode(1)).getWholeText());
        assertEquals(Parser.NamespaceHtml, html.expectFirst("child").tag().namespace());
        assertEquals(3, html.childNodeSize());

        Element svg = Jsoup.parse("<svg></svg>").expectFirst("svg");
        svg.html(fragment);
        assertEquals("One > Two",
            assertInstanceOf(CDataNode.class, svg.childNode(0)).getWholeText());
        assertEquals(Parser.NamespaceSvg, svg.expectFirst("child").tag().namespace());
        assertEquals(2, svg.childNodeSize());

        Element math = Jsoup.parse("<math></math>").expectFirst("math");
        math.html(fragment);
        assertEquals("One > Two",
            assertInstanceOf(CDataNode.class, math.childNode(0)).getWholeText());
        assertEquals(Parser.NamespaceMathml, math.expectFirst("child").tag().namespace());
        assertEquals(2, math.childNodeSize());

        Document xmlDoc = Jsoup.parse("<root />", "", Parser.xmlParser());
        Element xml = xmlDoc.expectFirst("root");
        xml.html(fragment);
        assertEquals("One > Two",
            assertInstanceOf(CDataNode.class, xml.childNode(0)).getWholeText());
        assertEquals(Parser.NamespaceXml, xml.expectFirst("child").tag().namespace());
        assertEquals(2, xml.childNodeSize());
    }

    @Test void fragmentParsingPreservesHtmlIntegrationPoints() {
        Document doc = Jsoup.parse(
            "<svg><foreignObject></foreignObject></svg>" +
            "<math><annotation-xml encoding=text/html></annotation-xml></math>");

        Element foreignObject = doc.expectFirst("foreignObject");
        foreignObject.html("<section />");
        assertEquals(1, foreignObject.childNodeSize());
        assertEquals(Parser.NamespaceHtml, foreignObject.expectFirst("section").tag().namespace());

        Element annotation = doc.expectFirst("annotation-xml");
        annotation.html("<section />");
        assertEquals(1, annotation.childNodeSize());
        assertEquals(Parser.NamespaceHtml, annotation.expectFirst("section").tag().namespace());
    }

    @Test void fragmentTokeniserStateUsesContextNamespace() {
        Document doc = Jsoup.parse(
            "<svg><noscript id=n></noscript><plaintext id=p></plaintext><script id=ss></script></svg>" +
            "<math><script id=s></script></math>");

        Element svgNoscript = doc.expectFirst("#n");
        svgNoscript.html("<child></child>");
        Element noscriptChild = assertInstanceOf(Element.class, svgNoscript.childNode(0));
        assertEquals(Parser.NamespaceSvg, noscriptChild.tag().namespace());
        assertEquals(1, svgNoscript.childNodeSize());

        Element svgPlaintext = doc.expectFirst("#p");
        svgPlaintext.html("<child></child>");
        Element plaintextChild = assertInstanceOf(Element.class, svgPlaintext.childNode(0));
        assertEquals(Parser.NamespaceSvg, plaintextChild.tag().namespace());
        assertEquals(1, svgPlaintext.childNodeSize());

        Element svgScript = doc.expectFirst("#ss");
        svgScript.html("<child></child>");
        Element svgScriptChild = assertInstanceOf(Element.class, svgScript.childNode(0));
        assertEquals(Parser.NamespaceSvg, svgScriptChild.tag().namespace());
        assertEquals(1, svgScript.childNodeSize());

        Element mathScript = doc.expectFirst("#s");
        mathScript.html("<child></child>");
        Element scriptChild = assertInstanceOf(Element.class, mathScript.childNode(0));
        assertEquals(Parser.NamespaceMathml, scriptChild.tag().namespace());
        assertEquals(1, mathScript.childNodeSize());

        Element htmlScript = Jsoup.parse("<script></script>").expectFirst("script");
        htmlScript.html("<child></child>");
        DataNode scriptData = assertInstanceOf(DataNode.class, htmlScript.childNode(0));
        assertEquals("<child></child>", scriptData.getWholeData());
        assertEquals(1, htmlScript.childNodeSize());
    }

    @Test public void roundTripsCdata() {
        String h = "<svg id=1><![CDATA[\n<html>\n <foo><&amp;]]></svg>";
        Document doc = Jsoup.parse(h);
        Element svg = doc.expectFirst("#1");
        assertEquals("<html>\n <foo><&amp;", svg.text());
        assertEquals(0, svg.children().size());
        assertEquals(1, svg.childNodeSize()); // no elements, one text node

        assertEquals("<svg id=\"1\"><![CDATA[\n<html>\n <foo><&amp;]]></svg>", svg.outerHtml());

        CDataNode cdata = assertInstanceOf(CDataNode.class, svg.textNodes().get(0));
        assertEquals("\n<html>\n <foo><&amp;", cdata.text());
    }

    @Test public void handlesCdataAcrossBuffer() {
        StringBuilder sb = new StringBuilder();
        while (sb.length() <= CharacterReader.BufferSize) {
            sb.append("A suitable amount of CData.\n");
        }
        String cdata = sb.toString();
        String h = "<svg><![CDATA[" + cdata + "]]></svg>";
        Document doc = Jsoup.parse(h);
        Element svg = doc.expectFirst("svg");

        CDataNode node = assertInstanceOf(CDataNode.class, svg.childNode(0));
        assertEquals(cdata, node.text());
    }

    @Test public void handlesCdataInScript() {
        String html = "<script type=\"text/javascript\">//<![CDATA[\n\n  foo();\n//]]></script>";
        Document doc = Jsoup.parse(html);

        String data = "//<![CDATA[\n\n  foo();\n//]]>";
        Element script = doc.selectFirst("script");
        assertEquals("", script.text()); // won't be parsed as cdata because in script data section
        assertEquals(data, script.data());
        assertEquals(html, script.outerHtml());

        DataNode dataNode = (DataNode) script.childNode(0);
        assertEquals(data, dataNode.getWholeData());
        // see - not a cdata node, because in script. contrast with XmlTreeBuilder - will be cdata.
    }

    @Test public void handlesUnclosedBogusCommentAtEOF() {
        // https://github.com/jhy/jsoup/issues/349 would crash, as character reader would try to seek past EOF
        String h = "<![CDATA[]]";
        Document doc = Jsoup.parse(h);
        Comment comment = assertInstanceOf(Comment.class, doc.childNode(0));
        assertEquals("[CDATA[]]", comment.getData());
    }

    @Test public void handleCDataInText() {
        String h = "<svg><text>One <![CDATA[Two <&]]> Three</text></svg>";
        Document doc = Jsoup.parse(h);
        Element text = doc.expectFirst("text");

        List<Node> nodes = text.childNodes();
        assertEquals("One ", ((TextNode) nodes.get(0)).getWholeText());
        assertEquals("Two <&", ((TextNode) nodes.get(1)).getWholeText());
        assertEquals("Two <&", ((CDataNode) nodes.get(1)).getWholeText());
        assertEquals(" Three", ((TextNode) nodes.get(2)).getWholeText());

        assertEquals("<text>One <![CDATA[Two <&]]> Three</text>", text.outerHtml());
    }

    @Test public void cdataNodesAreTextNodes() {
        String h = "<svg><text>One <![CDATA[ Two <& ]]> Three</text></svg>";
        Document doc = Jsoup.parse(h);
        Element text = doc.expectFirst("text");

        List<TextNode> nodes = text.textNodes();
        assertEquals("One ", nodes.get(0).text());
        assertEquals(" Two <& ", nodes.get(1).text());
        assertEquals(" Three", nodes.get(2).text());
    }

    @Test public void handlesInvalidStartTags() {
        String h = "<div>Hello < There <&amp;></div>"; // parse to <div {#text=Hello < There <&>}>
        Document doc = Jsoup.parse(h);
        assertEquals("Hello < There <&>", doc.select("div").first().text());
    }

    @Test public void handlesUnknownTags() {
        String h = "<div><foo title=bar>Hello<foo title=qux>there</foo></div>";
        Document doc = Jsoup.parse(h);
        Elements foos = doc.select("foo");
        assertEquals(2, foos.size());
        assertEquals("bar", foos.first().attr("title"));
        assertEquals("qux", foos.last().attr("title"));
        assertEquals("there", foos.last().text());
    }

    @Test public void unknownTagsReconstructFormattingElements() {
        Document doc = Jsoup.parse("<p><b></p><foo>");
        assertEquals("<p><b></b></p><b><foo></foo></b>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesUnknownInlineTags() {
        String h = "<p><cust>Test</cust></p><p><cust><cust>Test</cust></cust></p>";
        Document doc = Jsoup.parseBodyFragment(h);
        String out = doc.body().html();
        assertEquals(h, TextUtil.stripNewlines(out));
    }

    @Test public void parsesBodyFragment() {
        String h = "<!-- comment --><p><a href='foo'>One</a></p>";
        Document doc = Jsoup.parseBodyFragment(h, "http://example.com");
        assertEquals("<body><!-- comment --><p><a href=\"foo\">One</a></p></body>", TextUtil.stripNewlines(doc.body().outerHtml()));
        assertEquals("http://example.com/foo", doc.select("a").first().absUrl("href"));
    }

    @Test public void parseBodyIsIndexNoAttributes() {
        // https://github.com/jhy/jsoup/issues/1404
        String expectedHtml = "<isindex></isindex>";
        Document doc = Jsoup.parse("<isindex>");
        assertEquals(expectedHtml, doc.body().html());

        doc = Jsoup.parseBodyFragment("<isindex>");
        assertEquals(expectedHtml, doc.body().html());

        doc = Jsoup.parseBodyFragment("<table><input></table>");
        assertEquals("<input>\n<table></table>", doc.body().html());
    }

    @Test public void siblingIndexFromFragment() {
        Document doc = Jsoup.parseBodyFragment("<table><input></table>");
        Element input = doc.expectFirst("input");
        Element table = doc.expectFirst("table");
        assertEquals(0, input.siblingIndex());
        assertEquals(1, table.siblingIndex());
    }

    @Test public void siblingIndexFromParse() {
        Document doc = Jsoup.parse("<table><input></table>");
        Element input = doc.expectFirst("input");
        Element table = doc.expectFirst("table");
        assertEquals(0, input.siblingIndex());
        assertEquals(1, table.siblingIndex());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void repeatedFosterInsertionPreservesSiblingOrder(boolean fragment) {
        int count = 1000;
        StringBuilder html = new StringBuilder("<table>");
        for (int i = 0; i < count; i++)
            html.append("<input id=").append(i).append('>');
        html.append("</table>");
        Document doc = fragment ? Jsoup.parseBodyFragment(html.toString()) : Jsoup.parse(html.toString());
        Element body = doc.body();
        assertEquals(count + 1, body.childNodeSize());
        for (int i = 0; i < count; i++) {
            Node input = body.childNode(i);
            assertEquals("input", input.nodeName());
            assertEquals(String.valueOf(i), input.attr("id"));
            assertSame(body, input.parent());
            assertEquals(i, input.siblingIndex());
            assertSame(body.childNode(i + 1), input.nextSibling());
        }
        Node table = body.childNode(count);
        assertEquals("table", table.nodeName());
        assertSame(body, table.parent());
        assertEquals(count, table.siblingIndex());
        assertSame(body.childNode(count - 1), table.previousSibling());
        assertNull(table.nextSibling());
    }

    @Test public void handlesUnknownNamespaceTags() {
        String h = "<foo:bar id='1' /><abc:def id=2>Foo<p>Hello</p></abc:def><foo:bar>There</foo:bar>";
        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf("foo:bar", Parser.NamespaceHtml).set(Tag.SelfClose);
        Document doc = Jsoup.parse(h, parser);
        assertEquals("<foo:bar id=\"1\"></foo:bar><abc:def id=\"2\">Foo<p>Hello</p></abc:def><foo:bar>There</foo:bar>", TextUtil.stripNewlines(doc.body().html()));
    }

    // we used to allow self-closing for any tag in html, but spec no longer allows
    @Test public void handlesKnownEmptyBlocks() {
        // by default, self-closing flag has no impact (see detailed tests for self-closing below)
        String h = "<div id='1' /><script src='/foo'></script><div id=2><img /><img></div><a id=3 /><i /><foo /><foo>One</foo> <hr /> hr text <hr> hr text two";
        Document doc = Jsoup.parse(h);
        assertEquals("<div id=\"1\"><script src=\"/foo\"></script><div id=\"2\"><img><img></div><a id=\"3\"><i><foo><foo>One</foo><hr>hr text<hr>hr text two</foo></i></a></div>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesEmptyNoFrames() {
        // can modify parser to allow self closing
        String h = "<html><head><noframes /><meta name=foo></head><body>One</body></html>";
        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf("noframes", Parser.NamespaceHtml).set(Tag.SelfClose);
        Document doc = Jsoup.parse(h, parser);
        assertEquals("<html><head><noframes></noframes><meta name=\"foo\"></head><body>One</body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test public void handlesKnownEmptyStyle() {
        String h = "<html><head><style /><meta name=foo></head><body>One</body></html>";
        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf("style", Parser.NamespaceHtml).set(Tag.SelfClose);
        Document doc = Jsoup.parse(h, parser);
        assertEquals("<html><head><style></style><meta name=\"foo\"></head><body>One</body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test public void handlesKnownEmptyTitle() {
        String h = "<html><head><title /><meta name=foo></head><body>One</body></html>";
        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf("title", Parser.NamespaceHtml).set(Tag.SelfClose);
        Document doc = Jsoup.parse(h, parser);
        assertEquals("<html><head><title></title><meta name=\"foo\"></head><body>One</body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test public void handlesKnownEmptyIframe() {
        String h = "<p>One</p><iframe id=1 /><p>Two";
        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf("iframe", Parser.NamespaceHtml).set(Tag.SelfClose);
        Document doc = Jsoup.parse(h, parser);
        assertEquals("<html><head></head><body><p>One</p><iframe id=\"1\"></iframe><p>Two</p></body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test public void handlesSolidusAtAttributeEnd() {
        // this test makes sure [<a href=/>link</a>] is parsed as [<a href="/">link</a>], not [<a href="" /><a>link</a>]
        String h = "<a href=/>link</a>";
        Document doc = Jsoup.parse(h);
        assertEquals("<a href=\"/\">link</a>", doc.body().html());
    }

    @Test public void handlesMultiClosingBody() {
        String h = "<body><p>Hello</body><p>there</p></body></body></html><p>now";
        Document doc = Jsoup.parse(h);
        assertEquals(3, doc.select("p").size());
        assertEquals(3, doc.body().children().size());
    }

    @Test public void handlesUnclosedDefinitionLists() {
        // jsoup used to create a <dl>, but that's not to spec
        String h = "<dt>Foo<dd>Bar<dt>Qux<dd>Zug";
        Document doc = Jsoup.parse(h);
        assertEquals(0, doc.select("dl").size()); // no auto dl
        assertEquals(4, doc.select("dt, dd").size());
        Elements dts = doc.select("dt");
        assertEquals(2, dts.size());
        assertEquals("Zug", dts.get(1).nextElementSibling().text());
    }

    @Test public void handlesBlocksInDefinitions() {
        // per the spec, dt and dd are inline, but in practise are block
        String h = "<dl><dt><div id=1>Term</div></dt><dd><div id=2>Def</div></dd></dl>";
        Document doc = Jsoup.parse(h);
        assertEquals("dt", doc.select("#1").first().parent().tagName());
        assertEquals("dd", doc.select("#2").first().parent().tagName());
        assertEquals("<dl><dt><div id=\"1\">Term</div></dt><dd><div id=\"2\">Def</div></dd></dl>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesFrames() {
        String h = "<html><head><script></script><noscript></noscript></head><frameset><frame src=foo></frame><frame src=foo></frameset></html>";
        Document doc = Jsoup.parse(h);
        assertEquals("<html><head><script></script><noscript></noscript></head><frameset><frame src=\"foo\"><frame src=\"foo\"></frameset></html>",
            TextUtil.stripNewlines(doc.html()));
        // no body auto vivification
    }

    @Test void ignoresFramesetAfterSpanInFragments() {
        for (String context : new String[]{"body", "div"}) {
            List<Node> nodes = Parser.htmlParser().parseFragmentInput("<span><frameset>", new Element(context), "");
            assertEquals(1, nodes.size(), context);
            assertEquals("span", (nodes.get(0)).normalName(), context);
        }

        List<Node> htmlNodes = Parser.htmlParser().parseFragmentInput("<frameset><span>", new Element("html"), "");
        assertEquals(2, htmlNodes.size());
        assertEquals("head", (htmlNodes.get(0)).normalName());
        assertEquals("frameset", (htmlNodes.get(1)).normalName());
    }

    @Test void retainsWhitespaceFromMixedFramesetText() {
        // in and after a frameset, the parser inserts ASCII whitespace and ignores the remaining characters
        Document doc = Jsoup.parse("<!doctype html><frameset> te st</frameset> te st");
        doc.outputSettings().prettyPrint(false);

        Element frameset = doc.expectFirst("frameset");
        assertEquals("  ", frameset.wholeText());
        TextNode afterFrameset = assertInstanceOf(TextNode.class, frameset.nextSibling());
        assertEquals("  ", afterFrameset.getWholeText());
        assertEquals("<!doctype html><html><head></head><frameset>  </frameset>  </html>", doc.outerHtml());
    }

    @Test public void ignoresContentAfterFrameset() {
        String h = "<html><head><title>One</title></head><frameset><frame /><frame /></frameset><table></table></html>";
        Document doc = Jsoup.parse(h);
        assertEquals("<html><head><title>One</title></head><frameset><frame><frame></frameset></html>", TextUtil.stripNewlines(doc.html()));
        // no body, no table. No crash!
    }

    @Test void placesCommentsAfterFrameset() {
        String html = "<html><head></head><frameset><frame></frameset><!--after frameset--></html><!--after html-->";
        Document doc = Jsoup.parse(html);
        doc.outputSettings().prettyPrint(false);

        Element htmlEl = doc.expectFirst("html");
        Comment afterFrameset = assertInstanceOf(Comment.class, htmlEl.childNode(2));
        Comment afterHtml = assertInstanceOf(Comment.class, doc.childNode(1));
        assertSame(htmlEl, afterFrameset.parent());
        assertSame(doc, afterHtml.parent());
        assertEquals(html, doc.outerHtml());
    }

    @Test public void handlesJavadocFont() {
        String h = "<TD BGCOLOR=\"#EEEEFF\" CLASS=\"NavBarCell1\">    <A HREF=\"deprecated-list.html\"><FONT CLASS=\"NavBarFont1\"><B>Deprecated</B></FONT></A>&nbsp;</TD>";
        Document doc = Jsoup.parse(h);
        Element a = doc.select("a").first();
        assertEquals("Deprecated", a.text());
        assertEquals("font", a.child(0).tagName());
        assertEquals("b", a.child(0).child(0).tagName());
    }

    @Test public void handlesBaseWithoutHref() {
        String h = "<head><base target='_blank'></head><body><a href=/foo>Test</a></body>";
        Document doc = Jsoup.parse(h, "http://example.com/");
        Element a = doc.select("a").first();
        assertEquals("/foo", a.attr("href"));
        assertEquals("http://example.com/foo", a.attr("abs:href"));
    }

    @Test public void normalisesDocument() {
        String h = "<!doctype html>One<html>Two<head>Three<link></head>Four<body>Five </body>Six </html>Seven ";
        Document doc = Jsoup.parse(h);
        assertEquals("<!doctype html><html><head></head><body>OneTwoThree<link>FourFive Six Seven</body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void normalisesEmptyDocument() {
        Document doc = Jsoup.parse("");
        assertEquals("<html><head></head><body></body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test public void normalisesHeadlessBody() {
        Document doc = Jsoup.parse("<html><body><span class=\"foo\">bar</span>");
        assertEquals("<html><head></head><body><span class=\"foo\">bar</span></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void normalisedBodyAfterContent() {
        Document doc = Jsoup.parse("<font face=Arial><body class=name><div>One</div></body></font>");
        assertEquals("<html><head></head><body class=\"name\"><font face=\"Arial\"><div>One</div></font></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void findsCharsetInMalformedMeta() {
        String h = "<meta http-equiv=Content-Type content=text/html; charset=gb2312>";
        // example cited for reason of html5's <meta charset> element
        Document doc = Jsoup.parse(h);
        assertEquals("gb2312", doc.select("meta").attr("charset"));
    }

    @Test public void testHgroup() {
        // jsoup used to not allow hgroup in h{n}, but that's not in spec, and browsers are OK
        Document doc = Jsoup.parse("<h1>Hello <h2>There <hgroup><h1>Another<h2>headline</hgroup> <hgroup><h1>More</h1><p>stuff</p></hgroup>");
        assertEquals("<h1>Hello</h1><h2>There<hgroup><h1>Another</h1><h2>headline</h2></hgroup><hgroup><h1>More</h1><p>stuff</p></hgroup></h2>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void testRelaxedTags() {
        Document doc = Jsoup.parse("<abc_def id=1>Hello</abc_def> <abc-def>There</abc-def>");
        assertEquals("<abc_def id=\"1\">Hello</abc_def> <abc-def>There</abc-def>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void testHeaderContents() {
        // h* tags (h1 .. h9) in browsers can handle any internal content other than other h*. which is not per any
        // spec, which defines them as containing phrasing content only. so, reality over theory.
        Document doc = Jsoup.parse("<h1>Hello <div>There</div> now</h1> <h2>More <h3>Content</h3></h2>");
        assertEquals("<h1>Hello<div>There</div>now</h1><h2>More</h2><h3>Content</h3>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void testSpanContents() {
        // like h1 tags, the spec says SPAN is phrasing only, but browsers and publisher treat span as a block tag
        Document doc = Jsoup.parse("<span>Hello <div>there</div> <span>now</span></span>");
        assertEquals("<span>Hello <div>there</div> <span>now</span></span>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void parsesImageInNoscriptFallbackInHead() {
        Document doc = Jsoup.parse("<html><head><noscript><img src='foo'></noscript></head><body><p>Hello</p></body></html>");
        assertEquals("<html><head><noscript><img src=\"foo\"></noscript></head><body><p>Hello</p></body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test public void parsesNoscriptFallbackAsContainedDomInHead() {
        Document doc = Jsoup.parse("<head><noscript><p>head</p><img src=x><title>N</title></noscript><title>After</title></head><body>B</body>");
        assertEquals("<html><head><noscript><p>head</p><img src=\"x\"><title>N</title></noscript><title>After</title></head><body>B</body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptFallbackDoesNotCloseOuterHead() {
        Document doc = Jsoup.parse("<head><noscript></head><p>x</p></noscript><title>T</title></head><body>B</body>");
        assertEquals("<html><head><noscript><p>x</p></noscript><title>T</title></head><body>B</body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void parsesNoscriptFallbackAsPlainMarkupIsland() {
        Document doc = Jsoup.parse("<body><noscript><p>one<p>two<ul><li>a<li>b</ul></noscript>B</body>");
        assertEquals("<html><head></head><body><noscript><p>one<p>two<ul><li>a<li>b</li></li></ul></p></p></noscript>B</body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void encodedNoscriptFallbackRemainsText() {
        Document doc = Jsoup.parse("<body><noscript>&lt;p&gt;x&lt;/p&gt;</noscript></body>");
        assertEquals("<html><head></head><body><noscript>&lt;p&gt;x&lt;/p&gt;</noscript></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptFallbackUsesTextTokenization() {
        Document doc = Jsoup.parse("<noscript><script><p>x</p></script><title><i>t</i></title><title /></noscript><p>after</p>");
        Element script = doc.expectFirst("noscript script");
        Elements titles = doc.select("noscript title");

        assertEquals("<p>x</p>", script.data());
        assertNull(script.selectFirst("p"));
        assertEquals("&lt;i&gt;t&lt;/i&gt;", titles.get(0).html());
        assertEquals("", titles.get(1).html());
        assertEquals("after", doc.expectFirst("body > p").text());

        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf("x-data", Parser.NamespaceHtml).set(Tag.Data);
        Document custom = Jsoup.parse("<noscript><x-data><p>x</p></x-data></noscript>", "", parser);
        Element data = custom.expectFirst("x-data");
        assertEquals("<p>x</p>", data.data());
        assertNull(data.selectFirst("p"));
    }

    @Test public void unclosedTextElementUsesHtmlTokenizationInsideNoscript() {
        // script-data tokenization owns the apparent noscript end tag through EOF (effectively same as spec; unclosed rcdata will eat remaining content)
        Document doc = Jsoup.parse("<body><noscript><script>bad</noscript><p>after</p>");
        Element script = doc.expectFirst("noscript > script");

        assertEquals("bad</noscript><p>after</p>", script.data());
        assertNull(doc.selectFirst("p"));
    }

    @Test public void noscriptFallbackDoesNotEnterPlaintextMode() {
        Document doc = Jsoup.parse("<noscript><plaintext><p>x</p></noscript><p>after</p>");
        assertEquals("<html><head><noscript><plaintext><p>x</p></plaintext></noscript></head><body><p>after</p></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptFallbackHonoursTagSetVoids() {
        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf("fallback", Parser.NamespaceHtml).set(Tag.Void);

        Document doc = Jsoup.parse("<noscript><fallback><p>x</p></noscript>", "", parser);
        assertEquals("<html><head><noscript><fallback><p>x</p></noscript></head><body></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void doesNotEnterTableOrSelectModesInsideNoscript() {
        Document table = Jsoup.parse("<table><noscript><tr><td>x</td></tr></noscript></table>");
        assertEquals("<html><head></head><body><table><noscript><tr><td>x</td></tr></noscript></table></body></html>",
            TextUtil.stripNewlines(table.html()));

        Document select = Jsoup.parse("<select><noscript><option>x</option></noscript></select>");
        assertEquals("<html><head></head><body><select><noscript><option>x</option></noscript></select></body></html>",
            TextUtil.stripNewlines(select.html()));
    }

    @Test public void noscriptFragmentContextUsesIslandParsing() {
        Document doc = Jsoup.parse("<noscript></noscript>");
        Element noscript = doc.expectFirst("noscript");
        noscript.html("<table><tr><td>x</td></tr></table>");

        assertEquals("<table><tr><td>x</td></tr></table>", TextUtil.stripNewlines(noscript.html()));
    }

    @Test public void noscriptFragmentContextCannotBeClosedByInput() {
        // a synthetic fragment context is not part of the input, so its end tag cannot close the island:
        Document doc = Jsoup.parse("<noscript></noscript>");
        Element noscript = doc.expectFirst("noscript");
        noscript.html("<p>one</noscript><table><tr><td>x</td></tr></table>");

        assertEquals("<p>one<table><tr><td>x</td></tr></table></p>", TextUtil.stripNewlines(noscript.html()));
    }

    @Test public void nestedNoscriptCanCloseWithinFragmentContext() {
        // input-created noscript still closes normally above the synthetic context boundary:
        Document doc = Jsoup.parse("<noscript></noscript>");
        Element noscript = doc.expectFirst("noscript");
        noscript.html("<noscript><b>x</b></noscript><table><tr><td>y</td></tr></table>");

        assertEquals("<noscript><b>x</b></noscript><table><tr><td>y</td></tr></table>",
            TextUtil.stripNewlines(noscript.html()));
    }

    @Test public void treatsForeignContentAsPlainHtmlInsideNoscript() {
        Document doc = Jsoup.parse("<body><noscript><svg><path d='M0 0'></path><foreignObject><p>x</p></foreignObject></svg><p>y</p></noscript></body>");
        assertEquals("<html><head></head><body><noscript><svg><path d=\"M0 0\"></path><foreignobject><p>x</p></foreignobject></svg><p>y</p></noscript></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptFallbackEndTagInsideCommentIsNotAClose() {
        Document doc = Jsoup.parse("<noscript><!-- </noscript> --><p>x</p></noscript>");
        assertEquals("<html><head><noscript><!-- </noscript> --><p>x</p></noscript></head><body></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptFallbackEndTagInsideAttributeIsNotAClose() {
        Document doc = Jsoup.parse("<noscript><div data='</noscript>'>x</div></noscript>");
        assertEquals("<html><head><noscript><div data=\"&lt;/noscript&gt;\">x</div></noscript></head><body></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptReconstructsFormattingElementsInBody() {
        Document doc = Jsoup.parse("<p><b>one</p><noscript>two</noscript>");
        assertEquals("<p><b>one</b></p><b><noscript>two</noscript></b>",
            TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void noscriptFallbackContentBlocksFrameset() {
        Document doc = Jsoup.parse("<head></head><noscript><p>x</p></noscript><frameset><frame src=x></frameset>");
        assertEquals("<html><head></head><body><noscript><p>x</p></noscript></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void emptyNoscriptFallbackDoesNotBlockFrameset() {
        Document doc = Jsoup.parse("<head></head><noscript><!--x--></noscript><frameset><frame src=x></frameset>");
        assertEquals("<html><head></head><frameset><frame src=\"x\"></frameset></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptFallbackDoesNotMutateOuterFormattingElement() {
        Document doc = Jsoup.parse("<a href=1><noscript><a href=2>x</a></noscript>y</a>");
        assertEquals("<a href=\"1\"><noscript><a href=\"2\">x</a></noscript>y</a>",
            TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void noscriptFallbackTemplateDoesNotTrapParser() {
        Document doc = Jsoup.parse("<body><noscript><template><b>x</noscript><p>after</p>");
        assertEquals("<noscript><template><b>x</b></template></noscript><p>after</p>",
            TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void nestedNoscriptStartDoesNotCreateNestedIsland() {
        Document doc = Jsoup.parse("<noscript><noscript></noscript><p>body</p>");
        assertEquals("<html><head><noscript><noscript></noscript></noscript></head><body><p>body</p></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptFallbackDoesNotResetToOuterInsertionMode() {
        Document doc = Jsoup.parse("<head><noscript><select></select><p>x</p></noscript><title>T</title></head>");
        assertEquals("<html><head><noscript><select></select><p>x</p></noscript><title>T</title></head><body></body></html>",
            TextUtil.stripNewlines(doc.html()));
    }

    @Test public void noscriptFallbackDoesNotLeakFormPointer() {
        Document doc = Jsoup.parse("<head><noscript><form id=a><p>x</p></noscript></head><body><form id=b><input name=y></form></body>");
        assertNotNull(doc.selectFirst("noscript form#a"));
        assertNotNull(doc.selectFirst("body form#b"));
    }

    @Test public void nestedNoscriptFallbackDoesNotReparseRecursively() {
        StringBuilder html = new StringBuilder("<noscript>");
        for (int i = 0; i < 2000; i++)
            html.append("<noscript>");
        html.append("</noscript>");

        Parser parser = Parser.htmlParser().setMaxDepth(32);
        Document doc = assertDoesNotThrow(() -> Jsoup.parse(html.toString(), "", parser));
        assertEquals(2001, doc.select("noscript").size());
    }

    @Test public void noscriptFallbackUsesOuterParserBookkeeping() {
        Parser parser = Parser.htmlParser().setTrackErrors(10);
        Document doc = Jsoup.parse("<body>\n<noscript><x-noscript a=1 a=2>One</x-noscript></noscript>", "", parser);

        assertNotNull(doc.selectFirst("x-noscript"));
        assertNotNull(parser.tagSet().get("x-noscript", Parser.NamespaceHtml));
        assertEquals(1, parser.getErrors().size());
        assertErrorsContain("<2:31>: Dropped duplicate attribute(s) in tag [x-noscript]", parser.getErrors());
    }

    @Test public void testUnclosedNoscriptInHead() {
        // Was getting "EOF" in html output, because the #anythingElse handler was calling an undefined toString, so used object.toString.
        String[] strings = {"<noscript>", "<noscript>One"};
        for (String html : strings) {
            Document doc = Jsoup.parse(html);
            assertEquals(html + "</noscript>", TextUtil.stripNewlines(doc.head().html()));
        }
    }

    @Test public void testAFlowContents() {
        // html5 has <a> as either phrasing or block
        Document doc = Jsoup.parse("<a>Hello <div>there</div> <span>now</span></a>");
        assertEquals("<a>Hello \n <div>there</div> \n <span>now</span></a>", (doc.body().html()));
    }

    @Test public void testFontFlowContents() {
        // html5 has no definition of <font>; often used as flow
        Document doc = Jsoup.parse("<font>Hello <div>there</div> <span>now</span></font>");
        assertEquals("<font>Hello <div>there</div> <span>now</span></font>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesMisnestedTagsBI() {
        // whatwg: <b><i></b></i>
        String h = "<p>1<b>2<i>3</b>4</i>5</p>";
        Document doc = Jsoup.parse(h);
        assertEquals("<p>1<b>2<i>3</i></b><i>4</i>5</p>", doc.body().html());
        // adoption agency on </b>, reconstruction of formatters on 4.
    }

    @Test public void handlesMisnestedTagsBP() {
        //  whatwg: <b><p></b></p>
        String h = "<b>1<p>2</b>3</p>";
        Document doc = Jsoup.parse(h);
        assertEquals("<b>1</b>\n<p><b>2</b>3</p>", doc.body().html());
    }

    @ParameterizedTest @MethodSource("adoptionChildCounts")
    void adoptionPreservesChildOrder(int count, boolean fragment) {
        StringBuilder children = new StringBuilder();
        for (int i = 0; i < count; i++)
            children.append("<span id=\"s").append(i).append("\"></span>");
        String html = "<b><p>" + children + "</b>tail</p>";

        Document doc = fragment ? Jsoup.parseBodyFragment(html) : Jsoup.parse(html);

        doc.outputSettings().prettyPrint(false);
        assertEquals("<b></b><p><b>" + children + "</b>tail</p>", doc.body().html());
        Element paragraph = doc.body().child(1);
        Element replacement = paragraph.child(0);
        assertEquals(count, replacement.childNodeSize());
        for (int i = 0; i < count; i++) {
            Node child = replacement.childNode(i);
            assertEquals("s" + i, child.attr("id"));
            assertSame(replacement, child.parent());
            assertEquals(i, child.siblingIndex());
            assertSame(i == 0 ? null : replacement.childNode(i - 1), child.previousSibling());
            assertSame(i + 1 == count ? null : replacement.childNode(i + 1), child.nextSibling());
        }
        assertEquals("tail", paragraph.childNode(1).nodeValue());
    }

    static Stream<Arguments> adoptionChildCounts() {
        return Stream.of(0, 1, 1000).flatMap(count -> Stream.of(
            Arguments.of(count, false), Arguments.of(count, true)
        ));
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void adoptedFormControlsCanBeMovedOutsideForm(boolean fragment) {
        String html = "<b><form id=f><input name=x value=1></b></form>";
        Document doc = fragment ? Jsoup.parseBodyFragment(html) : Jsoup.parse(html);
        FormElement form = (FormElement) doc.expectFirst("form");
        Element input = doc.expectFirst("input");

        assertSame(form, input.parent().parent());
        assertEquals(1, form.elements().size());
        assertSame(input, form.elements().get(0));
        assertEquals("x=1", form.formData().get(0).toString());

        // adoption must clear the direct-child link, just as individual removal does
        doc.body().appendChild(input);
        assertTrue(form.elements().isEmpty());
        assertTrue(form.formData().isEmpty());
    }

    @Test void sourceTrackingHonorsFormattingElementLimit() {
        String input = "<p><b><b><b><b><p>x";
        Document doc = Parser.htmlParser().setTrackPosition(true).parseInput(input, "");

        assertEquals("<b><b><b><b></b></b></b></b>", doc.body().child(0).html());
        assertEquals("<b><b><b>x</b></b></b>", doc.body().child(1).html());
    }

    @ParameterizedTest(name = "fragment={0}, trackPosition={1}")
    @MethodSource("formattingParseModes")
    void adoptionRetainsOlderFormattingHistory(boolean fragment, boolean trackPosition) {
        StringBuilder input = new StringBuilder("<b id=outer>");
        for (int i = 0; i < MaxUsedFormattingElements; i++) input.append("<i x=").append(i).append('>');
        input.append("<p>X</b>Y");
        Document doc = parseFormattingInput(input.toString(), fragment, Parser.htmlParser().setTrackPosition(trackPosition));

        assertEquals("<b id=\"outer\">X</b>Y", doc.expectFirst("p").html());
        assertEquals(trackPosition, doc.expectFirst("p > b").sourceRange().isTracked());
    }

    @ParameterizedTest(name = "fragment={0}, trackPosition={1}")
    @MethodSource("formattingParseModes")
    void reconstructionRetainsOlderHistoryUntilOverflow(boolean fragment, boolean trackPosition) {
        // removing newer entries can expose one older than the reconstruction window
        for (int count : new int[]{MaxUsedFormattingElements, MaxFormattingElements - 1, MaxFormattingElements}) {
            StringBuilder input = new StringBuilder("<div><b id=old></div>");
            for (int i = 0; i < count; i++) input.append("<div><i x=").append(i).append("></div>");
            for (int i = 0; i < count; i++) input.append("</i>");
            input.append("Z<p>After</p>");
            Document doc = parseFormattingInput(input.toString(), fragment, Parser.htmlParser().setTrackPosition(trackPosition));

            assertEquals(count + 1, doc.body().getElementsByTag("div").size());
            if (count < MaxFormattingElements) {
                Element restored = doc.expectFirst("body > b:last-of-type");
                assertEquals("Z", restored.ownText());
                assertEquals("old", restored.id());
                if (trackPosition) assertEquals(5, restored.sourceRange().startPos());
            } else {
                assertEquals("Z", doc.body().childNode(count + 1).outerHtml());
                assertEquals("<p>After</p>", doc.body().lastChild().outerHtml());
            }
            assertEquals("After", doc.expectFirst("p").text());
        }
    }

    @ParameterizedTest(name = "fragment={0}, trackPosition={1}")
    @MethodSource("formattingParseModes")
    void limitsStaleFormattingHistoryDuringParsing(boolean fragment, boolean trackPosition) {
        StringBuilder input = new StringBuilder();
        int count = MaxFormattingElements * 4;
        for (int i = 0; i < count; i++) input.append("<div><b x=").append(i).append("></div>");
        for (int i = 0; i < count; i++) input.append("</i>");
        input.append("<p>After</p>");
        HtmlTreeBuilder tb = new FormattingLimitTreeBuilder();
        Document doc = parseFormattingInput(input.toString(), fragment, new Parser(tb).setTrackPosition(trackPosition));

        assertEquals(MaxFormattingElements, tb.formattingElements.size());
        assertEquals(count, doc.body().getElementsByTag("div").size());
        assertEquals("After", doc.text());
        Elements reconstructed = doc.expectFirst("p").getElementsByTag("b");
        assertEquals(MaxUsedFormattingElements, reconstructed.size());
        assertEquals(Integer.toString(count - MaxUsedFormattingElements), reconstructed.first().attr("x"));
        Element last = reconstructed.last();
        assertEquals(Integer.toString(count - 1), last.attr("x"));
        if (trackPosition) assertEquals(input.indexOf("<b x=" + (count - 1) + ">"), last.sourceRange().startPos());
    }

    @ParameterizedTest(name = "fragment={0}, trackPosition={1}")
    @MethodSource("formattingParseModes")
    void limitsFormattingMarkersDuringParsing(boolean fragment, boolean trackPosition) {
        StringBuilder input = new StringBuilder();
        int count = MaxFormattingElements * 4;
        for (int i = 0; i < count; i++) input.append("<object>");
        input.append("<i>Inside</i>");
        for (int i = 0; i < count; i++) input.append("</object>");
        input.append("<p>After</p>");
        HtmlTreeBuilder tb = new FormattingLimitTreeBuilder();
        Document doc = parseFormattingInput(input.toString(), fragment, new Parser(tb).setTrackPosition(trackPosition));

        assertEquals(count, doc.body().getElementsByTag("object").size());
        assertEquals(1, doc.body().getElementsByTag("i").size());
        assertEquals("Inside", doc.expectFirst("i").text());
        assertEquals("<p>After</p>", doc.expectFirst("p").outerHtml());
    }

    static Stream<Arguments> formattingParseModes() {
        return Stream.of(Arguments.of(false, false), Arguments.of(false, true), Arguments.of(true, false), Arguments.of(true, true));
    }

    private static class FormattingLimitTreeBuilder extends HtmlTreeBuilder {
        @Override protected boolean process(Token token) {
            boolean processed = super.process(token);
            assertTrue(formattingElements.size() <= MaxFormattingElements);
            return processed;
        }
    }

    private static Document parseFormattingInput(String input, boolean fragment, Parser parser) {
        Document doc;
        if (fragment) {
            doc = Document.createShell("");
            doc.body().appendChildren(parser.parseFragmentInput(input, doc.body(), ""));
        } else {
            doc = parser.parseInput(input, "");
        }
        doc.outputSettings().prettyPrint(false);
        return doc;
    }

    @ParameterizedTest(name = "fragment={0}")
    @ValueSource(booleans = {false, true})
    void preservesAdoptionBookmarkAfterRemovingFormattingElement(boolean fragment) {
        // https://html.spec.whatwg.org/multipage/parsing.html#adoption-agency-algorithm
        // step 4.1 limits to 8 passes; each pass moves the replacement b one div deeper. 9th div leaves b on the formatting list when </b> finishes
        int adoptionPassLimit = 8;
        int nestedBlocks = adoptionPassLimit + 1;
        StringBuilder input = new StringBuilder("<b><i>");
        for (int i = 0; i < nestedBlocks; i++)
            input.append("<div>");
        input.append("<u></b></div>X");

        // steps 4.10 and 4.13.7 mark the position where the replacement b belongs
        // removing the old b must not move that position past u (step 4.20) after </div>, reconstructing the formatting elements must underline X again
        StringBuilder expected = new StringBuilder("<b><i></i></b><i>");
        for (int i = 0; i < adoptionPassLimit - 1; i++) expected.append("<div><b></b>");
        // the last replacement b still contains the ninth div, followed by the reconstructed u:
        expected.append("<div><b><div><u></u></div><u>X</u></b>");
        // the innermost div is already closed; close the remaining outer divs
        for (int i = 0; i < nestedBlocks - 1; i++)
            expected.append("</div>");
        expected.append("</i>");

        Document doc = fragment ? Jsoup.parseBodyFragment(input.toString()) : Jsoup.parse(input.toString());
        doc.outputSettings().prettyPrint(false);
        assertEquals("u", doc.expectFirst(":containsOwn(X)").normalName(), "X should remain underlined");
        assertEquals(expected.toString(), doc.body().html());
    }

    @ParameterizedTest(name = "fragment={0}")
    @ValueSource(booleans = {false, true})
    void adoptionKeepsBlockInsideNestedTemplate(boolean fragment) {
        // step 4.13.2 follows the stack predecessor even after removing a node. here an i has a b before it on the stack, but a template as its DOM parent
        String input = "<template><b><template><tr>" +
            "<a><b><b><c><l><i><dl>" +
            "<i><i><a><i></b>";
        // step 4.13.4 removes formatting entries after the third inner iteration
        // the dl remains inside the inner template, under the reconstructed i
        String expected = "<template><b><template>" +
            "<tr></tr>" +
            "<a><b><b><c><l><i></i></l></c></b></b></a>" +
            "<i><dl><a><i><i></i></i></a><i><i><a><i></i></a></i></i></dl></i>" +
            "</template></b></template>";

        Document doc = fragment ? Jsoup.parseBodyFragment(input) : Jsoup.parse("<body>" + input);
        doc.outputSettings().prettyPrint(false);
        Element innerTemplate = doc.expectFirst("template > b > template");
        Element block = doc.expectFirst("dl");
        assertEquals("i", block.parent().normalName(), "the recovered block should be inside the reconstructed i");
        assertSame(innerTemplate, block.parent().parent(), "the block should remain inside the inner template");
        assertEquals(expected, doc.body().html());
    }

    @ParameterizedTest(name = "fragment={0}")
    @ValueSource(booleans = {false, true})
    void adoptionKeepsNestedTableInsideTemplate(boolean fragment) {
        // step 4.13.2 must follow stack order: foster parenting has changed DOM ancestry
        String input = "<table><v><template><b><table>" +
            "<a><b><b><d><i><i><dl>" +
            "<a><i><i></b></b>";
        // step 4.14 uses adjusted insertion location to place recovered content before the inner table
        String expected = "<v><template><b>" +
            "<a><b><b><d><i><i></i></i></d></b></b></a>" +
            "<i><i><dl><a></a><a><i><i></i></i></a></dl></i></i>" +
            "<table></table>" +
            "</b></template></v><table></table>";

        Document doc = fragment ? Jsoup.parseBodyFragment(input) : Jsoup.parse("<body>" + input);
        doc.outputSettings().prettyPrint(false);
        Element formatting = doc.expectFirst("template > b");
        Element innerTable = doc.expectFirst("template table");
        Element block = doc.expectFirst("dl");
        assertSame(doc.expectFirst("template > b > i > i"), block.parent(), "the recovered block should be inside the reconstructed i");
        assertSame(formatting, innerTable.parent(), "the inner table should remain inside the template's b");
        assertSame(innerTable, block.parent().parent().nextElementSibling(), "the recovered formatting should precede the inner table");
        assertEquals(expected, doc.body().html());
    }

    @ParameterizedTest
    @MethodSource("adoptionTableCases")
    void fostersAdoptedFormattingInDocument(String input, String expected) {
        // the formatting end tag reparents its block using the common ancestor as the override target
        Document doc = Jsoup.parse("<body>" + input);
        doc.outputSettings().prettyPrint(false);
        assertEquals(expected, doc.body().html());
    }

    @ParameterizedTest
    @MethodSource("adoptionTableCases")
    void fostersAdoptedFormattingInFragment(String input, String expected) {
        Element context = new Element("div");
        List<Node> nodes = Parser.parseFragment(input, context, "");
        Element container = (Element) nodes.get(0).parent();
        assertNotNull(container);
        container.ownerDocument().outputSettings().prettyPrint(false);
        assertEquals(expected, container.html());
        for (Node node : nodes)
            assertSame(container, node.parent());
    }

    /** Covers table override targets and template/table stack ordering during adoption. */
    static Stream<Arguments> adoptionTableCases() {
        return Stream.of(
            Arguments.of("<table><b><p>X</b>",
                "<b></b><p><b>X</b></p><table></table>"),
            Arguments.of("<table><tbody><b><p>X</b>",
                "<b></b><p><b>X</b></p><table><tbody></tbody></table>"),
            Arguments.of("<table><thead><b><p>X</b>",
                "<b></b><p><b>X</b></p><table><thead></thead></table>"),
            Arguments.of("<table><tfoot><b><p>X</b>",
                "<b></b><p><b>X</b></p><table><tfoot></tfoot></table>"),
            Arguments.of("<table><tr><b><p>X</b>",
                "<b></b><p><b>X</b></p><table><tbody><tr></tr></tbody></table>"),
            Arguments.of("<table><template><tr><b><p>X</b>",
                "<table><template><tr></tr><b></b><p><b>X</b></p></template></table>"),
            Arguments.of("<template><table><b><p>X</b>",
                "<template><b></b><p><b>X</b></p><table></table></template>")
        );
    }

    @Test public void handlesMisnestedAInDivs() {
        String h = "<a 1><div 2><div 3><a 4>child</a></div></div></a>";
        String w = "<a 1></a> <div 2> <a 1></a> <div 3> <a 1></a><a 4>child</a> </div> </div>";

        Document doc = Jsoup.parse(h);
        assertEquals(
            StringUtil.normaliseWhitespace(w),
            StringUtil.normaliseWhitespace(doc.body().html()));
    }

    @Test public void handlesUnexpectedMarkupInTables() {
        // whatwg - tests markers in active formatting (if they didn't work, would get in table)
        // also tests foster parenting
        String h = "<table><b><tr><td>aaa</td></tr>bbb</table>ccc";
        Document doc = Jsoup.parse(h);
        assertEquals("<b></b><b>bbb</b><table><tbody><tr><td>aaa</td></tr></tbody></table><b>ccc</b>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesUnclosedFormattingElements() {
        // whatwg: formatting elements get collected and applied, but excess elements are thrown away
        String h = "<!DOCTYPE html>\n" +
            "<p><b class=x><b class=x><b><b class=x><b class=x><b>X\n" +
            "<p>X\n" +
            "<p><b><b class=x><b>X\n" +
            "<p></b></b></b></b></b></b>X";
        Document doc = Jsoup.parse(h);
        doc.outputSettings().indentAmount(0);
        String want = "<!doctype html>\n" +
            "<html>\n" +
            "<head></head>\n" +
            "<body>\n" +
            "<p><b class=\"x\"><b class=\"x\"><b><b class=\"x\"><b class=\"x\"><b>X </b></b></b></b></b></b></p>\n" +
            "<p><b class=\"x\"><b><b class=\"x\"><b class=\"x\"><b>X </b></b></b></b></b></p>\n" +
            "<p><b class=\"x\"><b><b class=\"x\"><b class=\"x\"><b><b><b class=\"x\"><b>X </b></b></b></b></b></b></b></b></p>\n" +
            "<p>X</p>\n" +
            "</body>\n" +
            "</html>";
        assertEquals(want, doc.html());
    }

    @Test public void handlesUnclosedAnchors() {
        String h = "<a href='http://example.com/'>Link<p>Error link</a>";
        Document doc = Jsoup.parse(h);
        String want = "<a href=\"http://example.com/\">Link</a>\n<p><a href=\"http://example.com/\">Error link</a></p>";
        assertEquals(want, doc.body().html());
    }

    @Test public void reconstructFormattingElements() {
        // tests attributes and multi b
        String h = "<p><b class=one>One <i>Two <b>Three</p><p>Hello</p>";
        Document doc = Jsoup.parse(h);
        assertEquals("<p><b class=\"one\">One <i>Two <b>Three</b></i></b></p>\n<p><b class=\"one\"><i><b>Hello</b></i></b></p>", doc.body().html());
    }

    @Test public void reconstructFormattingElementsInTable() {
        // tests that tables get formatting markers -- the <b> applies outside the table and does not leak in,
        // and the <i> inside the table and does not leak out.
        String h = "<p><b>One</p> <table><tr><td><p><i>Three<p>Four</i></td></tr></table> <p>Five</p>";
        Document doc = Jsoup.parse(h);
        String want = "<p><b>One</b></p><b> <table><tbody><tr><td><p><i>Three</i></p><p><i>Four</i></p></td></tr></tbody></table> <p>Five</p></b>";
        assertEquals(want, TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void commentBeforeHtml() {
        String h = "<!-- comment --><!-- comment 2 --><p>One</p>";
        Document doc = Jsoup.parse(h);
        assertEquals("<!-- comment --><!-- comment 2 --><html><head></head><body><p>One</p></body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test public void emptyTdTag() {
        String h = "<table><tr><td>One</td><td id='2' /></tr></table>";
        Document doc = Jsoup.parse(h);
        assertEquals("<td>One</td>\n<td id=\"2\"></td>", doc.select("tr").first().html());
    }

    @Test public void handlesSolidusInA() {
        // test for bug #66
        String h = "<a class=lp href=/lib/14160711/>link text</a>";
        Document doc = Jsoup.parse(h);
        Element a = doc.select("a").first();
        assertEquals("link text", a.text());
        assertEquals("/lib/14160711/", a.attr("href"));
    }

    @Test public void handlesSpanInTbody() {
        // test for bug 64
        String h = "<table><tbody><span class='1'><tr><td>One</td></tr><tr><td>Two</td></tr></span></tbody></table>";
        Document doc = Jsoup.parse(h);
        assertEquals(doc.select("span").first().children().size(), 0); // the span gets closed
        assertEquals(doc.select("table").size(), 1); // only one table
    }

    @Test public void handlesUnclosedTitleAtEof() {
        assertEquals("Data", Jsoup.parse("<title>Data").title());
        assertEquals("Data<", Jsoup.parse("<title>Data<").title());
        assertEquals("Data</", Jsoup.parse("<title>Data</").title());
        assertEquals("Data</t", Jsoup.parse("<title>Data</t").title());
        assertEquals("Data</ti", Jsoup.parse("<title>Data</ti").title());
        assertEquals("Data", Jsoup.parse("<title>Data</title>").title());
        assertEquals("Data", Jsoup.parse("<title>Data</title >").title());
    }

    @Test public void handlesUnclosedTitle() {
        Document one = Jsoup.parse("<title>One <b>Two <b>Three</TITLE><p>Test</p>"); // has title, so <b> is plain text
        assertEquals("One <b>Two <b>Three", one.title());
        assertEquals("Test", one.select("p").first().text());

        Document two = Jsoup.parse("<title>One<b>Two <p>Test</p>");
        assertEquals("One<b>Two <p>Test</p>", two.title());
        assertEquals("", two.body().html());
    }

    @Test public void handlesUnclosedScriptAtEof() {
        assertEquals("Data", Jsoup.parse("<script>Data").select("script").first().data());
        assertEquals("Data<", Jsoup.parse("<script>Data<").select("script").first().data());
        assertEquals("Data</sc", Jsoup.parse("<script>Data</sc").select("script").first().data());
        assertEquals("Data</-sc", Jsoup.parse("<script>Data</-sc").select("script").first().data());
        assertEquals("Data</sc-", Jsoup.parse("<script>Data</sc-").select("script").first().data());
        assertEquals("Data</sc--", Jsoup.parse("<script>Data</sc--").select("script").first().data());
        assertEquals("Data", Jsoup.parse("<script>Data</script>").select("script").first().data());
        assertEquals("Data</script", Jsoup.parse("<script>Data</script").select("script").first().data());
        assertEquals("Data", Jsoup.parse("<script>Data</script ").select("script").first().data());
        assertEquals("Data", Jsoup.parse("<script>Data</script n").select("script").first().data());
        assertEquals("Data", Jsoup.parse("<script>Data</script n=").select("script").first().data());
        assertEquals("Data", Jsoup.parse("<script>Data</script n=\"").select("script").first().data());
        assertEquals("Data", Jsoup.parse("<script>Data</script n=\"p").select("script").first().data());
    }

    @Test public void handlesUnclosedRawtextAtEof() {
        assertEquals("Data", Jsoup.parse("<style>Data").select("style").first().data());
        assertEquals("Data</st", Jsoup.parse("<style>Data</st").select("style").first().data());
        assertEquals("Data", Jsoup.parse("<style>Data</style>").select("style").first().data());
        assertEquals("Data</style", Jsoup.parse("<style>Data</style").select("style").first().data());
        assertEquals("Data</-style", Jsoup.parse("<style>Data</-style").select("style").first().data());
        assertEquals("Data</style-", Jsoup.parse("<style>Data</style-").select("style").first().data());
        assertEquals("Data</style--", Jsoup.parse("<style>Data</style--").select("style").first().data());
    }

    @Test public void noImplicitFormForTextAreas() {
        // old jsoup parser would create implicit forms for form children like <textarea>, but no more
        Document doc = Jsoup.parse("<textarea>One</textarea>");
        assertEquals("<textarea>One</textarea>", doc.body().html());
    }

    @Test public void handlesEscapedScript() {
        Document doc = Jsoup.parse("<script><!-- one <script>Blah</script> --></script>");
        assertEquals("<!-- one <script>Blah</script> -->", doc.select("script").first().data());
    }

    @Test public void handles0CharacterAsText() {
        Document doc = Jsoup.parse("0<p>0</p>");
        assertEquals("0\n<p>0</p>", doc.body().html());
    }

    @Test public void handlesNullInData() {
        Document doc = Jsoup.parse("<p id=\u0000>Blah \u0000</p>");
        assertEquals("<p id=\"\uFFFD\">Blah</p>", doc.body().html()); // replaced in attr, discarded in data
    }

    @Test public void handlesNullInComments() {
        Document doc = Jsoup.parse("<body><!-- \u0000 \u0000 -->");
        assertEquals("<!-- \uFFFD \uFFFD -->", doc.body().html());
    }

    @Test public void handlesNewlinesAndWhitespaceInTag() {
        Document doc = Jsoup.parse("<a \n href=\"one\" \r\n id=\"two\" \f >");
        assertEquals("<a href=\"one\" id=\"two\"></a>", doc.body().html());
    }

    @Test public void handlesWhitespaceInoDocType() {
        String html = "<!DOCTYPE html\r\n" +
            "      PUBLIC \"-//W3C//DTD XHTML 1.0 Transitional//EN\"\r\n" +
            "      \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-transitional.dtd\">";
        Document doc = Jsoup.parse(html);
        assertEquals("<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Transitional//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-transitional.dtd\">", doc.childNode(0).outerHtml());
    }

    @Test public void tracksErrorsWhenRequested() {
        String html = "<p>One</p href='no'>\n<!DOCTYPE html>\n&arrgh;<font />&#33 &amp &#x110000;<br /></div><foo";
        Parser parser = Parser.htmlParser().setTrackErrors(500);
        Document doc = Jsoup.parse(html, "http://example.com", parser);

        List<ParseError> errors = parser.getErrors();
        assertEquals(10, errors.size());
        assertEquals("<1:21>: Attributes incorrectly present on end tag [/p]", errors.get(0).toString());
        assertEquals("<2:16>: Unexpected Doctype token [<!doctype html>] when in state [InBody]", errors.get(1).toString());
        assertEquals("<3:2>: Invalid character reference: invalid named reference [arrgh]", errors.get(2).toString());
        assertEquals("<3:16>: Tag [font] cannot be self-closing; not a void tag", errors.get(3).toString());
        assertEquals("<3:20>: Invalid character reference: missing semicolon on [&#33]", errors.get(4).toString());
        assertEquals("<3:25>: Invalid character reference: missing semicolon on [&amp]", errors.get(5).toString());
        assertEquals("<3:36>: Invalid character reference: character [1114112] outside of valid range", errors.get(6).toString());
        assertEquals("<3:48>: Unexpected EndTag token [</div>] when in state [InBody]", errors.get(7).toString());
        assertEquals("<3:52>: Unexpectedly reached end of file (EOF) in input state [TagName]", errors.get(8).toString());
        assertEquals("<3:52>: Unexpected EOF token [] when in state [InBody]", errors.get(9).toString());
    }

    @Test public void tracksLimitedErrorsWhenRequested() {
        String html = "<p>One</p href='no'>\n<!DOCTYPE html>\n&arrgh;<font /><br /><foo";
        Parser parser = Parser.htmlParser().setTrackErrors(3);
        Document doc = parser.parseInput(html, "http://example.com");

        List<ParseError> errors = parser.getErrors();
        assertEquals(3, errors.size());
        assertEquals("<1:21>: Attributes incorrectly present on end tag [/p]", errors.get(0).toString());
        assertEquals("<2:16>: Unexpected Doctype token [<!doctype html>] when in state [InBody]", errors.get(1).toString());
        assertEquals("<3:2>: Invalid character reference: invalid named reference [arrgh]", errors.get(2).toString());
    }

    @Test public void noErrorsByDefault() {
        String html = "<p>One</p href='no'>&arrgh;<font /><br /><foo";
        Parser parser = Parser.htmlParser();
        Document doc = Jsoup.parse(html, "http://example.com", parser);

        List<ParseError> errors = parser.getErrors();
        assertEquals(0, errors.size());
    }

    @Test public void optionalPClosersAreNotErrors() {
        String html = "<body><div><p>One<p>Two</div></body>";
        Parser parser = Parser.htmlParser().setTrackErrors(128);
        Document doc = Jsoup.parse(html, "", parser);
        ParseErrorList errors = parser.getErrors();
        assertEquals(0, errors.size());
    }

    @Test public void handlesCommentsInTable() {
        String html = "<table><tr><td>text</td><!-- Comment --></tr></table>";
        Document node = Jsoup.parseBodyFragment(html);
        assertEquals("<html><head></head><body><table><tbody><tr><td>text</td><!-- Comment --></tr></tbody></table></body></html>", TextUtil.stripNewlines(node.outerHtml()));
    }

    @Test public void handlesQuotesInCommentsInScripts() {
        String html = "<script>\n" +
            "  <!--\n" +
            "    document.write('</scr' + 'ipt>');\n" +
            "  // -->\n" +
            "</script>";
        Document node = Jsoup.parseBodyFragment(html);
        assertEquals("<script>\n" +
            "  <!--\n" +
            "    document.write('</scr' + 'ipt>');\n" +
            "  // -->\n" +
            "</script>", node.body().html());
    }

    @Test public void handleNullContextInParseFragment() {
        String html = "<ol><li>One</li></ol><p>Two</p>";
        List<Node> nodes = Parser.parseFragment(html, null, "http://example.com/");
        assertEquals(1, nodes.size()); // returns <html> node (not document) -- no context means doc gets created
        assertEquals("html", nodes.get(0).nodeName());
        assertEquals("<html> <head></head> <body> <ol> <li>One</li> </ol> <p>Two</p> </body> </html>", StringUtil.normaliseWhitespace(nodes.get(0).outerHtml()));
    }

    @Test public void doesNotFindExtendedPrefixMatchingEntity() {
        // only base entities, not extended entities, should allow prefix match (i.e., those in the spec named list that don't include a trailing ; - https://html.spec.whatwg.org/multipage/named-characters.html)
        String html = "One &clubsuite; &clubsuit;";
        Document doc = Jsoup.parse(html);
        assertEquals(StringUtil.normaliseWhitespace("One &amp;clubsuite; ♣"), doc.body().html());
    }

    @Test public void relaxedBaseEntityMatchAndStrictExtendedMatch() {
        // extended entities need a ; at the end to match, base does not
        String html = "&amp &quot &reg &icy &hopf &icy; &hopf;";
        Document doc = Jsoup.parse(html);
        doc.outputSettings().escapeMode(Entities.EscapeMode.extended).charset("ascii"); // modifies output only to clarify test
        assertEquals("&amp; \" &reg; &amp;icy &amp;hopf &icy; &hopf;", doc.body().html());
    }

    @Test public void decodesAttributeEntitiesBeforePunctuation() {
        for (String quote : new String[]{"\"", "'", ""}) {
            String html = "<a title=" + quote + "&copy-&copy_" + quote + ">One</a>";
            assertEquals("©-©_", Jsoup.parse(html).expectFirst("a").attr("title"), html);
        }
    }

    @Test public void preservesAttributeEntitiesBeforeEquals() {
        for (String quote : new String[]{"\"", "'"}) {
            String html = "<a title=" + quote + "&copy=&copy;=" + quote + ">One</a>";
            assertEquals("&copy=©=", Jsoup.parse(html).expectFirst("a").attr("title"), html);
        }
    }

    @Test public void preservesAttributeEntitiesBeforeAlphanumeric() {
        for (String quote : new String[]{"\"", "'", ""}) {
            String value = "&copya&copyZ&copy1&copy;A&copy;1";
            String html = "<a title=" + quote + value + quote + ">One</a>";
            assertEquals("&copya&copyZ&copy1©A©1", Jsoup.parse(html).expectFirst("a").attr("title"), html);
        }
    }

    @Test public void queryParametersDecodeEntitiesInTextOnly() {
        // https://github.com/jhy/jsoup/issues/2588
        String value = "?one=1&timestamp=2&param=3";
        for (String quote : new String[]{"\"", "'"}) {
            String html = "<a href=" + quote + value + quote + ">" + value + "</a>";
            Element el = Jsoup.parse(html).expectFirst("a");
            assertEquals(value, el.attr("href"), html);
            assertEquals("?one=1×tamp=2¶m=3", el.text(), html);
        }
    }

    @Test public void findsBasePrefixEntity() {
        // https://github.com/jhy/jsoup/issues/2207
        String html = "a&nbspc&shyc I'm &notit; I tell you. I'm &notin; I tell you.";
        Document doc = Jsoup.parse(html);
        doc.outputSettings().escapeMode(Entities.EscapeMode.extended).charset("ascii");
        assertEquals("a&nbsp;c&shy;c I'm &not;it; I tell you. I'm &notin; I tell you.", doc.body().html());
        assertEquals("a cc I'm ¬it; I tell you. I'm ∉ I tell you.", doc.body().text());

        // and in an attribute:
        html = "<a title=\"&nbspc&shyc I'm &notit; I tell you. I'm &notin; I tell you.\">One</a>";
        doc = Jsoup.parse(html);
        doc.outputSettings().escapeMode(Entities.EscapeMode.extended).charset("ascii");
        Element el = doc.expectFirst("a");
        assertEquals("<a title=\"&amp;nbspc&amp;shyc I'm &amp;notit; I tell you. I'm &notin; I tell you.\">One</a>", el.outerHtml());
        assertEquals("&nbspc&shyc I'm &notit; I tell you. I'm ∉ I tell you.", el.attr("title"));
    }

    @Test public void handlesXmlDeclarationAsBogusComment() {
        String html = "<?xml encoding='UTF-8' ?><body>One</body>";
        Document doc = Jsoup.parse(html);
        assertEquals("<!--?xml encoding='UTF-8' ?--> <html> <head></head> <body>One</body> </html>", StringUtil.normaliseWhitespace(doc.outerHtml()));
    }

    @Test public void handlesTagsInTextarea() {
        String html = "<textarea><p>Jsoup</p></textarea>";
        Document doc = Jsoup.parse(html);
        assertEquals("<textarea>&lt;p&gt;Jsoup&lt;/p&gt;</textarea>", doc.body().html());
    }

    // form tests
    @Test public void createsFormElements() {
        String html = "<body><form><input id=1><input id=2></form></body>";
        Document doc = Jsoup.parse(html);
        Element el = doc.select("form").first();

        assertTrue(el instanceof FormElement, "Is form element");
        FormElement form = (FormElement) el;
        Elements controls = form.elements();
        assertEquals(2, controls.size());
        assertEquals("1", controls.get(0).id());
        assertEquals("2", controls.get(1).id());
    }

    @Test public void associatedFormControlsWithDisjointForms() {
        // form gets closed, isn't parent of controls
        String html = "<table><tr><form><input type=hidden id=1><td><input type=text id=2></td><tr></table>";
        Document doc = Jsoup.parse(html);
        Element el = doc.select("form").first();

        assertTrue(el instanceof FormElement, "Is form element");
        FormElement form = (FormElement) el;
        Elements controls = form.elements();
        assertEquals(2, controls.size());
        assertEquals("1", controls.get(0).id());
        assertEquals("2", controls.get(1).id());

        assertEquals("<table><tbody><tr><form></form><input type=\"hidden\" id=\"1\"><td><input type=\"text\" id=\"2\"></td></tr><tr></tr></tbody></table>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void handlesInputInTable() {
        String h = "<body>\n" +
            "<input type=\"hidden\" name=\"a\" value=\"\">\n" +
            "<table>\n" +
            "<input type=\"hidden\" name=\"b\" value=\"\" />\n" +
            "</table>\n" +
            "</body>";
        Document doc = Jsoup.parse(h);
        assertEquals(1, doc.select("table input").size());
        assertEquals(2, doc.select("input").size());
    }

    @Test public void convertsImageToImg() {
        // image to img, unless in a svg. old html cruft.
        String h = "<body><image><svg><image /></svg></body>";
        Document doc = Jsoup.parse(h);
        assertEquals("<img>\n<svg>\n <image />\n</svg>", doc.body().html());
    }

    @Test public void handlesInvalidDoctypes() {
        // would previously throw invalid name exception on empty doctype
        Document doc = Jsoup.parse("<!DOCTYPE>");
        assertEquals(
            "<!doctype> <html> <head></head> <body></body> </html>",
            StringUtil.normaliseWhitespace(doc.outerHtml()));

        doc = Jsoup.parse("<!DOCTYPE><html><p>Foo</p></html>");
        assertEquals(
            "<!doctype> <html> <head></head> <body> <p>Foo</p> </body> </html>",
            StringUtil.normaliseWhitespace(doc.outerHtml()));

        doc = Jsoup.parse("<!DOCTYPE \u0000>");
        assertEquals(
            "<!doctype �> <html> <head></head> <body></body> </html>",
            StringUtil.normaliseWhitespace(doc.outerHtml()));

        doc = Jsoup.parse("<!doctypehtml>Hello");
        assertEquals(
            "<!doctype html> <html> <head></head> <body>Hello</body> </html>",
            StringUtil.normaliseWhitespace(doc.outerHtml()));
    }

    @Test public void closesEmptyDoctypeBeforeBodyText() {
        Document doc = Jsoup.parse("<!DOCTYPE >Hello");
        doc.outputSettings().prettyPrint(false);

        assertEquals("<!doctype><html><head></head><body>Hello</body></html>", doc.outerHtml());
        assertEquals(Document.QuirksMode.quirks, doc.quirksMode());
    }

    @Test public void handlesManyChildren() {
        // Arrange
        StringBuilder longBody = new StringBuilder(500000);
        for (int i = 0; i < 25000; i++) {
            longBody.append(i).append("<br>");
        }

        // Act
        long start = System.currentTimeMillis();
        Document doc = Parser.parseBodyFragment(longBody.toString(), "");

        // Assert
        assertEquals(50000, doc.body().childNodeSize());
        assertTrue(System.currentTimeMillis() - start < 1000);
    }

    @Test
    public void testInvalidTableContents() throws IOException {
        File in = ParseTest.getFile("/htmltests/table-invalid-elements.html");
        Document doc = Jsoup.parse(in, "UTF-8");
        doc.outputSettings().prettyPrint(true);
        String rendered = doc.toString();
        int endOfEmail = rendered.indexOf("Comment");
        int guarantee = rendered.indexOf("Why am I here?");
        assertTrue(endOfEmail > -1, "Comment not found");
        assertTrue(guarantee > -1, "Search text not found");
        assertTrue(guarantee > endOfEmail, "Search text did not come after comment");
    }

    @Test public void testNormalisesIsIndex() {
        Document doc = Jsoup.parse("<body><isindex action='/submit'></body>");
        // There used to be rules so this became: <form action="/submit"> <hr><label>This is a searchable index. Enter search keywords: <input name="isindex"></label> <hr> </form>
        assertEquals("<isindex action=\"/submit\"></isindex>",
            StringUtil.normaliseWhitespace(doc.body().html()));
    }

    @Test public void testReinsertionModeForThCelss() {
        String body = "<body> <table> <tr> <th> <table><tr><td></td></tr></table> <div> <table><tr><td></td></tr></table> </div> <div></div> <div></div> <div></div> </th> </tr> </table> </body>";
        Document doc = Jsoup.parse(body);
        assertEquals(1, doc.body().children().size());
    }

    @Test public void testUsingSingleQuotesInQueries() {
        String body = "<body> <div class='main'>hello</div></body>";
        Document doc = Jsoup.parse(body);
        Elements main = doc.select("div[class='main']");
        assertEquals("hello", main.text());
    }

    @Test public void testSupportsNonAsciiTags() {
        String body = "<a進捗推移グラフ>Yes</a進捗推移グラフ><bрусский-тэг>Correct</<bрусский-тэг>";
        Document doc = Jsoup.parse(body);
        Elements els = doc.select("a進捗推移グラフ");
        assertEquals("Yes", els.text());
        els = doc.select("bрусский-тэг");
        assertEquals("Correct", els.text());
    }

    @Test public void testSupportsPartiallyNonAsciiTags() {
        String body = "<div>Check</divá>";
        Document doc = Jsoup.parse(body);
        Elements els = doc.select("div");
        assertEquals("Check", els.text());
    }

    @Test public void testFragment() {
        // make sure when parsing a body fragment, a script tag at start goes into the body
        String html =
            "<script type=\"text/javascript\">console.log('foo');</script>\n" +
                "<div id=\"somecontent\">some content</div>\n" +
                "<script type=\"text/javascript\">console.log('bar');</script>";

        Document body = Jsoup.parseBodyFragment(html);
        assertEquals("<script type=\"text/javascript\">console.log('foo');</script>\n" +
            "<div id=\"somecontent\">some content</div>\n" +
            "<script type=\"text/javascript\">console.log('bar');</script>", body.body().html());
    }

    @Test public void testHtmlLowerCase() {
        String html = "<!doctype HTML><DIV ID=1>One</DIV>";
        Document doc = Jsoup.parse(html);
        assertEquals("<!doctype html> <html> <head></head> <body> <div id=\"1\">One</div> </body> </html>", StringUtil.normaliseWhitespace(doc.outerHtml()));

        Element div = doc.selectFirst("#1");
        div.after("<TaG>One</TaG>");
        assertEquals("<tag>One</tag>", TextUtil.stripNewlines(div.nextElementSibling().outerHtml()));
    }

    @Test public void testHtmlLowerCaseAttributesOfVoidTags() {
        String html = "<!doctype HTML><IMG ALT=One></DIV>";
        Document doc = Jsoup.parse(html);
        assertEquals("<!doctype html> <html> <head></head> <body> <img alt=\"One\"> </body> </html>", StringUtil.normaliseWhitespace(doc.outerHtml()));
    }

    @Test public void testHtmlLowerCaseAttributesForm() {
        String html = "<form NAME=one>";
        Document doc = Jsoup.parse(html);
        assertEquals("<form name=\"one\"></form>", StringUtil.normaliseWhitespace(doc.body().html()));
    }

    @Test public void canPreserveTagCase() {
        Parser parser = Parser.htmlParser();
        parser.settings(new ParseSettings(true, false));
        Document doc = parser.parseInput("<div id=1><SPAN ID=2>", "");
        assertEquals("<html> <head></head> <body> <div id=\"1\"> <SPAN id=\"2\"></SPAN> </div> </body> </html>", StringUtil.normaliseWhitespace(doc.outerHtml()));

        Element div = doc.selectFirst("#1");
        div.after("<TaG ID=one>One</TaG>");
        assertEquals("<TaG id=\"one\">One</TaG>", TextUtil.stripNewlines(div.nextElementSibling().outerHtml()));
    }

    @Test public void canPreserveAttributeCase() {
        Parser parser = Parser.htmlParser();
        parser.settings(new ParseSettings(false, true));
        Document doc = parser.parseInput("<div id=1><SPAN ID=2>", "");
        assertEquals("<html> <head></head> <body> <div id=\"1\"> <span ID=\"2\"></span> </div> </body> </html>", StringUtil.normaliseWhitespace(doc.outerHtml()));

        Element div = doc.selectFirst("#1");
        div.after("<TaG ID=one>One</TaG>");
        assertEquals("<tag ID=\"one\">One</tag>", TextUtil.stripNewlines(div.nextElementSibling().outerHtml()));
    }

    @Test public void canPreserveBothCase() {
        Parser parser = Parser.htmlParser();
        parser.settings(new ParseSettings(true, true));
        Document doc = parser.parseInput("<div id=1><SPAN ID=2>", "");
        assertEquals("<html> <head></head> <body> <div id=\"1\"> <SPAN ID=\"2\"></SPAN> </div> </body> </html>", StringUtil.normaliseWhitespace(doc.outerHtml()));

        Element div = doc.selectFirst("#1");
        div.after("<TaG ID=one>One</TaG>");
        assertEquals("<TaG ID=\"one\">One</TaG>", TextUtil.stripNewlines(div.nextElementSibling().outerHtml()));
    }

    @Test public void handlesControlCodeInAttributeName() {
        Document doc = Jsoup.parse("<p><a \06=foo>One</a><a/\06=bar><a foo\06=bar>Two</a></p>");
        assertEquals("foo", doc.select("a").get(0).attr("\06"));
        assertEquals("bar", doc.select("a").get(1).attr("\06"));
        assertEquals("bar", doc.select("a").get(2).attr("foo\06"));
        assertFalse(doc.select("a").get(2).hasAttr("foo"));
        // invalid names are repaired for serialization, but are not trimmed or dropped while parsing
        assertEquals("<p><a _=\"foo\">One</a><a _=\"bar\"></a><a foo_=\"bar\">Two</a></p>", doc.body().html());
    }

    @Test public void caseSensitiveParseTree() {
        String html = "<r><X>A</X><y>B</y></r>";
        Parser parser = Parser.htmlParser();
        parser.settings(preserveCase);
        Document doc = parser.parseInput(html, "");
        assertEquals("<r>\n <X>A</X><y>B</y>\n</r>", doc.body().html());
    }

    @Test public void caseInsensitiveParseTree() {
        String html = "<r><X>A</X><y>B</y></r>";
        Parser parser = Parser.htmlParser();
        Document doc = parser.parseInput(html, "");
        assertEquals("<r>\n <x>A</x><y>B</y>\n</r>", doc.body().html());
    }

    @Test public void preservedCaseLinksCantNest() {
        String html = "<A>ONE <A>Two</A></A>";
        Document doc = Parser.htmlParser()
            .settings(preserveCase)
            .parseInput(html, "");
        assertEquals("<A>ONE </A><A>Two</A>", doc.body().html());
    }

    @Test public void normalizesDiscordantTags() {
        Document document = Jsoup.parse("<div>test</DIV><p></p>");
        assertEquals("<div>test</div>\n<p></p>", document.body().html());
    }

    @Test public void selfClosingVoidIsNotAnError() {
        String html = "<p>test<br/>test<br/></p>";
        Parser parser = Parser.htmlParser().setTrackErrors(5);
        parser.parseInput(html, "");
        assertEquals(0, parser.getErrors().size());

        assertTrue(Jsoup.isValid(html, Safelist.basic()));
        String clean = Jsoup.clean(html, Safelist.basic());
        assertEquals("<p>test\n <br>\n test\n <br></p>", clean);
    }

    @Test public void selfClosingOnNonvoidIsError() {
        String html = "<p>test</p>\n\n<div /><div>Two</div>";
        Parser parser = Parser.htmlParser().setTrackErrors(5);
        parser.parseInput(html, "");
        assertErrorsContain("<3:8>: Tag [div] cannot be self-closing; not a void tag", parser.getErrors());

        assertFalse(Jsoup.isValid(html, Safelist.relaxed()));
        String clean = Jsoup.clean(html, Safelist.relaxed());
        assertEquals("<p>test</p> <div> <div>Two</div> </div>", StringUtil.normaliseWhitespace(clean)); // did not close
    }

    @Test public void testTemplateInsideTable() throws IOException {
        File in = ParseTest.getFile("/htmltests/table-polymer-template.html");
        Document doc = Jsoup.parse(in, "UTF-8");
        doc.outputSettings().prettyPrint(true);

        Elements templates = doc.body().getElementsByTag("template");
        for (Element template : templates) {
            assertTrue(template.childNodes().size() > 1);
        }
    }

    @Test public void testHandlesDeepSpans() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 200; i++) {
            sb.append("<span>");
        }

        sb.append("<p>One</p>");

        Document doc = Jsoup.parse(sb.toString());
        assertEquals(200, doc.select("span").size());
        assertEquals(1, doc.select("p").size());
    }

    @Test public void commentAtEnd() {
        Document doc = Jsoup.parse("<!");
        assertTrue(doc.childNode(0) instanceof Comment);
    }

    @Test public void preSkipsFirstNewline() {
        Document doc = Jsoup.parse("<pre>\n\nOne\nTwo\n</pre>");
        Element pre = doc.selectFirst("pre");
        assertEquals("One\nTwo", pre.text());
        assertEquals("\nOne\nTwo\n", pre.wholeText());
    }

    @Test public void handlesXmlDeclAndCommentsBeforeDoctype() throws IOException {
        File in = ParseTest.getFile("/htmltests/comments.html");
        Document doc = Jsoup.parse(in, "UTF-8");

        // split out to confirm comment nodes indent correct
        assertEquals("<!--?xml version=\"1.0\" encoding=\"utf-8\"?-->\n" +
            "<!-- so -->\n" +
            "<!DOCTYPE html PUBLIC \"-//W3C//DTD XHTML 1.0 Transitional//EN\" \"http://www.w3.org/TR/xhtml1/DTD/xhtml1-transitional.dtd\">\n" +
            "<!-- what -->\n" +
            "<html xml:lang=\"en\" lang=\"en\" xmlns=\"http://www.w3.org/1999/xhtml\">\n" +
            " <!-- now -->\n" +
            " <head>\n" +
            "  <!-- then -->\n" +
            "  <meta http-equiv=\"Content-type\" content=\"text/html; charset=utf-8\">\n" +
            "  <title>A Certain Kind of Test</title>\n" +
            " </head>\n" +
            " <body>\n" +
            "  <h1>Hello</h1>\n" +
            "  (There is a UTF8 hidden BOM at the top of this file.)\n" +
            " </body>\n" +
            "</html>", doc.html());

        assertEquals("A Certain Kind of Test", doc.head().select("title").text());
    }

    @Test public void fallbackToUtfIfCantEncode() throws IOException {
        // that charset can't be encoded, so make sure we flip to utf

        String in = "<html><meta charset=\"ISO-2022-CN\"/>One</html>";
        Document doc = Jsoup.parse(new ByteArrayInputStream(in.getBytes()), null, "");

        assertEquals("UTF-8", doc.charset().name());
        assertEquals("One", doc.text());

        String html = doc.outerHtml();
        assertEquals("<html><head><meta charset=\"UTF-8\"></head><body>One</body></html>", TextUtil.stripNewlines(html));
    }

    @Test public void characterReaderBuffer() throws IOException {
        File in = ParseTest.getFile("/htmltests/character-reader-buffer.html.gz");
        Document doc = Jsoup.parse(in, "UTF-8");

        String expectedHref = "http://www.domain.com/path?param_one=value&param_two=value";

        Elements links = doc.select("a");
        assertEquals(2, links.size());
        assertEquals(expectedHref, links.get(0).attr("href")); // passes
        assertEquals(expectedHref, links.get(1).attr("href")); // fails, "but was:<...ath?param_one=value&[]_two-value>"
    }

    @Test
    public void selfClosingTextAreaDoesntLeaveDroppings() {
        // https://github.com/jhy/jsoup/issues/1220
        // must be configured to allow self closing
        String html = "<div><div><textarea/></div></div>";
        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf("textarea", Parser.NamespaceHtml).set(Tag.SelfClose);
        Document doc = Jsoup.parse(html, parser);
        assertFalse(doc.body().html().contains("&lt;"));
        assertFalse(doc.body().html().contains("&gt;"));
        assertEquals("<div><div><textarea></textarea></div></div>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test
    public void testNoSpuriousSpace() {
        Document doc = Jsoup.parse("Just<a>One</a><a>Two</a>");
        assertEquals("Just<a>One</a><a>Two</a>", doc.body().html());
        assertEquals("JustOneTwo", doc.body().text());
    }

    @Test
    public void pTagsGetIndented() {
        String html = "<div><p><a href=one>One</a><p><a href=two>Two</a></p></div>";
        Document doc = Jsoup.parse(html);
        assertEquals("<div>\n" +
            " <p><a href=\"one\">One</a></p>\n" +
            " <p><a href=\"two\">Two</a></p>\n" +
            "</div>", doc.body().html());
    }

    @Test
    public void indentRegardlessOfCase() {
        String html = "<p>1</p><P>2</P>";
        Document doc = Jsoup.parse(html);
        assertEquals(
            "<body>\n" +
            " <p>1</p>\n" +
            " <p>2</p>\n" +
            "</body>", doc.body().outerHtml());

        Document caseDoc = Jsoup.parse(html, "", Parser.htmlParser().settings(preserveCase));
        assertEquals(
            "<body>\n" +
            " <p>1</p>\n" +
            " <P>2</P>\n" +
            "</body>", caseDoc.body().outerHtml());
    }

    @Test
    public void testH20() {
        // https://github.com/jhy/jsoup/issues/731
        String html = "H<sub>2</sub>O";
        String clean = Jsoup.clean(html, Safelist.basic());
        assertEquals("H<sub>2</sub>O", clean);

        Document doc = Jsoup.parse(html);
        assertEquals("H2O", doc.text());
    }

    @Test
    public void testUNewlines() {
        // https://github.com/jhy/jsoup/issues/851
        String html = "t<u>es</u>t <b>on</b> <i>f</i><u>ir</u>e";
        String clean = Jsoup.clean(html, Safelist.basic());
        assertEquals("t<u>es</u>t <b>on</b> <i>f</i><u>ir</u>e", clean);

        Document doc = Jsoup.parse(html);
        assertEquals("test on fire", doc.text());
    }

    @Test public void testFarsi() {
        // https://github.com/jhy/jsoup/issues/1227
        String text = "نیمه\u200Cشب";
        Document doc = Jsoup.parse("<p>" + text);
        assertEquals(text, doc.text());
    }

    @Test public void testStartOptGroup() {
        // https://github.com/jhy/jsoup/issues/1313
        String html = "<select>\n" +
            "  <optgroup label=\"a\">\n" +
            "  <option>one\n" +
            "  <option>two\n" +
            "  <option>three\n" +
            "  <optgroup label=\"b\">\n" +
            "  <option>four\n" +
            "  <option>fix\n" +
            "  <option>six\n" +
            "</select>";
        Document doc = Jsoup.parse(html);
        Element select = doc.selectFirst("select");
        assertEquals(2, select.childrenSize());

        assertEquals("<optgroup label=\"a\"> <option>one </option><option>two </option><option>three </option></optgroup><optgroup label=\"b\"> <option>four </option><option>fix </option><option>six </option></optgroup>", select.html());
    }

    @Test public void readerClosedAfterParse() {
        Document doc = Jsoup.parse("Hello");
        TreeBuilder treeBuilder = doc.parser().getTreeBuilder();
        assertNull(treeBuilder.reader);
        assertNull(treeBuilder.tokeniser);
    }

    @Test public void scriptInDataNode() {
        Document doc = Jsoup.parse("<script>Hello</script><style>There</style>");
        assertTrue(doc.selectFirst("script").childNode(0) instanceof DataNode);
        assertTrue(doc.selectFirst("style").childNode(0) instanceof DataNode);

        doc = Jsoup.parse("<SCRIPT>Hello</SCRIPT><STYLE>There</STYLE>", "", Parser.htmlParser().settings(preserveCase));
        assertTrue(doc.selectFirst("script").childNode(0) instanceof DataNode);
        assertTrue(doc.selectFirst("style").childNode(0) instanceof DataNode);
    }

    @Test public void textareaValue() {
        String html = "<TEXTAREA>YES YES</TEXTAREA>";
        Document doc = Jsoup.parse(html);
        assertEquals("YES YES", doc.selectFirst("textarea").val());

        doc = Jsoup.parse(html, "", Parser.htmlParser().settings(preserveCase));
        assertEquals("YES YES", doc.selectFirst("textarea").val());
    }

    @Test public void preserveWhitespaceInHead() {
        String html = "\n<!doctype html>\n<html>\n<head>\n<title>Hello</title>\n</head>\n<body>\n<p>One</p>\n</body>\n</html>\n";
        Document doc = Jsoup.parse(html);
        doc.outputSettings().prettyPrint(false);
        assertEquals("<!doctype html>\n<html>\n<head>\n<title>Hello</title>\n</head>\n<body>\n<p>One</p>\n</body>\n</html>\n", doc.outerHtml());
    }

    @Test public void handleContentAfterBody() {
        String html = "<body>One</body>  <p>Hello!</p></html> <p>There</p>";
        Document doc = Jsoup.parse(html);
        doc.outputSettings().prettyPrint(false);
        assertEquals("<html><head></head><body>One<p>Hello!</p><p>There</p></body>  </html> ", doc.outerHtml());
    }

    @Test void placesCommentsAroundDocumentElement() {
        String html = "<!--before html--><html><head></head><body>One</body><!--after body--></html><!--after html-->";
        Document doc = Jsoup.parse(html);
        doc.outputSettings().prettyPrint(false);

        Comment beforeHtml = assertInstanceOf(Comment.class, doc.childNode(0));
        Element htmlEl = doc.expectFirst("html");
        Comment afterBody = assertInstanceOf(Comment.class, htmlEl.childNode(2));
        Comment afterHtml = assertInstanceOf(Comment.class, doc.childNode(2));
        assertSame(doc, beforeHtml.parent());
        assertSame(htmlEl, afterBody.parent());
        assertSame(doc, afterHtml.parent());
        assertEquals(html, doc.outerHtml());
    }

    @Test public void preservesTabs() {
        // testcase to demonstrate tab retention - https://github.com/jhy/jsoup/issues/1240
        String html = "<pre>One\tTwo</pre><span>\tThree\tFour</span>";
        Document doc = Jsoup.parse(html);

        Element pre = doc.selectFirst("pre");
        Element span = doc.selectFirst("span");

        assertEquals("One\tTwo", pre.text());
        assertEquals("Three Four", span.text()); // normalized, including overall trim
        assertEquals("\tThree\tFour", span.wholeText()); // text normalizes, wholeText retains original spaces incl tabs
        assertEquals("One\tTwo Three Four", doc.body().text());

        assertEquals("<pre>One\tTwo</pre>\n<span> Three Four</span>", doc.body().html()); // html output provides normalized space, incl tab in pre but not in span

        doc.outputSettings().prettyPrint(false);
        assertEquals(html, doc.body().html()); // disabling pretty-printing - round-trips the tab throughout, as no normalization occurs
    }

    @Test void wholeTextTreatsBRasNewline() {
        String html = "<div>\nOne<br>Two <p>Three<br>Four</div>";
        Document doc = Jsoup.parse(html);
        Element div = doc.selectFirst("div");
        assertNotNull(div);
        assertEquals("\nOne\nTwo Three\nFour", div.wholeText());
        assertEquals("\nOne\nTwo ", div.wholeOwnText());
    }

    @Test public void canDetectAutomaticallyAddedElements() {
        String bare = "<script>One</script>";
        String full = "<html><head><title>Check</title></head><body><p>One</p></body></html>";

        assertTrue(didAddElements(bare));
        assertFalse(didAddElements(full));
    }

    private boolean didAddElements(String input) {
        // two passes, one as XML and one as HTML. XML does not vivify missing/optional tags
        Document html = Jsoup.parse(input);
        Document xml = Jsoup.parse(input, "", Parser.xmlParser());

        int htmlElementCount = html.getAllElements().size();
        int xmlElementCount = xml.getAllElements().size();
        return htmlElementCount > xmlElementCount;
    }

    @Test public void canSetHtmlOnCreatedTableElements() {
        // https://github.com/jhy/jsoup/issues/1603
        Element element = new Element("tr");
        element.html("<tr><td>One</td></tr>");
        // the context is not an open tr; the redundant start and end tags are ignored
        assertEquals("<tr>\n <td>One</td>\n</tr>", element.outerHtml());
    }

    @Test public void parseFragmentOnCreatedDocument() {
        // https://github.com/jhy/jsoup/issues/1601
        String bareFragment = "<h2>text</h2>";
        List<Node> nodes = new Document("").parser().parseFragmentInput(bareFragment, new Element("p"), "");
        assertEquals(1, nodes.size());
        Node node = nodes.get(0);
        assertEquals("h2", node.nodeName());
        assertEquals("<p>\n <h2>text</h2>\n</p>", node.parent().outerHtml());
    }

    @Test void fragmentRootReceivesTextCommentsAndReparentedFormatting() {
        // adoption recovery and ordinary insertion both redirect the stack root to the result container
        Element context = new Element("div").attr("id", "context");
        List<Node> nodes = Parser.parseFragment("Before<!--comment--><b>One<p>Two</b>Three", context, "");
        Element container = (Element) nodes.get(0).parent();
        assertNotNull(container);
        assertEquals("div", container.normalName());
        assertEquals("context", container.id());
        container.ownerDocument().outputSettings().prettyPrint(false);
        assertEquals("Before<!--comment--><b>One</b><p><b>Two</b>Three</p>", container.html());
        assertEquals(4, nodes.size());
        for (Node node : nodes)
            assertSame(container, node.parent());
        assertEquals(1, container.ownerDocument().childrenSize());
        assertEquals("", context.html());
    }

    @Test public void nestedPFragments() {
        // https://github.com/jhy/jsoup/issues/1602
        String bareFragment = "<p></p><a></a>";
        List<Node> nodes = new Document("").parser().parseFragmentInput(bareFragment, new Element("p"), "");
        assertEquals(2, nodes.size());
        Node node = nodes.get(0);
        assertEquals("<p><p></p><a></a></p>", TextUtil.stripNewlines(node.parent().outerHtml())); // mis-nested because fragment forced into the element, OK
    }

    @Test public void nestedAnchorAdoption() {
        // https://github.com/jhy/jsoup/issues/1608
        String html = "<a>\n<b>\n<div>\n<a>test</a>\n</div>\n</b>\n</a>";
        Document doc = Jsoup.parse(html);
        assertNotNull(doc);
        assertEquals("<a> <b> </b></a><b><div><a> </a><a>test</a></div> </b>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test public void adoption() throws IOException {
        // https://github.com/jhy/jsoup/issues/2267
        File input = ParseTest.getFile("/htmltests/adopt-1.html");
        Document doc = Jsoup.parse(input);
        assertEquals("TEXT-AAA TEXT-BBB TEXT-CCC TEXT-DDD", doc.text());
    }

    @Test public void tagsMustStartWithAscii() {
        // https://github.com/jhy/jsoup/issues/1006
        String[] valid = {"a一", "a会员挂单金额5", "table(╯°□°)╯"};
        String[] invalid = {"一", "会员挂单金额5", "(╯°□°)╯"};

        for (String tag : valid) {
            Document doc = Jsoup.parse("<" + tag + ">Text</" + tag + ">");
            Elements els = doc.getElementsByTag(tag);
            assertEquals(1, els.size());
            assertEquals(tag, els.get(0).tagName());
            assertEquals("Text", els.get(0).text());
        }

        for (String tag : invalid) {
            Document doc = Jsoup.parse("<" + tag + ">Text</" + tag + ">");
            Elements els = doc.getElementsByTag(tag);
            assertEquals(0, els.size());
            assertEquals("&lt;" + tag + "&gt;Text<!--" + tag + "-->", doc.body().html());
        }
    }

    @Test void htmlOutputCorrectsInvalidAttributeNames() {
        String html = "<body style=\"color: red\" \" name\"><div =\"\"></div></body>";
        Document doc = Jsoup.parse(html);
        assertEquals(Document.OutputSettings.Syntax.html, doc.outputSettings().syntax());

        String out = doc.body().outerHtml();
        assertEquals("<body style=\"color: red\" _ name_>\n <div _></div>\n</body>", out);
    }

    @Test void templateInHead() {
        // https://try.jsoup.org/~EGp3UZxQe503TJDHQEQEzm8IeUc
        String html = "<head><template id=1><meta name=tmpl></template><title>Test</title><style>One</style></head><body><p>Two</p>";
        Document doc = Jsoup.parse(html);

        String want = "<html><head><template id=\"1\"><meta name=\"tmpl\"></template><title>Test</title><style>One</style></head><body><p>Two</p></body></html>";
        assertEquals(want, TextUtil.stripNewlines(doc.html()));

        Elements template = doc.select("template#1");
        template.select("meta").attr("content", "Yes");
        template.unwrap();

        want = "<html><head><meta name=\"tmpl\" content=\"Yes\"><title>Test</title><style>One</style></head><body><p>Two</p></body></html>";
        assertEquals(want, TextUtil.stripNewlines(doc.html()));
    }

    @Test void nestedTemplateInBody() {
        String html = "<body><template id=1><table><tr><template id=2><td>One</td><td>Two</td></template></tr></template></body>";
        Document doc = Jsoup.parse(html);

        String want = "<html><head></head><body><template id=\"1\"><table><tbody><tr><template id=\"2\"><td>One</td><td>Two</td></template></tr></tbody></table></template></body></html>";
        assertEquals(want, TextUtil.stripNewlines(doc.html()));

        // todo - will be nice to add some simpler template element handling like clone children etc?
        Element tmplTbl = doc.selectFirst("template#1");
        Element tmplRow = doc.selectFirst("template#2");
        assertNotNull(tmplRow);
        assertNotNull(tmplTbl);
        tmplRow.appendChild(tmplRow.clone());
        doc.select("template").unwrap();

        want = "<html><head></head><body><table><tbody><tr><td>One</td><td>Two</td><td>One</td><td>Two</td></tr></tbody></table></body></html>";
        assertEquals(want, TextUtil.stripNewlines(doc.html()));
    }

    @Test void canSelectIntoTemplate() {
        String html = "<body><div><template><p>Hello</p>";
        Document doc = Jsoup.parse(html);
        String want = "<html><head></head><body><div><template><p>Hello</p></template></div></body></html>";
        assertEquals(want, TextUtil.stripNewlines(doc.html()));

        Element p = doc.selectFirst("div p");
        Element p1 = doc.selectFirst("template :containsOwn(Hello)");
        assertEquals("p", p.normalName());
        assertEquals(p, p1);
    }

    @Test void tableRowFragment() {
        Document doc = Jsoup.parse("<body><table></table></body");
        String html = "<tr><td><img></td></tr>";
        Element table = doc.selectFirst("table");
        table.html(html); // invokes the fragment parser with table as context
        String want = "<tbody><tr><td><img></td></tr></tbody>";
        assertEquals(want, TextUtil.stripNewlines(table.html()));
        want = "<table><tbody><tr><td><img></td></tr></tbody></table>";
        assertEquals(want, TextUtil.stripNewlines(doc.body().html()));
    }

    @Test void fostersParagraphsAfterImplicitCloseInTableFragment() {
        Document doc = Jsoup.parse("<table></table>");
        doc.outputSettings().prettyPrint(false);
        Element table = doc.expectFirst("table");
        // closing the first paragraph must preserve foster insertion for the second
        table.html("<tr><p id=first><p id=second>");
        assertEquals("<tbody><tr></tr></tbody><p id=\"first\"></p><p id=\"second\"></p>", table.html());
    }

    @Test void fostersParagraphsAfterImplicitCloseInDocument() {
        // both paragraphs belong before the table, in input order
        Document doc = Jsoup.parse("<table><tr><p id=first><p id=second>");
        doc.outputSettings().prettyPrint(false);
        assertEquals("<p id=\"first\"></p><p id=\"second\"></p><table><tbody><tr></tr></tbody></table>", doc.body().html());
    }

    @Test void fostersCharactersBeforeTable() {
        Document doc = Jsoup.parse("<table><tr>TEST");
        doc.outputSettings().prettyPrint(false);

        TextNode text = assertInstanceOf(TextNode.class, doc.body().childNode(0));
        assertEquals("TEST", text.getWholeText());
        assertEquals("TEST<table><tbody><tr></tr></tbody></table>", doc.body().html());
    }

    @Test void colgroupFragmentIgnoresRowStart() {
        Document doc = Jsoup.parse("<table><colgroup></colgroup></table>");
        doc.outputSettings().prettyPrint(false);
        Element colgroup = doc.expectFirst("colgroup");
        // an incompatible token must not pop the fragment context or change its insertion mode
        colgroup.html("<tr><col id=kept>");
        assertEquals("<col id=\"kept\">", colgroup.html());
    }

    @Test void colgroupFragmentIgnoresContextEndTag() {
        Document doc = Jsoup.parse("<table><colgroup></colgroup></table>");
        doc.outputSettings().prettyPrint(false);
        Element colgroup = doc.expectFirst("colgroup");
        // an explicit closing tag cannot close the external fragment context either
        colgroup.html("</colgroup><col id=kept>");
        assertEquals("<col id=\"kept\">", colgroup.html());
    }

    @Test void colEndTagDoesNotCloseColumnGroup() {
        Document doc = Jsoup.parse("<table><colgroup><col id=first></col><col id=second></table>");
        doc.outputSettings().prettyPrint(false);
        assertEquals("<colgroup><col id=\"first\"><col id=\"second\"></colgroup>", doc.expectFirst("table").html());
    }

    @Test void inputColumnGroupsStillClose() {
        // actual col groups can close explicitly or implicitly, including inside templates
        for (String input : new String[]{"<colgroup><col></colgroup><colgroup><col>", "<colgroup><col><colgroup><col>"}) {
            for (String context : new String[]{"table", "template"}) {
                Document doc = Jsoup.parse("<body><" + context + "></" + context + ">");
                doc.outputSettings().prettyPrint(false);
                Element el = doc.expectFirst(context);
                el.html(input);
                assertEquals("<colgroup><col></colgroup><colgroup><col></colgroup>", el.html(), context + ": " + input);
            }
        }
    }

    @Test void columnGroupEofProcessesUnclosedTemplate() {
        // An EOF in column-group mode must reach the template cleanup and report its unclosed element
        Parser parser = Parser.htmlParser().setTrackErrors(10);
        parser.parseInput("<!doctype html><html><head></head><body><template><col>", "");
        assertFalse(parser.getErrors().isEmpty());
    }

    @Test void templateTableRowFragment() {
        // https://github.com/jhy/jsoup/issues/1409 (per the fragment <tr> use case)
        Document doc = Jsoup.parse("<body><table><template></template></table></body");
        String html = "<tr><td><img></td></tr>";
        Element tmpl = doc.selectFirst("template");
        tmpl.html(html); // invokes the fragment parser with template as context
        String want = "<tr><td><img></td></tr>";
        assertEquals(want, TextUtil.stripNewlines(tmpl.html()));
        tmpl.unwrap();

        want = "<html><head></head><body><table><tr><td><img></td></tr></table></body></html>";
        assertEquals(want, TextUtil.stripNewlines(doc.html()));
    }

    @Test void templateNotInTableRowFragment() {
        // https://github.com/jhy/jsoup/issues/1409 (per the fragment <tr> use case)
        Document doc = Jsoup.parse("<body><template></template></body");
        String html = "<tr><td><img></td></tr>";
        Element tmpl = doc.selectFirst("template");
        tmpl.html(html); // invokes the fragment parser with template as context
        String want = "<tr><td><img></td></tr>";
        assertEquals(want, TextUtil.stripNewlines(tmpl.html()));
        tmpl.unwrap();

        want = "<html><head></head><body><tr><td><img></td></tr></body></html>";
        assertEquals(want, TextUtil.stripNewlines(doc.html()));
    }

    @Test void templateFragmentContextCannotBeClosedByInputAtEof() {
        Document doc = Jsoup.parseBodyFragment("<template id=context></template>");
        Element template = doc.expectFirst("#context");
        template.html("</template><p><template>");
        assertEquals("<p><template></template></p>", TextUtil.stripNewlines(template.html()));
    }

    @Test void templateFragmentCanCloseNestedTemplate() {
        Document doc = Jsoup.parseBodyFragment("<template id=context></template>");
        Element template = doc.expectFirst("#context");
        template.html("</template><p><template><b>One</b></template><i>Two</i>");
        assertEquals("<p><template><b>One</b></template><i>Two</i></p>", TextUtil.stripNewlines(template.html()));
    }

    @Test void nestedTemplatesCloseAtEof() {
        Document doc = Jsoup.parse("<template><template>");
        doc.outputSettings().prettyPrint(false);
        assertEquals("<html><head><template><template></template></template></head><body></body></html>", doc.html());
    }

    @Test void deeplyNestedTemplatesCloseAtEof() {
        StringBuilder html = new StringBuilder();
        for (int i = 0; i < 16; i++) html.append("<template><div>");

        Parser parser = Parser.htmlParser().setTrackErrors(100);
        Document doc = parser.parseInput(html.toString(), "");
        assertEquals(16, doc.select("template").size());
        assertEquals(16, parser.getErrors().size());
    }

    @Test void tableModeEofClosesTemplate() {
        Document doc = Jsoup.parse("<template><table>");
        doc.outputSettings().prettyPrint(false);
        assertEquals("<html><head><template><table></table></template></head><body></body></html>", doc.html());
    }

    @Test void formInTableUsesTemplateRules() {
        Document doc = Jsoup.parse("<template><table><form></table></template><input name=outside>");
        doc.outputSettings().prettyPrint(false);
        assertEquals("<html><head><template><table><form></form></table></template></head><body><input name=\"outside\"></body></html>", doc.html());
        assertTrue(((FormElement) doc.expectFirst("form")).elements().isEmpty());
    }

    @Test void formsInTemplateFragmentIgnoreFormPointer() {
        Element template = Jsoup.parseBodyFragment("<template></template>").expectFirst("template");
        template.ownerDocument().outputSettings().prettyPrint(false);
        template.html("<form><form>");
        assertEquals("<form><form></form></form>", template.html());
    }

    @Test void formEndInTemplateFragmentUsesScope() {
        Element template = Jsoup.parseBodyFragment("<template></template>").expectFirst("template");
        template.ownerDocument().outputSettings().prettyPrint(false);
        template.html("<form><div>E</form>F");
        assertEquals("<form><div>E</div></form>F", template.html());
    }

    @Test void templateFragment() {
        // https://github.com/jhy/jsoup/issues/1315
        String html = "<template id=\"lorem-ipsum\"><tr><td>Lorem</td><td>Ipsum</td></tr></template>";
        Document frag = Jsoup.parseBodyFragment(html);
        String want = "<template id=\"lorem-ipsum\"><tr><td>Lorem</td><td>Ipsum</td></tr></template>";
        assertEquals(want, TextUtil.stripNewlines(frag.body().html()));
    }

    @Test void templateInferredForm() {
        // https://github.com/jhy/jsoup/issues/1637 | https://bugs.chromium.org/p/oss-fuzz/issues/detail?id=38987
        Document doc = Jsoup.parse("<template><isindex action>");
        assertNotNull(doc);
        assertEquals("<template><isindex action></isindex></template>",
            TextUtil.stripNewlines(doc.head().html()));
    }

    @Test void doesNotTrimControlCharactersFromTagNames() {
        // https://github.com/jhy/jsoup/issues/1637 | https://bugs.chromium.org/p/oss-fuzz/issues/detail?id=38983
        // The source tag is not a template, so its control character must survive tree building.
        Document doc = Jsoup.parse("<template\u001E><select><input>");
        assertEquals("<template\u001E><select></select><input></template\u001E>",
            TextUtil.stripNewlines(doc.body().html()));
        assertEquals("template\u001E", doc.body().child(0).normalName());
    }

    @Test void templateInLi() {
        // https://github.com/jhy/jsoup/issues/2258
        String html = "<ul><li>L1</li><li>L2 <template><li>T1</li><li>T2</template></li><li>L3</ul>";
        Document doc = Jsoup.parse(html);
        assertEquals("<ul><li>L1</li><li>L2<template><li>T1</li><li>T2</li></template></li><li>L3</li></ul>",
            TextUtil.stripNewlines(doc.body().html()));
    }

    @Test void templateInButton() {
        // https://github.com/jhy/jsoup/issues/2271
        String html = "<button><template><button></button></template></button>";
        Document doc = Jsoup.parse(html);
        assertEquals(html, TextUtil.stripNewlines(doc.body().html()));
    }

    @Test void errorsBeforeHtml() {
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);
        Document doc = Jsoup.parse("<!doctype html><!doctype something></div>", parser);
        ParseErrorList errors = parser.getErrors();
        assertEquals(2, errors.size());
        assertEquals("<1:36>: Unexpected Doctype token [<!doctype something>] when in state [BeforeHtml]", errors.get(0).toString());
        assertEquals("<1:42>: Unexpected EndTag token [</div>] when in state [BeforeHtml]", errors.get(1).toString());
        assertEquals("<!doctype html><html><head></head><body></body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test void afterHeadReAdds() {
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);
        Document doc = Jsoup.parse("<head></head><meta charset=UTF8><p>Hello", parser);
        ParseErrorList errors = parser.getErrors();
        assertEquals(1, errors.size());
        assertEquals("<1:33>: Unexpected StartTag token [<meta  charset=\"UTF8\">] when in state [AfterHead]", errors.get(0).toString());
        assertEquals("<html><head><meta charset=\"UTF8\"></head><body><p>Hello</p></body></html>", TextUtil.stripNewlines(doc.html()));
        // meta gets added back into head
    }

    @Test void mergeHtmlAttributesFromBody() {
        Document doc = Jsoup.parse("<html id=1 class=foo><body><html class=bar data=x><p>One");
        assertEquals("<html id=\"1\" class=\"foo\" data=\"x\"><head></head><body><p>One</p></body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @Test void mergeHtmlNoAttributesFromBody() {
        Document doc = Jsoup.parse("<html id=1 class=foo><body><html><p>One");
        assertEquals("<html id=\"1\" class=\"foo\"><head></head><body><p>One</p></body></html>", TextUtil.stripNewlines(doc.html()));
    }

    @ParameterizedTest @MethodSource("rootAttributeLimitCases")
    void limitsAttributesAcrossRepeatedRootTags(String tagName, boolean trackPosition) {
        StringBuilder html = new StringBuilder("<html><body>");
        int count = MaxAttributes + 10;
        for (int i = 0; i < count; i++)
            html.append('<').append(tagName).append(" a").append(i).append("=v").append(i).append('>');
        html.append("<p>tail</p>");
        Parser parser = Parser.htmlParser().setTrackPosition(trackPosition);

        Document doc = Jsoup.parse(html.toString(), parser);

        Element root = doc.expectFirst(tagName);
        assertEquals(MaxAttributes, root.attributesSize());
        for (int i = 0; i < MaxAttributes; i++)
            assertEquals("v" + i, root.attr("a" + i));
        assertFalse(root.hasAttr("a" + MaxAttributes));
        assertFalse(root.hasAttr("a" + (count - 1)));
        assertEquals(trackPosition, root.attributes().sourceRange("a0").isTracked());
        assertEquals(trackPosition, root.attributes().sourceRange("a" + (MaxAttributes - 1)).isTracked());
        assertEquals("tail", doc.expectFirst("p").text());

        // the parser limit does not restrict attributes added through the DOM API
        root.attr("added", "yes");
        assertEquals(MaxAttributes + 1, root.attributesSize());
        assertEquals("yes", root.attr("added"));
    }

    @ParameterizedTest @MethodSource("rootAttributeLimitCases")
    void limitsMergedRootAttributesWithinOneTag(String tagName, boolean trackPosition) {
        StringBuilder input = new StringBuilder("<" + tagName);
        for (int i = 0; i < MaxAttributes - 1; i++)
            input.append(" a").append(i).append("=v").append(i);
        input.append("><p>before</p>");
        // a duplicate must not consume the final slot; only the first new attribute fits
        input.append('<').append(tagName).append(" a0=replaced last=kept excess=ignored>");
        input.append('<').append(tagName).append(" last=replaced later=ignored><p>after</p>");
        String html = input.toString();
        Parser parser = Parser.htmlParser().setTrackPosition(trackPosition);

        Document doc = Jsoup.parse(html, parser);

        Element root = doc.expectFirst(tagName);
        assertEquals(MaxAttributes, root.attributesSize());
        assertEquals("v0", root.attr("a0"));
        assertEquals("v" + (MaxAttributes - 2), root.attr("a" + (MaxAttributes - 2)));
        assertEquals("kept", root.attr("last"));
        assertFalse(root.hasAttr("excess"));
        assertFalse(root.hasAttr("later"));
        assertEquals("before after", doc.body().text());
        Range.AttributeRange first = root.attributes().sourceRange("a0");
        Range.AttributeRange last = root.attributes().sourceRange("last");
        assertEquals(trackPosition, first.isTracked());
        assertEquals(trackPosition, last.isTracked());
        assertFalse(root.attributes().sourceRange("excess").isTracked());
        if (trackPosition) {
            assertEquals(html.indexOf("a0="), first.nameRange().startPos());
            assertEquals("v0", html.substring(first.valueRange().startPos(), first.valueRange().endPos()));
            assertEquals(html.indexOf("last=kept"), last.nameRange().startPos());
            assertEquals("kept", html.substring(last.valueRange().startPos(), last.valueRange().endPos()));
        }
    }

    static Stream<Arguments> rootAttributeLimitCases() {
        return Stream.of(
            Arguments.of("html", false),
            Arguments.of("html", true),
            Arguments.of("body", false),
            Arguments.of("body", true)
        );
    }

    @Test void supportsRuby() {
        String html = "<ruby><rbc><rb>10</rb><rb>31</rb><rb>2002</rb></rbc><rtc><rt>Month</rt><rt>Day</rt><rt>Year</rt></rtc><rtc><rt>Expiration Date</rt><rp>(*)</rtc></ruby>";
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);
        Document doc = Jsoup.parse(html, parser);
        ParseErrorList errors = parser.getErrors();
        assertEquals(3, errors.size());
        Element ruby = doc.expectFirst("ruby");
        assertEquals(
            "<ruby><rbc><rb>10</rb><rb>31</rb><rb>2002</rb></rbc><rtc><rt>Month</rt><rt>Day</rt><rt>Year</rt></rtc><rtc><rt>Expiration Date</rt><rp>(*)</rp></rtc></ruby>",
            TextUtil.stripNewlines(ruby.outerHtml()));
        assertEquals("<1:38>: Unexpected StartTag token [<rb>] when in state [InBody]", errors.get(2).toString()); // 3 errors from rb in rtc as undefined
    }

    @Test void rubyRpRtImplicitClose() {
        String html = "<ruby><rp>(<rt>Hello<rt>Hello<rp>)</ruby>\n";
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);
        Document doc = Jsoup.parse(html, parser);
        assertEquals(0, parser.getErrors().size());
        Element ruby = doc.expectFirst("ruby");
        assertEquals(
            "<ruby><rp>(</rp><rt>Hello</rt><rt>Hello</rt><rp>)</rp></ruby>",
            TextUtil.stripNewlines(ruby.outerHtml()));
    }

    @Test void rubyScopeError() {
        String html = "<ruby><div><rp>Hello";
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);
        Document doc = Jsoup.parse(html, parser);
        ParseErrorList errors = parser.getErrors();
        assertEquals(2, errors.size());
        Element ruby = doc.expectFirst("ruby");
        assertEquals(
            "<ruby><div><rp>Hello</rp></div></ruby>",
            TextUtil.stripNewlines(ruby.outerHtml()));
        assertEquals("<1:16>: Unexpected StartTag token [<rp>] when in state [InBody]", errors.get(0).toString());
    }

    @Test void errorOnEofIfOpen() {
        String html = "<div>";
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);
        Document doc = Jsoup.parse(html, parser);
        ParseErrorList errors = parser.getErrors();
        assertEquals(1, errors.size());
        assertEquals("Unexpected EOF token [] when in state [InBody]", errors.get(0).getErrorMessage());
    }

    @Test void NoErrorOnEofIfBodyOpen() {
        String html = "<body>";
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);
        Document doc = Jsoup.parse(html, parser);
        ParseErrorList errors = parser.getErrors();
        assertEquals(0, errors.size());
    }

    @Test void htmlClose() {
        // https://github.com/jhy/jsoup/issues/1851
        String html = "<body><div>One</html>Two</div></body>";
        Document doc = Jsoup.parse(html);
        assertEquals("OneTwo", doc.expectFirst("body > div").text());
    }

    @Test void largeTextareaContents() {
        // https://github.com/jhy/jsoup/issues/1929
        StringBuilder sb = new StringBuilder();
        int num = 2000;
        for (int i = 0; i <= num; i++) {
            sb.append("\n<text>foo</text>\n");
        }
        String textContent = sb.toString();
        String sourceHtml = "<textarea>" + textContent + "</textarea>";

        Document doc = Jsoup.parse(sourceHtml);
        Element textArea = doc.expectFirst("textarea");

        assertEquals(textContent.substring(1), textArea.wholeText()); // the initial LF is ignored
    }

    @Test void svgParseTest() {
        String html = "<div><svg viewBox=2><foreignObject><p>One</p></foreignObject></svg></div>";
        Document doc = Jsoup.parse(html);

        assertHtmlNamespace(doc);
        Element div = doc.expectFirst("div");
        assertHtmlNamespace(div);

        Element svg = doc.expectFirst("svg");
        assertTrue(svg.attributes().hasKey("viewBox"));
        assertSvgNamespace(svg);
        assertSvgNamespace(doc.expectFirst("foreignObject"));
        assertHtmlNamespace(doc.expectFirst("p"));

        String serialized = div.html();
        assertEquals("<svg viewBox=\"2\">\n" +
            " <foreignObject>\n" +
            "  <p>One</p>\n" +
            " </foreignObject>\n" +
            "</svg>", serialized);
    }

    @Test void adjustsForeignNameCase() {
        Document doc = Jsoup.parse("<SVG VIEWBOX=one FILTERRES=two><LINEARGRADIENT KEYPOINTS=three UNKNOWN=four />" +
            "<FEDROPSHADOW/><SOLIDCOLOR/></SVG><MATH DEFINITIONURL=five UNKNOWN=six><LINEARGRADIENT/></MATH>");
        Element svg = doc.expectFirst("svg");
        assertEquals("one", svg.attr("viewBox"));
        assertEquals("two", svg.attr("filterres"));
        assertFalse(svg.attributes().hasKey("FILTERRES"));
        Element gradient = svg.child(0);
        assertEquals("linearGradient", gradient.tagName());
        assertEquals("three", gradient.attr("keyPoints"));
        assertEquals("four", gradient.attr("unknown"));
        assertEquals("feDropShadow", svg.child(1).tagName());
        assertEquals("solidcolor", svg.child(2).tagName());

        Element math = doc.expectFirst("math");
        assertEquals("five", math.attr("definitionURL"));
        assertEquals("six", math.attr("unknown"));
        assertEquals("lineargradient", math.child(0).tagName());
    }

    @Test void foreignNameAdjustmentsRespectCaseSettings() {
        String html = "<SVG VIEWBOX=one><LINEARGRADIENT KEYPOINTS=two UNKNOWN=three /></SVG>";
        Element tagPreserved = Jsoup.parse(html, Parser.htmlParser().settings(new ParseSettings(true, false)))
            .expectFirst("svg").child(0);
        assertEquals("LINEARGRADIENT", tagPreserved.tagName());
        assertEquals("two", tagPreserved.attr("keyPoints"));
        assertEquals("three", tagPreserved.attr("unknown"));

        Element attrPreserved = Jsoup.parse(html, Parser.htmlParser().settings(new ParseSettings(false, true)))
            .expectFirst("svg").child(0);
        assertEquals("linearGradient", attrPreserved.tagName());
        assertEquals("two", attrPreserved.attr("KEYPOINTS"));
        assertEquals("three", attrPreserved.attr("UNKNOWN"));

        Element bothPreserved = Jsoup.parse(html, Parser.htmlParser().settings(ParseSettings.preserveCase))
            .expectFirst("svg").child(0);
        assertEquals("LINEARGRADIENT", bothPreserved.tagName());
        assertEquals("two", bothPreserved.attr("KEYPOINTS"));
    }

    @Test void adjustedForeignAttributesDedupe() {
        Element svg = Jsoup.parse("<svg VIEWBOX=first viewBox=second CUSTOM=third custom=fourth></svg>")
            .expectFirst("svg");
        assertEquals(2, svg.attributes().size());
        assertEquals("first", svg.attr("viewBox"));
        assertEquals("third", svg.attr("custom"));
    }

    @Test void svgForeignObjectInParagraph() {
        String html = "<p><svg><foreignObject><div><p>One</p></div></foreignObject></svg></p>";
        Document doc = Jsoup.parse(html);

        Element foreignObject = doc.expectFirst("foreignObject");
        assertSvgNamespace(foreignObject);
        Element div = foreignObject.selectFirst("div");
        assertNotNull(div, "div should stay within foreignObject");
        assertHtmlNamespace(div);
        assertEquals("One", div.expectFirst("p").text());
    }

    @Test void popsForeignElementsForHtmlBreakoutTags() {
        Document doc = Jsoup.parse("<svg><s><p>One</p></s></svg>");

        assertEquals("<svg></svg>\n<s>\n <p>One</p>\n</s>", doc.body().html());
        assertHtmlNamespace(doc.expectFirst("s"));

        Document endTag = Jsoup.parse("<svg><g></p><circle></circle>");
        assertEquals("<svg>\n <g></g>\n</svg>\n<p></p>\n<circle></circle>", endTag.body().html());
        assertHtmlNamespace(endTag.expectFirst("circle"));
    }

    @Test void doesNotPopForeignElementsForOtherEndTags() {
        Document doc = Jsoup.parse("<svg><g></div><circle></circle></g></svg>");

        Element circle = doc.expectFirst("svg > g > circle");
        assertSvgNamespace(circle);
    }

    @Test void mathParseText() {
        String html = "<div><math><mi><p>One</p><svg><text>Blah</text></svg></mi><ms></ms></div>";
        Document doc = Jsoup.parse(html);

        assertHtmlNamespace(doc.expectFirst("div"));
        assertMathNamespace(doc.expectFirst("math"));
        assertMathNamespace(doc.expectFirst("mi"));
        assertHtmlNamespace(doc.expectFirst("p"));
        assertSvgNamespace(doc.expectFirst("svg"));
        assertSvgNamespace(doc.expectFirst("text"));
        assertMathNamespace(doc.expectFirst("ms"));

        String serialized = doc.expectFirst("div").html();
        assertEquals("<math>\n <mi>\n  <p>One</p>\n  <svg>\n   <text>Blah</text>\n  </svg>\n </mi><ms></ms>\n</math>", serialized);
    }

    private static void assertHtmlNamespace(Element el) {
        assertEquals(Parser.NamespaceHtml, el.tag().namespace());
    }

    private static void assertSvgNamespace(Element el) {
        assertEquals(Parser.NamespaceSvg, el.tag().namespace());
    }

    private static void assertMathNamespace(Element el) {
        assertEquals(Parser.NamespaceMathml, el.tag().namespace());
    }

    @Test void mathSvgStyleTest() {
        String html = "<style><img></style><math><svg><style><img></img></style></svg></math>";
        Document doc = Jsoup.parse(html);

        Element htmlStyle = doc.expectFirst("style");
        assertHtmlNamespace(htmlStyle);
        assertEquals("<img>", htmlStyle.data()); // that's not an element, it's data (textish)

        Element svgStyle = doc.expectFirst("svg style");
        assertMathNamespace(svgStyle); // in inherited math namespace as not an HTML integration point
        assertEquals("", svgStyle.html());
        Element breakoutImg = doc.expectFirst("body > img");
        assertHtmlNamespace(breakoutImg); // img breaks out of foreign content

        assertMathNamespace(doc.expectFirst("svg"));
        assertMathNamespace(doc.expectFirst("math"));
    }

    @Test void xmlnsAttributeError() {
        String html = "<p><svg></svg></body>";
        Parser parser = Parser.htmlParser().setTrackErrors(10);
        Document doc = Jsoup.parse(html, parser);
        assertEquals(0, doc.parser().getErrors().size());

        String html2 = "<html xmlns='http://www.w3.org/1999/xhtml'><p xmlns='http://www.w3.org/1999/xhtml'><i xmlns='xhtml'></i></body>";
        Document doc2 = Jsoup.parse(html2, parser);
        assertEquals(1, doc2.parser().getErrors().size());
        assertEquals("Invalid xmlns attribute [xhtml] on tag [i]", parser.getErrors().get(0).getErrorMessage());
    }

    @Test void mathAnnotationSvg() {
        String html = "<math><svg>"; // not in annotation, svg will be in math ns
        Document doc = Jsoup.parse(html);
        assertMathNamespace(doc.expectFirst("math"));
        assertMathNamespace(doc.expectFirst("svg"));

        String html2 = "<math><annotation-xml><svg>"; // svg will be in svg ns
        Document doc2 = Jsoup.parse(html2);
        assertMathNamespace(doc2.expectFirst("math"));
        assertMathNamespace(doc2.expectFirst("annotation-xml"));
        assertSvgNamespace(doc2.expectFirst("svg"));
    }

    @Test void mathHtmlIntegrationPoint() {
        String html = "<math><div>Hello";
        Document doc = Jsoup.parse(html);
        assertMathNamespace(doc.expectFirst("math"));
        assertHtmlNamespace(doc.expectFirst("div"));

        String html2 = "<math><divv>Hello";
        Document doc2 = Jsoup.parse(html2);
        assertMathNamespace(doc2.expectFirst("math"));
        assertMathNamespace(doc2.expectFirst("divv"));

        String html3 = "<math><annotation-xml><divv>Hello";
        Document doc3 = Jsoup.parse(html3);
        assertMathNamespace(doc3.expectFirst("math"));
        assertMathNamespace(doc3.expectFirst("annotation-xml"));
        assertMathNamespace(doc3.expectFirst("divv"));

        String html4 = "<math><annotation-xml encoding=text/html><divv>Hello";
        Document doc4 = Jsoup.parse(html4);
        assertMathNamespace(doc4.expectFirst("math"));
        assertMathNamespace(doc4.expectFirst("annotation-xml"));
        assertHtmlNamespace(doc4.expectFirst("divv"));
    }

    @Test void parseEmojiFromMultipointEncoded() {
        String html = "<img multi='&#55357;&#56495;' single='&#128175;' hexsingle='&#x1f4af;'>";
        Document document = Jsoup.parse(html);
        Element img = document.expectFirst("img");
        assertEquals("\uD83D\uDCAF", img.attr("multi"));
        assertEquals("\uD83D\uDCAF", img.attr("single"));
        assertEquals("\uD83D\uDCAF", img.attr("hexsingle"));

        assertEquals("<img multi=\"\uD83D\uDCAF\" single=\"\uD83D\uDCAF\" hexsingle=\"\uD83D\uDCAF\">", img.outerHtml());

        img.ownerDocument().outputSettings().charset("ascii");
        assertEquals("<img multi=\"&#x1f4af;\" single=\"&#x1f4af;\" hexsingle=\"&#x1f4af;\">", img.outerHtml());
    }

    @Test void tableInPInQuirksMode() {
        // https://github.com/jhy/jsoup/issues/2197
        String html = "<p><span><table><tbody><tr><td><span>Hello table data</span></td></tr></tbody></table></span></p>";
        Document doc = Jsoup.parse(html);
        assertEquals(Document.QuirksMode.quirks, doc.quirksMode());
        assertEquals(
            "<p><span><table><tbody><tr><td><span>Hello table data</span></td></tr></tbody></table></span></p>", // quirks, allows table in p
            TextUtil.normalizeSpaces(doc.body().html())
        );

        // doctype set, no quirks
        html ="<!DOCTYPE html><p><span><table><tbody><tr><td><span>Hello table data</span></td></tr></tbody></table></span></p>";
        doc = Jsoup.parse(html);
        assertEquals(Document.QuirksMode.noQuirks, doc.quirksMode());
        assertEquals(
            "<p><span></span></p><table><tbody><tr><td><span>Hello table data</span></td></tr></tbody></table><p></p>", // no quirks, p gets closed
            TextUtil.normalizeSpaces(doc.body().html())
        );
    }

    @Test void gtAfterTagClose() {
        // https://github.com/jhy/jsoup/issues/2230
        String html = "<div>Div</div<> <a>One<a<b>Hello</b>";
        // this gives us an element "a<b", which is gross, but to the spec & browsers
        Document doc = Jsoup.parse(html);
        Element body = doc.body();
        assertEquals("<div>\n Div <a>One<a<b>Hello</a<b></a>\n</div>", body.html());

        Elements abs = doc.getElementsByTag("a<b");
        assertEquals(1, abs.size());
        Element ab = abs.first();
        assertEquals("Hello", ab.text());
        assertEquals("a<b", ab.tag().normalName());
    }

    @Test void ltInAttrStart() {
        // https://github.com/jhy/jsoup/issues/1483
        String html = "<a before='foo' <junk after='bar'>One</a>";
        Document doc = Jsoup.parse(html);
        assertEquals("<a before=\"foo\" <junk after=\"bar\">One</a>", TextUtil.normalizeSpaces(doc.body().html()));

        Element el = doc.expectFirst("a");
        Attribute attribute = el.attribute("<junk");
        assertNotNull(attribute);
        assertEquals("", attribute.getValue());
    }

    @Test void pseudoAttributeComment() {
        // https://github.com/jhy/jsoup/issues/1938
        String html = "  <h1>before</h1> <div <!--=\"\" id=\"hidden\" --=\"\"> <h1>within</h1> </div> <h1>after</h1>";
        Document doc = Jsoup.parse(html);
        assertEquals("<h1>before</h1><div <!--=\"\" id=\"hidden\" --=\"\"><h1>within</h1></div><h1>after</h1>", TextUtil.normalizeSpaces(doc.body().html()));
        Element div = doc.expectFirst("div");
        assertNotNull(div.attribute("<!--"));
        assertEquals("hidden", div.attr("id"));
        assertNotNull(div.attribute("--"));
    }

    @Test void nullStreamReturnsEmptyDoc() throws IOException {
        // https://github.com/jhy/jsoup/issues/2252
        InputStream stream = null;
        Document doc = Jsoup.parse(stream, null, "");
        // don't want to mark parse(stream) as @Nullable, as it's more useful to show the warning. But support it, for backwards compat
        assertNotNull(doc);
        assertEquals("", doc.title());
    }

    static void assertErrorsContain(String msg, ParseErrorList errors) {
        assertFalse(errors.isEmpty());
        for (ParseError error : errors) {
            if (error.toString().contains(msg)) {
                return;
            }
        }
        fail("Expected to find error message [" + msg + "] in " + errors);
    }

    static void assertErrorsDoNotContain(String msg, ParseErrorList errors) {
        for (ParseError error : errors) {
            if (error.toString().contains(msg)) {
                fail("Did not expect to find error message [" + msg + "] in " + errors);
            }
        }
    }

    @Test void selfClosing() {
        // in HTML spec by default: void tags can be marked self-closing; foreign elements can self close; other instances are errors and the self-close is ignored
        // voids are not serialized as self-closing
        Parser parser = Parser.htmlParser().setTrackErrors(10);
        String html = "<div id=1 /><p>Foo";
        Document doc = Jsoup.parse(html, parser);
        ParseErrorList errors = parser.getErrors();
        assertErrorsContain("<1:13>: Tag [div] cannot be self-closing; not a void tag", errors);
        assertEquals("<div id=\"1\"><p>Foo</p></div>", TextUtil.stripNewlines(doc.body().html()));

        // voids are OK to be self close, but we don't emit them
        html = "<img /><input />";
        doc = Jsoup.parse(html, parser);
        errors = parser.getErrors();
        assertErrorsDoNotContain("cannot be self-closing", errors);
        assertEquals("<img><input>", TextUtil.stripNewlines(doc.body().html()));

        // unknown tags won't be self-closing by default
        html = "<unknown />Foo";
        doc = Jsoup.parse(html, parser);
        errors = parser.getErrors();
        assertErrorsContain("Tag [unknown] cannot be self-closing;", errors);
        assertEquals("<unknown>Foo</unknown>", TextUtil.stripNewlines(doc.body().html()));

        // foreign elements can self close
        html = "<svg /><svg><femerge /><foo /></svg>"; // femerge is known to tagset, foo is not
        doc = Jsoup.parse(html, parser);
        errors = parser.getErrors();
        assertEquals(0, errors.size());
        assertEquals("<svg /><svg><feMerge /><foo /></svg>", TextUtil.stripNewlines(doc.body().html()));
        // check namespace of foo
        Element foo = doc.expectFirst("foo");
        assertEquals(Parser.NamespaceSvg, foo.tag().namespace());
    }

    @Test void canControlSelfClosing() {
        // by supplying a customized tagset, can allow both known and custom tags to self close during parse
        // to be valid HTML, the emit will not include the self-closing, but user can switch to xml
        Parser parser = Parser.htmlParser().setTrackErrors(10).tagSet(TagSet.Html());
        TagSet tags = parser.tagSet();
        Tag custom = tags.valueOf("custom", Parser.NamespaceHtml).set(Tag.SelfClose);
        Tag div = tags.valueOf("div", Parser.NamespaceHtml).set(Tag.SelfClose);

        String html = "<div /><custom /><custom>Foo</custom>";
        Document doc = Jsoup.parse(html, parser);
        ParseErrorList errors = parser.getErrors();
        assertEquals(0, errors.size());
        assertEquals("<div></div><custom></custom><custom>Foo</custom>", TextUtil.stripNewlines(doc.body().html()));

        assertTrue(custom.is(Tag.SeenSelfClose));
        assertTrue(div.is(Tag.SeenSelfClose));

        // in xml syntax will allow those self closes (with customized tagset)
        doc.outputSettings().syntax(Document.OutputSettings.Syntax.xml);
        assertEquals("<div /><custom /><custom>Foo</custom>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test void customVoidTagsBehaveLikeHtmlVoids() {
        Parser parser = Parser.htmlParser().setTrackErrors(10).tagSet(TagSet.Html());
        TagSet tags = parser.tagSet();
        tags.valueOf("voidtag", Parser.NamespaceHtml).set(Tag.Void);

        String html = "<p><voidtag>Hello World</p>";
        Document doc = Jsoup.parse(html, parser);
        assertEquals(0, parser.getErrors().size());

        doc.outputSettings().syntax(Document.OutputSettings.Syntax.html);
        String emittedHtml = TextUtil.stripNewlines(doc.body().html());
        assertEquals("<p><voidtag>Hello World</p>", emittedHtml);
        assertEquals("Hello World", doc.body().text());

        doc.outputSettings().syntax(Document.OutputSettings.Syntax.xml);
        assertEquals("<p><voidtag />Hello World</p>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test void customSelfClosingVoidTagsRoundTrip() {
        Parser parser = Parser.htmlParser().setTrackErrors(10).tagSet(TagSet.Html());
        TagSet tags = parser.tagSet();
        tags.valueOf("selfclosingvoidtag", Parser.NamespaceHtml).set(Tag.Void).set(Tag.SelfClose);

        String html = "<p><selfclosingvoidtag />Hello World</p>";
        Document doc = Jsoup.parse(html, parser);
        assertEquals(0, parser.getErrors().size());

        doc.outputSettings().syntax(Document.OutputSettings.Syntax.html);
        String emittedHtml = TextUtil.stripNewlines(doc.body().html());
        assertEquals("<p><selfclosingvoidtag>Hello World</p>", emittedHtml);

        Document reparsed = Jsoup.parse(emittedHtml, parser);
        reparsed.outputSettings().syntax(Document.OutputSettings.Syntax.html);
        assertEquals(emittedHtml, TextUtil.stripNewlines(reparsed.body().html()));

        doc.outputSettings().syntax(Document.OutputSettings.Syntax.xml);
        assertEquals("<p><selfclosingvoidtag />Hello World</p>", TextUtil.stripNewlines(doc.body().html()));
    }

    @Test void svgScriptParsedAsScriptData() {
        // https://github.com/jhy/jsoup/issues/2320
        String html = "<svg><script>a < b</script></svg>";
        Document doc = Jsoup.parse(html);
        Element script = doc.expectFirst("script");
        assertEquals(Parser.NamespaceSvg, script.tag().namespace);
        assertTrue(script.tag().is(Tag.Data));

        DataNode data = (DataNode) script.childNode(0);
        assertEquals("a < b", data.getWholeData());
    }

    @Test void allowCustomDataInForeignElements() {
        Tag dataTag = new Tag("data", Parser.NamespaceSvg);
        dataTag.set(Tag.Data);
        TagSet tagSet = TagSet.HtmlTagSet.add(dataTag);
        String html = "<svg><data>a < b</data><data id=fragment></data></svg>";
        Document doc = Jsoup.parse(html, Parser.htmlParser().tagSet(tagSet));
        Element data = doc.expectFirst("data");
        assertEquals(Parser.NamespaceSvg, data.tag().namespace);
        assertEquals("", data.text());
        assertEquals("a < b", data.data());
        assertEquals("<data>a < b</data>", data.outerHtml());

        // custom foreign data tags retain their configured fragment state
        Element fragment = doc.expectFirst("#fragment");
        fragment.html("<child></child>");
        assertEquals("<child></child>", fragment.data());
        assertInstanceOf(DataNode.class, fragment.childNode(0));
    }

    @Test void dropsNullsFromBody() {
        // https://github.com/jhy/jsoup/issues/2395
        String html = "<p>\u0000</p><p>\u0000\u0000</p><p>Hi\u0000</p>";

        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);

        Document doc = Jsoup.parse(html, parser);
        assertEquals("<p></p>\n<p></p>\n<p>Hi</p>", doc.body().html());
        assertEquals("Hi", doc.body().text());

        ParseErrorList errors = parser.getErrors();
        assertEquals(4, errors.size());
        assertEquals("<1:4>: Unexpected character '\u0000' in input state [Data]", errors.get(0).toString());
        assertEquals("<1:12>: Unexpected character '\u0000' in input state [Data]", errors.get(1).toString());
        assertEquals("<1:13>: Unexpected character '\u0000' in input state [Data]", errors.get(2).toString());
        assertEquals("<1:23>: Unexpected character '\u0000' in input state [Data]", errors.get(3).toString());
        // todo should we replace that null, for convenience?
    }

    @Test void replacesNullsInForeign() {
        String html = "<svg><text>\u0000</text><text>\u0000\u0000</text><text>Hi\u0000</text></svg>";
        Parser parser = Parser.htmlParser();
        parser.setTrackErrors(10);

        Document doc = Jsoup.parse(html, parser);
        assertEquals("<svg>\n <text>�</text><text>��</text><text>Hi�</text>\n</svg>", doc.body().html());
        assertEquals("���Hi�", doc.body().text());

        ParseErrorList errors = parser.getErrors();
        assertEquals(4, errors.size());
        assertEquals("<1:12>: Unexpected character '\u0000' in input state [Data]", errors.get(0).toString());
        assertEquals("<1:26>: Unexpected character '\u0000' in input state [Data]", errors.get(1).toString());
        assertEquals("<1:27>: Unexpected character '\u0000' in input state [Data]", errors.get(2).toString());
        assertEquals("<1:43>: Unexpected character '\u0000' in input state [Data]", errors.get(3).toString());
    }

    @Nested class DeepHtmlTrees {
        private int depth(Element el) {
            int depth = 0;
            while ((el = el.parent()) != null) {
                depth++;
            }
            return depth;
        }

        /**
         * Parse the HTML code in `contents`, wrapped in enough divs to ensure that the root elements
         * of contents are at depth `startingDepth`.
         */
        private Element parseDeepHtml(int startingDepth, String contents) {
            StringBuilder html = new StringBuilder();
            html.append("<html><body>");
            for (int i = 0; i < startingDepth - 4; i++) {
                html.append("<div>");
            }
            html.append("<div id='container'>");
            html.append(contents);

            Parser parser = Parser.htmlParser();
            Document doc = Jsoup.parse(html.toString(), parser);
            Element container = doc.getElementById("container");
            assertNotNull(container);
            assertEquals(startingDepth - 1, depth(container));

            return container;
        }

        @Test void nestedDivs() {
            Element container = parseDeepHtml(511, "<div><div><div>");

            assertEquals("<div>\n <div></div>\n <div></div>\n</div>", container.html());
        }

        @Test void closingTagOfTagClosedByDepthLimit() {
            // The <a></a> tag would be nested too deep, so it first closes the innermost <span>.
            // This means that the first </span> will close the outer <span>, as it's the only
            // one that is currently open. The last </span> is then just ignored, as there is no
            // open <span> left to close.
            Element container = parseDeepHtml(511, "<span><span><a></a></span><b></b></span>");

            assertEquals("<span><span></span><a></a></span><b></b>", container.html());
        }

        @Test void tableAtDepthLimitWithDirectTd() {
            Element container = parseDeepHtml(512, "<table><td>");

            assertEquals("<table></table>\n<tbody></tbody>\n<tr></tr>\n<td></td>", container.html());
        }

        @Test void tableRightBeforeDepthLimitWithDirectTd() {
            Element container = parseDeepHtml(511, "<table><td>");

            assertEquals("<table>\n <tbody></tbody>\n <tr></tr>\n <td></td>\n</table>", container.html());
        }

        @Test void deepBodyResetWithinMaxDepth() {
            assertDeepBodyReset(255, 512);
        }

        @Test void deepBodyResetBeyondMaxDepth() {
            assertDeepBodyReset(20, 16);
        }

        private void assertDeepBodyReset(int nesting, int maxDepth) {
            StringBuilder html = new StringBuilder("<dl><b>");
            for (int i = 0; i < nesting; i++) {
                html.append("<r>");
            }
            html.append("</body>x</b>");

            Parser parser = Parser.htmlParser().setMaxDepth(maxDepth);
            Document doc = Jsoup.parse(html.toString(), "", parser);
            Elements bodies = doc.select("body");
            assertEquals(1, bodies.size());
            assertEquals("x", bodies.first().text());
            assertEquals(nesting, doc.select("r").size());
        }

        @Test void customDepthLimit() {
            Parser parser = Parser.htmlParser().setMaxDepth(5);
            String input = "<html><body><div><div><div><div><div><div>";

            Document doc = Jsoup.parse(input, parser);
            String expected = new StringBuilder()
                .append("<html>\n")
                .append(" <head></head>\n")
                .append(" <body>\n")
                .append("  <div>\n")
                .append("   <div>\n")
                .append("    <div></div>\n")
                .append("    <div></div>\n")
                .append("    <div></div>\n")
                .append("    <div></div>\n")
                .append("   </div>\n")
                .append("  </div>\n")
                .append(" </body>\n")
                .append("</html>")
                .toString();

            assertEquals(expected, doc.html());
        }

        @Test void formControlsDetachWhenFormTrimmed() {
            Parser parser = Parser.htmlParser().setMaxDepth(3);
            String input = "<form id='f'><div><input name='foo'></div></form>";

            Document doc = Jsoup.parse(input, "", parser);
            Element formEl = doc.getElementById("f");
            assertNotNull(formEl);
            assertTrue(formEl instanceof FormElement);
            FormElement form = (FormElement) formEl;
            assertEquals("", form.html());
            assertEquals(0, form.elements().size());
        }

        @Test void templateModesClearedWhenTrimmed() {
            Parser parser = Parser.htmlParser().setMaxDepth(3);
            String input = "<template id='tmpl'><div><span>One</span></div></template><p>Two</p>";

            Document doc = Jsoup.parse(input, "", parser);
            Element template = doc.getElementById("tmpl");
            assertNotNull(template);
            assertEquals("", template.html());
            Element paragraph = doc.selectFirst("p");
            assertNotNull(paragraph);
            assertEquals("Two", paragraph.text());
        }

        @Test void reconstructFormattingElementsAtDepthLimit() {
            // https://github.com/jhy/jsoup/issues/2680
            // Unclosed formatting elements stay in the active formatting list, then nesting past the
            // depth limit saturates the stack, and a later tag (span) reconstructs them. Reconstructing
            // while the stack is full used to prune the just-inserted elements mid-loop, shrinking the
            // active formatting list under the index-based reconstruction and throwing an
            // IndexOutOfBoundsException. It should instead parse without error.
            StringBuilder html = new StringBuilder("<p><b><i></p>");
            for (int i = 0; i < 8; i++) html.append("<div>");
            html.append("<span></span>");

            Parser parser = Parser.htmlParser().setMaxDepth(5);
            Document doc = assertDoesNotThrow(() -> Jsoup.parse(html.toString(), "", parser));
            assertNotNull(doc.selectFirst("span"));

            // and the originally reported shape against the default depth limit (512)
            StringBuilder deep = new StringBuilder("<html><body><p><b><i><u><em><strong><s><code></p>");
            for (int i = 0; i < 600; i++) deep.append("<div>");
            deep.append("<span></span>");
            Document deepDoc = assertDoesNotThrow(() -> Jsoup.parse(deep.toString()));
            assertNotNull(deepDoc.selectFirst("span"));
        }

        @ParameterizedTest @ValueSource(strings = {"title", "textarea", "custom"})
        void recoversUnclosedRcData(String tagName) {
            // https://github.com/jhy/jsoup/issues/2640
            Parser parser = rcDataRecoverParser(tagName);
            parser.tagSet().valueOf(tagName, Parser.NamespaceHtml).set(Tag.RcData);
            Document doc = Jsoup.parse("<" + tagName + ">One &amp; Two<p>Recovered</p>", parser);

            assertEquals("One & Two", doc.expectFirst(tagName).text());
            assertEquals("Recovered", doc.expectFirst("p").text());
        }

        @ParameterizedTest @ValueSource(strings = {"title", "textarea", "custom"})
        void rcDataRecoveryPreservesClosedContent(String tagName) {
            Parser parser = rcDataRecoverParser(tagName);
            parser.tagSet().valueOf(tagName, Parser.NamespaceHtml).set(Tag.RcData);
            Document doc = Jsoup.parse("<" + tagName + ">One<p>Two</p></" + tagName.toUpperCase(Locale.ROOT)
                + "><p>Outside</p>", parser);

            assertEquals("One<p>Two</p>", doc.expectFirst(tagName).text());
            assertEquals(1, doc.select("p").size());
            assertEquals("Outside", doc.expectFirst("p").text());
        }

        @Test void rcDataRecoveryIsPerTag() {
            Parser parser = rcDataRecoverParser("title");
            Document doc = Jsoup.parse("<title>Title<body><textarea>One<p>Two", parser);

            assertEquals("Title", doc.title());
            assertEquals("One<p>Two", doc.expectFirst("textarea").text());
            assertTrue(doc.select("p").isEmpty());
        }

        @ParameterizedTest @ValueSource(strings = {"script", "style"})
        void rcDataRecoveryDoesNotAffectRawtext(String tagName) {
            Parser parser = rcDataRecoverParser(tagName);
            Document doc = Jsoup.parse("<" + tagName + ">One<p>Two", parser);

            assertEquals("One<p>Two", doc.expectFirst(tagName).data());
            assertTrue(doc.select("p").isEmpty());
        }

        @Test void rcDataRecoveryWaitsUntilRemainderIsBuffered() {
            Parser parser = rcDataRecoverParser("title");
            String padding = StringUtil.padding(CharacterReader.BufferSize * 2, -1);
            Document doc = Jsoup.parse("<title>One<body>" + padding + "<p>Recovered</p>", parser);

            // the earlier body tag was consumed as text before EOF was buffered; only the later p can be recovered
            assertEquals("One<body>", doc.title());
            assertEquals("Recovered", doc.expectFirst("p").text());
        }

        @Test void rcDataRecoveryPreservesClosingTagBeyondBuffer() {
            Parser parser = rcDataRecoverParser("title");
            String padding = StringUtil.padding(CharacterReader.BufferSize * 2, -1);
            Document doc = Jsoup.parse("<title>One<p>Two" + padding + "</TiTlE><p>Outside</p>", parser);

            assertEquals("One<p>Two", doc.title());
            assertEquals(1, doc.select("p").size());
            assertEquals("Outside", doc.expectFirst("p").text());
        }

        @Test void rcDataRecoveryContinuesPastUnmatchedClosingSequence() {
            Parser parser = rcDataRecoverParser("title");
            Document doc = Jsoup.parse("<title>One<b>Two</titlex><p>Recovered</p>", parser);

            // </titlex> starts with </title, so recovery waits until the next start tag
            assertEquals("One<b>Two</titlex>", doc.title());
            assertEquals("Recovered", doc.expectFirst("p").text());
        }
    }

    private static Parser rcDataRecoverParser(String tagName) {
        Parser parser = Parser.htmlParser();
        parser.tagSet().valueOf(tagName, Parser.NamespaceHtml).set(Tag.RcDataRecover);
        return parser;
    }
}
