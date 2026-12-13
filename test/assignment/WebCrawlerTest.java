package assignment;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/*
 * Any comments and methods here are purely descriptions or suggestions.
 * This is your test file. Feel free to change this as much as you want.
 */
// Tests for the crawler, index and query engine.
// Most tests use a small hand-made website where we know the right answers.
// The last one makes a big random website and checks random queries against a slow, simple answer.
public class WebCrawlerTest {

    @TempDir
    static Path webDir;

    private static WebIndex index;
    private static WebQueryEngine engine;

    // This will run ONCE before all other tests. It can be useful to setup up
    // global variables and anything needed for all of the tests.
    // Here it writes the small test website and crawls it once.
    @BeforeAll
    public static void setupAll() throws IOException {
        write("index.html",
                "<html><head><title>Home Page</title>"
                + "<style>.hidden { color: red; }</style>"
                + "<script>var secretscript = '<b>x</b>';</script></head>"
                + "<body><p>Welcome to the Wealth and Fame site.</p>"
                + "<p>Rosencrantz &amp; Guildenstern are dead.</p>"
                + "<a href=\"a.html\">A</a> <A HREF=\"sub/b.html#top\">B</A> "
                + "<a href=\"missing.html\">broken link</a> <a href=\"pic.gif\">picture</a> "
                + "<a href=\"mailto:someone@example.com\">mail</a> "
                + "<a href=\"http://example.com/elsewhere.html\">outside</a>"
                + "<map name=\"nav\"><area shape=\"rect\" coords=\"0,0,9,9\" href=\"d.html\"></map>"
                + "<!-- commentword --></body></html>");
        write("a.html",
                "<html><body>John Paul George and Ringo. Happiness is a warm puppy. "
                + "Don't panic! <a href=\"index.html\">home</a> "
                + "<a href=\"./sub/../a.html\">myself</a></body></html>");
        write("sub/b.html",
                "<html><body><p>john george paul</p><p>snufflelupagus wealth</p>"
                + "<a href=\"../index.html\">home</a> <a href=\"c.html\">c</a></body></html>");
        write("sub/c.html",
                "<html><body><p>Naughty <b>bear</b>. Wealth without fame.</p></body></html>");
        write("d.html", "<html><body>Reached only through an image map.</body></html>");
        write("orphan.html", "<html><body>orphan wealth</body></html>"); // nothing links to this

        index = WebCrawler.crawl(List.of(url("index.html")));
        engine = WebQueryEngine.fromIndex(index);
    }

    // ===== crawler =====

    @Test
    public void testCrawlsExactlyTheLinkedPages() {
        // shouldn't include orphan.html, missing.html, pic.gif, the mailto, or the outside site.
        // a.html is linked two different ways but should only show up once.
        // d.html is only linked from an image map <area> tag
        assertEquals(5, index.numPages());
        assertEquals(Set.of("index.html", "a.html", "b.html", "c.html", "d.html"),
                query("(wealth | !wealth)"));
    }

    @Test
    public void testScriptStyleCommentsAndEntitiesAreNotIndexed() {
        assertEquals(Set.of(), query("secretscript"));
        assertEquals(Set.of(), query("hidden"));
        assertEquals(Set.of(), query("commentword"));
        assertEquals(Set.of(), query("amp"));
        assertEquals(Set.of("index.html"), query("(rosencrantz & guildenstern)"));
    }

    @Test
    public void testTitleIsIndexed() {
        assertEquals(Set.of("index.html"), query("\"home page\""));
    }

    @Test
    public void testIndexSurvivesSaveAndLoad() throws Exception {
        String file = webDir.resolve("test-index.db").toString();
        index.save(file);
        WebQueryEngine loaded = WebQueryEngine.fromIndex((WebIndex) Index.load(file));
        assertEquals(engine.query("(wealth & fame)").size(), loaded.query("(wealth & fame)").size());
        assertEquals(5, ((WebIndex) Index.load(file)).numPages());
    }

    @Test
    public void testInlineTagsJoinWordsAndBlockTagsSplitThem(@TempDir Path dir) throws IOException {
        // each page links to the next so they all get crawled
        String[] bodies = {
            "<p>butter<a></a>fly</p>",                  // p0: inline tag -> butterfly
            "<p>butter</p><a>fly</a>",                  // p1: block tag -> butter, fly
            "<p>sun<b>flower</b></p>",                  // p2: inline -> sunflower
            "<p>rain<!-- note -->bow</p>",              // p3: comment -> rainbow
            "<p>pan<script>var x;</script>cake</p>",    // p4: invisible script -> pancake
            "<p>moon<br>light</p>",                     // p5: line break -> moon, light
            "<ul><li>star</li><li>fish</li></ul>",      // p6: list items -> star, fish
        };
        for (int i = 0; i < bodies.length; i++) {
            String next = i + 1 < bodies.length ? "<div><a href=\"p" + (i + 1) + ".html\">next</a></div>" : "";
            Files.writeString(dir.resolve("p" + i + ".html"), "<html><body>" + bodies[i] + next + "</body></html>");
        }
        WebQueryEngine e = WebQueryEngine.fromIndex(
                WebCrawler.crawl(List.of(dir.resolve("p0.html").toUri().toURL())));

        assertEquals(Set.of("p0.html"), fileNames(e.query("butterfly")));
        assertEquals(Set.of("p1.html"), fileNames(e.query("butter")));
        assertEquals(Set.of("p1.html"), fileNames(e.query("fly")));
        assertEquals(Set.of("p1.html"), fileNames(e.query("\"butter fly\"")));

        assertEquals(Set.of("p2.html"), fileNames(e.query("sunflower")));
        assertEquals(Set.of("p3.html"), fileNames(e.query("rainbow")));
        assertEquals(Set.of("p4.html"), fileNames(e.query("pancake")));
        assertEquals(Set.of(), fileNames(e.query("(sun | flower | rain | bow | pan | cake | x)")));

        assertEquals(Set.of("p5.html"), fileNames(e.query("(moon & light)")));
        assertEquals(Set.of(), fileNames(e.query("moonlight")));
        assertEquals(Set.of("p6.html"), fileNames(e.query("(star & fish)")));
        assertEquals(Set.of(), fileNames(e.query("starfish")));
    }

    // ===== queries =====

    @Test
    public void testSingleWordIsCaseInsensitive() {
        assertEquals(Set.of("b.html"), query("snufflelupagus"));
        assertEquals(Set.of("b.html"), query("SnuffleLupagus"));
        assertEquals(Set.of(), query("hoojiedoober"));
    }

    @Test
    public void testAndOr() {
        assertEquals(Set.of("index.html", "c.html"), query("(wealth & fame)"));
        assertEquals(Set.of("a.html", "c.html"), query("(naughty | happiness)"));
        assertEquals(Set.of("index.html", "a.html", "c.html"), query("((wealth & fame) | happiness)"));
        assertEquals(Set.of("index.html", "a.html", "c.html"), query("(happiness | (wealth & fame))"));
    }

    @Test
    public void testNegation() {
        assertEquals(Set.of("a.html", "d.html"), query("!wealth"));
        assertEquals(Set.of("b.html"), query("(wealth & !fame)"));
        assertEquals(Set.of("a.html", "b.html", "d.html"), query("(!fame | snufflelupagus)"));
        assertEquals(Set.of("a.html", "d.html"), query("!(wealth | naughty)")); // negating a whole group
        assertEquals(query("wealth"), query("!!wealth"));    // two !'s cancel out
        assertEquals(query("wealth"), query("!(!wealth)"));
        assertEquals(query("!wealth"), query("!!!wealth"));
    }

    @Test
    public void testPhrases() {
        assertEquals(Set.of("a.html"), query("\"john paul george\""));
        assertEquals(Set.of("b.html"), query("\"john george paul\""));
        assertEquals(Set.of("a.html"), query("\"PAUL george\""));
        assertEquals(Set.of("c.html"), query("\"naughty bear\""));        // works across a <b> tag
        assertEquals(Set.of("b.html"), query("\"paul snufflelupagus\"")); // and across paragraphs
        assertEquals(Set.of(), query("\"george john\""));
        assertEquals(Set.of("b.html"), query("(\"john george\" & wealth)"));
    }

    @Test
    public void testImplicitAnd() {
        assertEquals(Set.of("a.html", "b.html"), query("john paul"));
        assertEquals(Set.of("b.html"), query("john \"george paul\""));
        assertEquals(Set.of("b.html"), query("john !ringo"));
        assertEquals(Set.of("index.html", "c.html"), query("(wealth & fame) !snufflelupagus"));
    }

    @Test
    public void testPunctuationSeparatesQueryWords() {
        // punctuation splits words like it does in page text, and the parts get ANDed
        assertEquals(query("(don & t)"), query("don't"));
        assertEquals(Set.of("a.html", "b.html"), query("john-paul"));
        assertEquals(Set.of("a.html", "b.html"), query("john,paul"));
        assertEquals(query("wealth"), query("wealth -"));  // punctuation alone is ignored
        assertEquals(Set.of(), query("panic!"));          // ! is always an operator
        assertEquals(Set.of("b.html"), query("john!ringo")); // so this means john & !ringo
    }

    @Test
    public void testExtremeQueriesDoNotCrash() {
        String deep = "(".repeat(5000) + "wealth" + ")".repeat(5000);
        assertDoesNotThrow(() -> engine.query(deep));
        assertEquals(query("wealth"), query("!".repeat(20000) + "wealth")); // even number of !'s
        assertEquals(query("!wealth"), query("!".repeat(20001) + "wealth"));
        assertDoesNotThrow(() -> engine.query("wealth ".repeat(20000)));
    }

    @Test
    public void testOptionalParentheses() {
        assertEquals(Set.of("index.html", "c.html"), query("wealth & fame"));
        assertEquals(Set.of("index.html", "a.html", "c.html"), query("wealth & fame | happiness"));
    }

    @Test
    public void testMalformedAndEmptyQueriesReturnNothing() {
        for (String bad : new String[] {"", "   ", "(wealth & fame", "wealth &", "&", "()",
                ")", "(wealth | )", "\"unclosed phrase", "\"\"", "!", "wealth)", null}) {
            assertTrue(engine.query(bad).isEmpty(), "query: " + bad);
        }
    }

    // ===== random website =====

    // makes a random website, crawls it, and checks random queries against answers
    // worked out directly from the words we wrote into each page
    @Test
    public void testRandomWebMatchesBruteForce(@TempDir Path dir) throws IOException {
        Random random = new Random(314);
        String[] vocab = {"alpha", "beta", "gamma", "delta", "epsilon", "zeta", "eta", "theta",
                "iota", "kappa", "lambda", "mu"};
        int numPages = 300;

        List<List<String>> pageWords = new ArrayList<>();
        for (int i = 0; i < numPages; i++) {
            List<String> words = new ArrayList<>();
            StringBuilder html = new StringBuilder("<html><body><p>");
            int length = 5 + random.nextInt(40);
            for (int w = 0; w < length; w++) {
                String word = vocab[random.nextInt(vocab.length)];
                words.add(word);
                html.append(random.nextBoolean() ? word : word.toUpperCase()).append(' ');
                if (random.nextInt(10) == 0) {
                    html.append("</p><p>");
                }
            }
            html.append("</p>");
            // linking each page to the next keeps them all reachable, extra random links make loops
            html.append("<a href=\"p").append((i + 1) % numPages).append(".html\">next</a>");
            for (int l = 0; l < 3; l++) {
                html.append("<a href=\"p").append(random.nextInt(numPages)).append(".html\">x</a>");
            }
            html.append("</body></html>");
            Files.writeString(dir.resolve("p" + i + ".html"), html.toString());
            pageWords.add(words);
        }

        WebIndex randomIndex = WebCrawler.crawl(List.of(dir.resolve("p0.html").toUri().toURL()));
        WebQueryEngine randomEngine = WebQueryEngine.fromIndex(randomIndex);
        assertEquals(numPages, randomIndex.numPages());

        for (int trial = 0; trial < 500; trial++) {
            String a = vocab[random.nextInt(vocab.length)];
            String b = vocab[random.nextInt(vocab.length)];
            String query;
            Set<String> expected = new HashSet<>();

            int kind = random.nextInt(6);
            for (int i = 0; i < numPages; i++) {
                List<String> words = pageWords.get(i);
                boolean match;
                switch (kind) {
                    case 0:  match = words.contains(a); break;
                    case 1:  match = words.contains(a) && words.contains(b); break;
                    case 2:  match = words.contains(a) || words.contains(b); break;
                    case 3:  match = words.contains(a) && !words.contains(b); break;
                    case 4:  match = Collections.indexOfSubList(words, List.of(a, b)) >= 0; break;
                    default: match = words.contains(a) && words.contains(b); break;
                }
                if (match) {
                    expected.add("p" + i + ".html");
                }
            }
            switch (kind) {
                case 0:  query = a; break;
                case 1:  query = "(" + a + " & " + b + ")"; break;
                case 2:  query = "(" + a + " | " + b + ")"; break;
                case 3:  query = "(" + a + " & !" + b + ")"; break;
                case 4:  query = "\"" + a + " " + b + "\""; break;
                default: query = a + " " + b; break;
            }

            assertEquals(expected, fileNames(randomEngine.query(query)), "query: " + query);
        }
    }

    // ===== helpers =====

    // runs a query on the small test website and returns the file names of the results
    private static Set<String> query(String q) {
        return fileNames(engine.query(q));
    }

    private static Set<String> fileNames(Collection<Page> pages) {
        Set<String> names = new HashSet<>();
        for (Page page : pages) {
            String path = page.getURL().getPath();
            names.add(path.substring(path.lastIndexOf('/') + 1));
        }
        return names;
    }

    private static void write(String name, String html) throws IOException {
        Path file = webDir.resolve(name);
        Files.createDirectories(file.getParent());
        Files.write(file, html.getBytes(StandardCharsets.UTF_8));
    }

    private static URL url(String name) throws IOException {
        return webDir.resolve(name).toUri().toURL();
    }
}