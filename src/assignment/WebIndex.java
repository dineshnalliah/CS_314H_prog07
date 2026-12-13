package assignment;

import java.net.URL;
import java.util.*;

/**
 * A web-index which efficiently stores information about pages. Serialization is done automatically
 * via the superclass "Index" and Java's Serializable interface.
 *
 * <h2>Design</h2>
 * The index is a <b>positional inverted index</b>:
 * <ul>
 *   <li>{@code pages}: every crawled page's URL, stored once. A page is referred to everywhere else
 *       by its integer id, which is simply its position in this list (pages are numbered in the
 *       order they were crawled). Using small ints instead of URLs keeps the postings compact and
 *       makes set operations cheap.</li>
 *   <li>{@code postings}: maps each word to a map of {@code pageId -> sorted positions}, where a
 *       position is the index of that word in the page's sequence of words (0, 1, 2, ...).</li>
 * </ul>
 * Looking up which pages contain a word is a single hash lookup (expected O(1)), and the result's
 * key set can be used directly for AND / OR / NOT. The positions are only needed for phrase
 * queries: "a b" matches a page if some position p of "a" has p + 1 among the positions of "b",
 * which is checked with a binary search on the sorted position array.
 *
 * Positions are stored as plain {@code int[]} arrays rather than {@code List<Integer>} to avoid
 * boxing every position, which roughly quarters the memory used by the position data.
 *
 * <h2>Definition of a word</h2>
 * A word is a maximal run of letters and digits ({@link Character#isLetterOrDigit}), converted to
 * lower case so that searches are case-insensitive. Every other character (spaces, punctuation,
 * symbols) separates words, so "don't" is the two words "don" and "t", and "e-mail" is "e" and
 * "mail". The crawler and the query engine both use {@link #splitWords} so they always agree.
 */
public class WebIndex extends Index {
    /**
     * Needed for Serialization (provided by Index) - don't remove this!
     */
    private static final long serialVersionUID = 1L;

    /** URL of each page; a page's id is its position in this list. */
    private final List<URL> pages = new ArrayList<>();

    /** word -> (page id -> sorted positions of the word in that page). */
    private final Map<String, Map<Integer, int[]>> postings = new HashMap<>();

    /**
     * Adds a fully parsed page to the index.
     *
     * @param url           the page's URL
     * @param wordPositions each word on the page mapped to its positions, in increasing order
     * @return the id assigned to the page
     */
    public int addPage(URL url, Map<String, List<Integer>> wordPositions) {
        int pageId = pages.size();
        pages.add(url);

        for (Map.Entry<String, List<Integer>> entry : wordPositions.entrySet()) {
            List<Integer> positionList = entry.getValue();
            int[] positions = new int[positionList.size()];
            for (int i = 0; i < positions.length; i++) {
                positions[i] = positionList.get(i);
            }
            postings.computeIfAbsent(entry.getKey(), w -> new HashMap<>()).put(pageId, positions);
        }
        return pageId;
    }

    /** @return the number of pages in the index. */
    public int numPages() {
        return pages.size();
    }

    /** @return the URL of the page with the given id. */
    public URL getURL(int pageId) {
        return pages.get(pageId);
    }

    /**
     * Returns the postings of a word: every page containing it, mapped to the sorted positions where
     * it appears. The word should already be normalized (see {@link #splitWords}).
     *
     * @return a read-only map, empty if no page contains the word
     */
    public Map<Integer, int[]> getPostings(String word) {
        Map<Integer, int[]> result = postings.get(word);
        return result == null ? Collections.emptyMap() : Collections.unmodifiableMap(result);
    }

    /** @return a new, modifiable set holding the id of every page in the index. */
    public Set<Integer> allPageIds() {
        Set<Integer> all = new HashSet<>();
        for (int i = 0; i < pages.size(); i++) {
            all.add(i);
        }
        return all;
    }

    /**
     * Splits text into words using the definition in this class's documentation: maximal runs of
     * letters and digits, lower-cased.
     *
     * @param text any text
     * @return the words of the text, in order (possibly empty)
     */
    public static List<String> splitWords(CharSequence text) {
        List<String> words = new ArrayList<>();
        int start = -1; // start of the word being read, or -1 if not inside a word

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
        if (start >= 0) {
            words.add(text.subSequence(start, text.length()).toString().toLowerCase(Locale.ROOT));
        }
        return words;
    }
}
