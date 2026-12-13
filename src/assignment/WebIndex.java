package assignment;

import java.net.URL;
import java.util.*;

/**
 * A web-index which efficiently stores information about pages. Serialization is done automatically
 * via the superclass "Index" and Java's Serializable interface.
 */
// It's an inverted index: each word points to the pages it appears on, plus the positions
// of the word on each page. The positions are what make phrase searches work.
//
// Pages get an id number (their spot in the pages list) so we store small ints
// everywhere instead of repeating URLs.
//
// A word is any run of letters and digits, lowercased. Everything else splits words,
// so "don't" is "don" and "t".
public class WebIndex extends Index {
    /**
     * Needed for Serialization (provided by Index) - don't remove this!
     */
    private static final long serialVersionUID = 1L;

    // page id -> URL
    private final List<URL> pages = new ArrayList<>();

    // word -> (page id -> sorted positions of the word on that page)
    private final Map<String, Map<Integer, int[]>> postings = new HashMap<>();

    // adds a finished page and returns its new id
    public int addPage(URL url, Map<String, List<Integer>> wordPositions) {
        int pageId = pages.size();
        pages.add(url);

        for (Map.Entry<String, List<Integer>> entry : wordPositions.entrySet()) {
            // copy into an int[] since it takes way less memory than a list of Integers
            List<Integer> positionList = entry.getValue();
            int[] positions = new int[positionList.size()];
            for (int i = 0; i < positions.length; i++) {
                positions[i] = positionList.get(i);
            }
            postings.computeIfAbsent(entry.getKey(), w -> new HashMap<>()).put(pageId, positions);
        }
        return pageId;
    }

    // how many pages are in the index
    public int numPages() {
        return pages.size();
    }

    // URL of the page with this id
    public URL getURL(int pageId) {
        return pages.get(pageId);
    }

    // every page with this word and where it appears, empty if the word is nowhere
    public Map<Integer, int[]> getPostings(String word) {
        Map<Integer, int[]> result = postings.get(word);
        return result == null ? Collections.emptyMap() : Collections.unmodifiableMap(result);
    }

    // a new set with every page id, used for NOT
    public Set<Integer> allPageIds() {
        Set<Integer> all = new HashSet<>();
        for (int i = 0; i < pages.size(); i++) {
            all.add(i);
        }
        return all;
    }

    // splits text into lowercase words, used by both the crawler and the query parser
    // so they always agree on what a word is
    public static List<String> splitWords(CharSequence text) {
        List<String> words = new ArrayList<>();
        int start = -1; // where the current word started, -1 if we're not in a word

        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetterOrDigit(text.charAt(i))) {
                if (start < 0) {
                    start = i;
                }
            } else if (start >= 0) {
                words.add(text.subSequence(start, i).toString().toLowerCase(Locale.ROOT));
                start = -1;
            }
        }
        // don't forget a word right at the end
        if (start >= 0) {
            words.add(text.subSequence(start, text.length()).toString().toLowerCase(Locale.ROOT));
        }
        return words;
    }
}