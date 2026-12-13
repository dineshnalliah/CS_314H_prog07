package assignment;

import java.util.*;

/**
 * A query engine which holds an underlying web index and can answer textual queries with a
 * collection of relevant pages.
 */
// The query gets parsed into a tree, the tree finds the matching page ids,
// and those get turned into Page objects.
public class WebQueryEngine {
    private final WebIndex index;

    private WebQueryEngine(WebIndex index) {
        this.index = index;
    }

    /**
     * Returns a WebQueryEngine that uses the given Index to constructe answers to queries.
     *
     * @param index The WebIndex this WebQueryEngine should use.
     * @return A WebQueryEngine ready to be queried.
     */
    public static WebQueryEngine fromIndex(WebIndex index) {
        return new WebQueryEngine(index);
    }

    /**
     * Returns a Collection of URLs (as Strings) of web pages satisfying the query expression.
     *
     * @param query A query expression.
     * @return A collection of web pages satisfying the query.
     */
    // pages come back in the order they were crawled, and a bad or empty query returns none
    public Collection<Page> query(String query) {
        List<Page> results = new ArrayList<>();
        if (query == null || index == null) {
            return results;
        }

        List<Integer> pageIds;
        try {
            QueryNode tree = QueryParser.parse(query);
            if (tree == null) {
                return results; // no search terms
            }
            pageIds = new ArrayList<>(tree.evaluate(index));
        } catch (QueryParser.QueryParseException e) {
            return results; // query didn't make sense
        } catch (StackOverflowError e) {
            return results; // crazy deep nesting, like thousands of parentheses
        }
        Collections.sort(pageIds);
        for (int pageId : pageIds) {
            results.add(new Page(index.getURL(pageId)));
        }
        return results;
    }
}
