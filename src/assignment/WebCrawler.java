package assignment;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

import org.attoparser.simple.*;
import org.attoparser.config.ParseConfiguration;

/**
 * The entry-point for WebCrawler; takes in a list of URLs to start crawling from and saves an index
 * to index.db.
 *
 * The crawl is a breadth-first search over the link graph. Every URL is visited at most once, and
 * only URLs on the same protocol and host as one of the starting URLs are followed, so a crawl of a
 * local copy of a site never wanders off onto the real web. A page that cannot be read (for
 * example a broken link) is skipped without stopping the crawl.
 */
public class WebCrawler {

    /**
    * The WebCrawler's main method starts crawling a set of pages.  You can change this method as
    * you see fit, as long as it takes URLs as inputs and saves an Index at "index.db".
    */
    public static void main(String[] args) {
        // Basic usage information
        if (args.length == 0) {
            System.err.println("Error: No URLs specified.");
            System.exit(1);
        }

        List<URL> seeds = new ArrayList<>();
        for (String url : args) {
            try {
                seeds.add(new URL(url));
            } catch (MalformedURLException e) {
                // Throw this one out!
                System.err.printf("Error: URL '%s' was malformed and will be ignored!%n", url);
            }
        }
        if (seeds.isEmpty()) {
            System.err.println("Error: No valid URLs specified.");
            System.exit(1);
        }

        try {
            crawl(seeds).save("index.db");
        } catch (IOException e) {
            System.err.println("Error: Index could not be saved!");
            e.printStackTrace();
            System.exit(1);
        }
    }

    /**
     * Crawls every page reachable from the given starting URLs and returns the resulting index.
     *
     * @param seeds the URLs to start crawling from
     * @return an index of every page that was successfully read
     */
    public static WebIndex crawl(List<URL> seeds) throws MalformedURLException {
        ISimpleMarkupParser parser = new SimpleMarkupParser(ParseConfiguration.htmlConfiguration());
        CrawlingMarkupHandler handler = new CrawlingMarkupHandler();

        Queue<URL> remaining = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();   // every URL ever added to the queue
        Set<String> allowedSites = new HashSet<>();

        for (URL seed : seeds) {
            URL url = CrawlingMarkupHandler.normalize(seed);
            allowedSites.add(siteOf(url));
            if (visited.add(url.toString())) {
                remaining.add(url);
            }
        }

        int failures = 0;
        while (!remaining.isEmpty()) {
            URL url = remaining.poll();
            handler.setCurrentURL(url);

            try (Reader reader = new BufferedReader(
                    new InputStreamReader(url.openStream(), StandardCharsets.UTF_8))) {
                parser.parse(reader, handler);
            } catch (Exception e) {
                // Broken link or unreadable page: skip it. (A page that fails part-way through is
                // not added to the index, because its document-end callback never runs.)
                failures++;
            }

            // Queue every link we have not seen before that stays within the allowed sites.
            for (URL link : handler.newURLs()) {
                if (allowedSites.contains(siteOf(link)) && visited.add(link.toString())) {
                    remaining.add(link);
                }
            }
        }

        if (failures > 0) {
            System.err.printf("Warning: %d page(s) could not be read and were skipped.%n", failures);
        }
        return (WebIndex) handler.getIndex();
    }

    /** @return the protocol and host of a URL, e.g. "http://example.com" or "file://". */
    private static String siteOf(URL url) {
        return url.getProtocol() + "://" + url.getHost().toLowerCase(Locale.ROOT);
    }
}
