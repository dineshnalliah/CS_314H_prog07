package assignment;

import java.util.*;

/**
 * A query engine which holds an underlying web index and can answer textual queries with a
 * collection of relevant pages.
 *
 * Answering a query takes three steps: {@link QueryParser} turns the string into a tree of
 * {@link QueryNode}s, the tree is evaluated against the {@link WebIndex} to get the matching page
 * ids, and the ids are turned into {@link Page}s.
 */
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
     * Pages are listed in the order they were crawled. A malformed or empty query returns no pages.
     *
     * @param query A query expression.
     * @return A collection of web pages satisfying the query.
     */
    public Collection<Page> query(String query) {
        List<Page> results = new ArrayList<>();
        if (query == null || index == null) {
            return results;
        }

        QueryNode tree;
        try {
            tree = QueryParser.parse(query);
        } catch (QueryParser.QueryParseException e) {
            return results;
        }
        if (tree == null) {
            return results;
        }

        List<Integer> pageIds = new ArrayList<>(tree.evaluate(index));
        Collections.sort(pageIds);
        for (int pageId : pageIds) {
            results.add(new Page(index.getURL(pageId)));
        }
        return results;
    }
}
