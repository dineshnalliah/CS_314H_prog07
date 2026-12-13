package assignment;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.*;
import java.util.regex.Pattern;

import org.attoparser.simple.AbstractSimpleMarkupHandler;

/**
 * A markup handler which is called by the Attoparser markup parser as it parses the input;
 * responsible for building the actual web index.
 */
// We use the parser's callbacks to:
//   - collect the visible text, split it into words, and record each word's position
//   - collect links so the crawler can visit them later
//
// Text can arrive in several chunks, so we buffer it and only split it into words when we hit
// a block tag (like <p>, <div>, <br>) or the end of the page. Inline tags (like <a>, <b>, <span>)
// and comments don't split words, same as in a browser:
//   <p>butter<a></a>fly</p>   -> "butterfly"
//   <p>butter</p><a>fly</a>   -> "butter", "fly"
// Text inside <script> and <style> isn't shown on the page, so we skip it.
public class CrawlingMarkupHandler extends AbstractSimpleMarkupHandler {

    // matches HTML codes like &amp; &nbsp; &#39; so we can blank them out
    private static final Pattern ENTITY = Pattern.compile("&#?[A-Za-z0-9]+;");

    // tags that start a new line or box on the page, so they separate the words around them.
    // any other tag (a, b, i, span, font...) is inline and words can run right through it.
    // script and style aren't here since they're invisible, so "butter<script>..</script>fly" is one word
    private static final Set<String> BLOCK_ELEMENTS = Set.of(
            "html", "head", "title", "body", "p", "div", "br", "hr", "h1", "h2", "h3", "h4", "h5", "h6",
            "ul", "ol", "li", "dl", "dt", "dd", "table", "caption", "thead", "tbody", "tfoot", "tr", "td",
            "th", "blockquote", "pre", "address", "center", "form", "fieldset", "legend", "select",
            "option", "textarea", "button", "input", "img", "frame", "frameset", "iframe", "noscript",
            "header", "footer", "nav", "section", "article", "aside", "main", "figure", "figcaption",
            "object", "embed");

    // file types we're willing to crawl
    private static final Set<String> HTML_EXTENSIONS = Set.of("html", "htm");

    // the index we're building
    private final WebIndex index = new WebIndex();

    // links found since the crawler last asked
    private List<URL> foundURLs = new ArrayList<>();

    // the page being parsed right now
    private URL currentURL;

    // --- stuff for the current page, reset at the start of each page ---

    // each word on the page -> the positions it shows up at
    private Map<String, List<Integer>> pageWords = new HashMap<>();

    // position the next word will get
    private int nextPosition = 0;

    // text we've read but haven't split into words yet
    private final StringBuilder textBuffer = new StringBuilder();

    // true while we're inside <script> or <style>
    private boolean inHiddenElement = false;

    public CrawlingMarkupHandler() {}

    // the crawler calls this before each page so we know its URL
    public void setCurrentURL(URL url) {
        currentURL = url;
    }

    /**
    * This method returns the complete index that has been crawled thus far when called.
    */
    public Index getIndex() {
        return index;
    }

    /**
    * This method returns any new URLs found to the Crawler; upon being called, the set of new URLs
    * should be cleared.
    */
    public List<URL> newURLs() {
        List<URL> result = foundURLs;
        foundURLs = new ArrayList<>();
        return result;
    }

    /**
    * Called when the parser first starts reading a document.
    * @param startTimeNanos  the current time (in nanoseconds) when parsing starts
    * @param line            the line of the document where parsing starts
    * @param col             the column of the document where parsing starts
    */
    // new page, so reset everything
    @Override
    public void handleDocumentStart(long startTimeNanos, int line, int col) {
        pageWords = new HashMap<>();
        nextPosition = 0;
        textBuffer.setLength(0);
        inHiddenElement = false;
    }

    /**
    * Called when the parser finishes reading a document.
    * @param endTimeNanos    the current time (in nanoseconds) when parsing ends
    * @param totalTimeNanos  the difference between current times at the start
    *                        and end of parsing
    * @param line            the line of the document where parsing ends
    * @param col             the column of the document where the parsing ends
    */
    // page finished, so add it to the index
    @Override
    public void handleDocumentEnd(long endTimeNanos, long totalTimeNanos, int line, int col) {
        flushText();
        if (currentURL != null) {
            index.addPage(currentURL, pageWords);
        }
    }

    /**
    * Called at the start of any tag.
    * @param elementName the element name (such as "div")
    * @param attributes  the element attributes map, or null if it has no attributes
    * @param line        the line in the document where this elements appears
    * @param col         the column in the document where this element appears
    */
    @Override
    public void handleOpenElement(String elementName, Map<String, String> attributes, int line, int col) {
        splitWordsAt(elementName);
        if (isHiddenElement(elementName)) {
            inHiddenElement = true;
        }
        collectLink(elementName, attributes);
    }

    // a tag with no closing part, like <img>, <br/> or <area>
    @Override
    public void handleStandaloneElement(String elementName, Map<String, String> attributes,
                                        boolean minimized, int line, int col) {
        splitWordsAt(elementName);
        collectLink(elementName, attributes);
    }

    // a tag the parser added itself because the page left it out
    @Override
    public void handleAutoOpenElement(String elementName, Map<String, String> attributes, int line, int col) {
        splitWordsAt(elementName);
    }

    /**
    * Called at the end of any tag.
    * @param elementName the element name (such as "div").
    * @param line        the line in the document where this elements appears.
    * @param col         the column in the document where this element appears.
    */
    @Override
    public void handleCloseElement(String elementName, int line, int col) {
        endElement(elementName);
    }

    // a tag the parser closed itself because the page didn't
    @Override
    public void handleAutoCloseElement(String elementName, int line, int col) {
        endElement(elementName);
    }

    // a closing tag with no matching opening tag
    @Override
    public void handleUnmatchedCloseElement(String elementName, int line, int col) {
        endElement(elementName);
    }

    /**
    * Called whenever characters are found inside a tag. Note that the parser is not
    * required to return all characters in the tag in a single chunk. Whitespace is
    * also returned as characters.
    * @param ch      buffer containint characters; do not modify this buffer
    * @param start   location of 1st character in ch
    * @param length  number of characters in ch
    */
    @Override
    public void handleText(char[] ch, int start, int length, int line, int col) {
        if (!inHiddenElement) {
            textBuffer.append(ch, start, length);
        }
    }

    // --- helpers ---

    // same thing for every kind of closing tag
    private void endElement(String elementName) {
        splitWordsAt(elementName);
        if (isHiddenElement(elementName)) {
            inHiddenElement = false;
        }
    }

    // ends the current word if this is a block tag, inline tags leave it alone
    private void splitWordsAt(String elementName) {
        if (BLOCK_ELEMENTS.contains(elementName.toLowerCase(Locale.ROOT))) {
            flushText();
        }
    }

    // script and style text never shows up on the page
    private static boolean isHiddenElement(String elementName) {
        return elementName.equalsIgnoreCase("script") || elementName.equalsIgnoreCase("style");
    }

    // splits the buffered text into words and records where each one is
    private void flushText() {
        if (textBuffer.length() == 0) {
            return;
        }
        String text = ENTITY.matcher(textBuffer).replaceAll(" ");
        textBuffer.setLength(0);

        for (String word : WebIndex.splitWords(text)) {
            pageWords.computeIfAbsent(word, w -> new ArrayList<>()).add(nextPosition);
            nextPosition++;
        }
    }

    // if this tag is a link to an HTML page, save the full URL for later
    private void collectLink(String elementName, Map<String, String> attributes) {
        String target;
        if (elementName.equalsIgnoreCase("a") || elementName.equalsIgnoreCase("area")) {
            target = getAttribute(attributes, "href");
        } else if (elementName.equalsIgnoreCase("frame") || elementName.equalsIgnoreCase("iframe")) {
            target = getAttribute(attributes, "src");
        } else {
            return;
        }
        if (target == null || target.trim().isEmpty()) {
            return;
        }

        try {
            // turns relative links like "../x.html" into full URLs
            URL url = normalize(new URL(currentURL, target.trim()));
            if (isCrawlable(url)) {
                foundURLs.add(url);
            }
        } catch (MalformedURLException e) {
            // something like "javascript:..." that isn't a real link, ignore it
        }
    }

    // looks up an attribute ignoring case, since pages write HREF, href, Href...
    private static String getAttribute(Map<String, String> attributes, String name) {
        if (attributes == null) {
            return null;
        }
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    // cleans up a URL so the same page always looks the same:
    // drops the #section part, and for local files also drops ?query since files ignore it
    public static URL normalize(URL url) throws MalformedURLException {
        String file = url.getProtocol().equals("file") ? url.getPath() : url.getFile();
        return new URL(url.getProtocol(), url.getHost(), url.getPort(), file);
    }

    // true if the URL looks like an HTML page we should crawl
    // (skips images, zips, mailto links, etc.)
    public static boolean isCrawlable(URL url) {
        String protocol = url.getProtocol();
        if (!protocol.equals("http") && !protocol.equals("https") && !protocol.equals("file")) {
            return false;
        }

        String path = url.getPath();
        String lastSegment = path.substring(path.lastIndexOf('/') + 1);
        int dot = lastSegment.lastIndexOf('.');
        if (dot < 0) {
            // no extension: on the web that's usually a page, but locally it's a folder
            return !protocol.equals("file");
        }
        String extension = lastSegment.substring(dot + 1).toLowerCase(Locale.ROOT);
        return HTML_EXTENSIONS.contains(extension);
    }
}