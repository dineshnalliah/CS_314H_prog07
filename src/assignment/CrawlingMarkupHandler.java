package assignment;

import java.net.MalformedURLException;
import java.net.URL;
import java.util.*;
import java.util.regex.Pattern;

import org.attoparser.simple.AbstractSimpleMarkupHandler;

/**
 * A markup handler which is called by the Attoparser markup parser as it parses the input;
 * responsible for building the actual web index.
 *
 * For each page it:
 * <ul>
 *   <li>collects the visible text, splits it into words (see {@link WebIndex#splitWords}) and
 *       records the position of every word, adding the page to the index when it ends;</li>
 *   <li>collects the links ({@code <a href>}, {@code <area href>}, {@code <frame src>},
 *       {@code <iframe src>}) that point at HTML pages, for the crawler to visit later.</li>
 * </ul>
 *
 * Text handling: the parser may deliver one piece of text in several chunks, so text is buffered
 * and only split into words when something else happens (a tag, a comment, or the end of the
 * document). Every tag and comment therefore acts as a word separator. Text inside
 * {@code <script>} and {@code <style>} is not shown to the reader, so it is not indexed. HTML
 * entities such as {@code &amp;} or {@code &#39;} are treated as separators, so their names never
 * become words.
 */
public class CrawlingMarkupHandler extends AbstractSimpleMarkupHandler {

    /** Matches HTML character references such as &amp;amp; &amp;nbsp; &amp;#39; &amp;#x27;. */
    private static final Pattern ENTITY = Pattern.compile("&#?[A-Za-z0-9]+;");

    /** File extensions of pages worth crawling. */
    private static final Set<String> HTML_EXTENSIONS = Set.of("html", "htm");

    /** The index being built; holds every page parsed so far. */
    private final WebIndex index = new WebIndex();

    /** Links found since the last call to {@link #newURLs}. */
    private List<URL> foundURLs = new ArrayList<>();

    /** URL of the page currently being parsed (used to resolve relative links). */
    private URL currentURL;

    // ---- State for the page currently being parsed (reset at the start of every document) ----

    /** Each word on the current page mapped to the positions at which it appears. */
    private Map<String, List<Integer>> pageWords = new HashMap<>();

    /** Position that the next word on the current page will get. */
    private int nextPosition = 0;

    /** Text received but not yet split into words. */
    private final StringBuilder textBuffer = new StringBuilder();

    /** True while inside a script or style element, whose text is not indexed. */
    private boolean inHiddenElement = false;

    public CrawlingMarkupHandler() {}

    /**
     * Tells the handler which page is about to be parsed. Must be called before each page so that
     * the page is indexed under the right URL and relative links resolve correctly.
     */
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
        flushText();
        if (isHiddenElement(elementName)) {
            inHiddenElement = true;
        }
        collectLink(elementName, attributes);
    }

    /**
     * Called for tags with no closing part, such as {@code <img>}, {@code <br/>} or {@code <frame>}.
     */
    @Override
    public void handleStandaloneElement(String elementName, Map<String, String> attributes,
                                        boolean minimized, int line, int col) {
        flushText();
        collectLink(elementName, attributes);
    }

    /** Called when the parser opens an element the page left out (e.g. a missing tbody). */
    @Override
    public void handleAutoOpenElement(String elementName, Map<String, String> attributes, int line, int col) {
        flushText();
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

    /** Called when the parser closes an element the page did not close itself. */
    @Override
    public void handleAutoCloseElement(String elementName, int line, int col) {
        endElement(elementName);
    }

    /** Called for a closing tag that has no matching opening tag. */
    @Override
    public void handleUnmatchedCloseElement(String elementName, int line, int col) {
        endElement(elementName);
    }

    /** Comments are not indexed, but they do separate the words around them. */
    @Override
    public void handleComment(char[] buffer, int offset, int len, int line, int col) {
        flushText();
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

    // ------------------------------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------------------------------

    /** Shared logic for every kind of closing tag. */
    private void endElement(String elementName) {
        flushText();
        if (isHiddenElement(elementName)) {
            inHiddenElement = false;
        }
    }

    /** @return true for elements whose text content is never displayed. */
    private static boolean isHiddenElement(String elementName) {
        return elementName.equalsIgnoreCase("script") || elementName.equalsIgnoreCase("style");
    }

    /** Splits the buffered text into words and records each word's position on the page. */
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

    /** If the element is a link to an HTML page, remembers the (absolute) URL it points to. */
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
            URL url = normalize(new URL(currentURL, target.trim()));
            if (isCrawlable(url)) {
                foundURLs.add(url);
            }
        } catch (MalformedURLException e) {
            // Not a URL we understand (e.g. "javascript:..."); ignore it.
        }
    }

    /** Looks up an attribute by name, ignoring case (the parser keeps the page's own casing). */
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

    /**
     * Puts a URL in a standard form so the same page is always written the same way: the
     * "#fragment" is removed (it only names a spot inside the page), and for local files the
     * "?query" is removed too, since a file ignores it.
     */
    public static URL normalize(URL url) throws MalformedURLException {
        String file = url.getProtocol().equals("file") ? url.getPath() : url.getFile();
        return new URL(url.getProtocol(), url.getHost(), url.getPort(), file);
    }

    /**
     * @return true if the URL is a web or file URL that looks like an HTML page. Images, archives,
     *         "mailto:" links and so on are skipped. Web URLs without a file extension (like
     *         "http://host/dir/") are usually pages, so they are kept; for local files they are
     *         directories, so they are not.
     */
    public static boolean isCrawlable(URL url) {
        String protocol = url.getProtocol();
        if (!protocol.equals("http") && !protocol.equals("https") && !protocol.equals("file")) {
            return false;
        }

        String path = url.getPath();
        String lastSegment = path.substring(path.lastIndexOf('/') + 1);
        int dot = lastSegment.lastIndexOf('.');
        if (dot < 0) {
            return !protocol.equals("file");
        }
        String extension = lastSegment.substring(dot + 1).toLowerCase(Locale.ROOT);
        return HTML_EXTENSIONS.contains(extension);
    }
}
