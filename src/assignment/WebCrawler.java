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
 */
// Follows links breadth-first. Each page is visited once, and we only follow links on
// the same site we started on, so we never wander off onto the real internet.
public class WebCrawler {

    // how long to wait on a slow web server before giving up on a page
    private static final int TIMEOUT_MILLIS = 10_000;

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

    // crawls everything reachable from the seeds and returns the index
    // (separate from main so tests can crawl without writing index.db)
    public static WebIndex crawl(List<URL> seeds) throws MalformedURLException {
        // Create a parser from the attoparser library, and our handler for markup.
        ISimpleMarkupParser parser = new SimpleMarkupParser(ParseConfiguration.htmlConfiguration());
        CrawlingMarkupHandler handler = new CrawlingMarkupHandler();

        Queue<URL> remaining = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();   // every URL we've ever queued
        Set<String> allowedSites = new HashSet<>();

        for (URL seed : seeds) {
            URL url = CrawlingMarkupHandler.normalize(seed);
            allowedSites.add(siteOf(url));
            if (visited.add(url.toString())) {
                remaining.add(url);
            }
        }

        // Try to start crawling, adding new URLS as we see them.
        while (!remaining.isEmpty()) {
            URL url = remaining.poll();
            handler.setCurrentURL(url);

            try (Reader reader = open(url)) {
                // Parse the next URL's page
                parser.parse(reader, handler);
            } catch (Exception e) {
                // broken link or unreadable page, just skip it and keep going
                System.err.println("Warning: skipped " + url + " (" + e.getMessage() + ")");
            }

            // Add any new URLs (only ones on our site that we haven't seen yet)
            for (URL link : handler.newURLs()) {
                if (allowedSites.contains(siteOf(link)) && visited.add(link.toString())) {
                    remaining.add(link);
                }
            }
        }

        return (WebIndex) handler.getIndex();
    }

    // opens a page as UTF-8 text, with timeouts so a dead server can't hang the crawl
    private static Reader open(URL url) throws IOException {
        URLConnection connection = url.openConnection();
        connection.setConnectTimeout(TIMEOUT_MILLIS);
        connection.setReadTimeout(TIMEOUT_MILLIS);
        return new BufferedReader(
                new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8));
    }

    // protocol + host, like "http://example.com" or "file://"
    private static String siteOf(URL url) {
        return url.getProtocol() + "://" + url.getHost().toLowerCase(Locale.ROOT);
    }
}