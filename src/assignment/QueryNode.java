package assignment;

import java.util.*;

/**
 * A node in the parse tree of a query. Evaluating a node against a {@link WebIndex} gives the set
 * of ids of the pages that match it.
 *
 * Every {@code evaluate} call returns a brand-new, modifiable set, so a parent node is free to
 * change the sets its children return (e.g. with retainAll) without corrupting the index.
 */
public abstract class QueryNode {

    /** @return the ids of every page in the index that matches this query. */
    public abstract Set<Integer> evaluate(WebIndex index);

    /**
     * Builds the node for a search term made of the given (already normalized) words: a single word
     * becomes a {@link Word}, several words become a {@link Phrase}.
     */
    public static QueryNode term(List<String> words) {
        return words.size() == 1 ? new Word(words.get(0)) : new Phrase(words);
    }

    /** Matches pages containing one word. */
    public static class Word extends QueryNode {
        private final String word;

        public Word(String word) {
            this.word = word;
        }

        @Override
        public Set<Integer> evaluate(WebIndex index) {
            return new HashSet<>(index.getPostings(word).keySet());
        }

        @Override
        public String toString() {
            return word;
        }
    }

    /** Matches pages containing a sequence of words right next to each other, in order. */
    public static class Phrase extends QueryNode {
        private final List<String> words;

        public Phrase(List<String> words) {
            this.words = new ArrayList<>(words);
        }

        @Override
        public Set<Integer> evaluate(WebIndex index) {
            List<Map<Integer, int[]>> postings = new ArrayList<>();
            Map<Integer, int[]> rarest = null;
            for (String word : words) {
                Map<Integer, int[]> p = index.getPostings(word);
                if (p.isEmpty()) {
                    return new HashSet<>(); // some word appears nowhere, so the phrase can't either
                }
                postings.add(p);
                if (rarest == null || p.size() < rarest.size()) {
                    rarest = p;
                }
            }

            // Only pages containing the rarest word can match, so check just those.
            Set<Integer> result = new HashSet<>();
            for (int pageId : rarest.keySet()) {
                if (containsPhrase(postings, pageId)) {
                    result.add(pageId);
                }
            }
            return result;
        }

        /**
         * @return true if, on the given page, there is a position p where word 0 is at p, word 1 is
         *         at p + 1, word 2 is at p + 2, and so on.
         */
        private static boolean containsPhrase(List<Map<Integer, int[]>> postings, int pageId) {
            int[][] positions = new int[postings.size()][];
            for (int i = 0; i < positions.length; i++) {
                positions[i] = postings.get(i).get(pageId);
                if (positions[i] == null) {
                    return false; // the page is missing one of the words
                }
            }

            for (int start : positions[0]) {
                boolean match = true;
                for (int i = 1; i < positions.length && match; i++) {
                    match = Arrays.binarySearch(positions[i], start + i) >= 0;
                }
                if (match) {
                    return true;
                }
            }
            return false;
        }

        @Override
        public String toString() {
            return "\"" + String.join(" ", words) + "\"";
        }
    }

    /** Matches pages that do NOT match the inner query. */
    public static class Not extends QueryNode {
        private final QueryNode inner;

        public Not(QueryNode inner) {
            this.inner = inner;
        }

        @Override
        public Set<Integer> evaluate(WebIndex index) {
            Set<Integer> result = index.allPageIds();
            result.removeAll(inner.evaluate(index));
            return result;
        }

        @Override
        public String toString() {
            return "!" + inner;
        }
    }

    /** Matches pages that match every one of its parts. */
    public static class And extends QueryNode {
        private final List<QueryNode> parts;

        public And(List<QueryNode> parts) {
            this.parts = new ArrayList<>(parts);
        }

        /**
         * Negated parts are handled by subtraction rather than by building their (usually huge)
         * complement: (a & !b) is computed as "pages with a, minus pages with b". The positive parts
         * are intersected starting from the smallest set, so the working set only ever shrinks.
         */
        @Override
        public Set<Integer> evaluate(WebIndex index) {
            List<Set<Integer>> included = new ArrayList<>();
            List<QueryNode> excluded = new ArrayList<>();

            for (QueryNode part : parts) {
                if (part instanceof Not) {
                    excluded.add(((Not) part).inner);
                } else {
                    Set<Integer> pages = part.evaluate(index);
                    if (pages.isEmpty()) {
                        return pages; // nothing can match every part
                    }
                    included.add(pages);
                }
            }

            Set<Integer> result;
            if (included.isEmpty()) {
                result = index.allPageIds(); // only negated parts, e.g. (!a & !b)
            } else {
                included.sort(Comparator.comparingInt(Set::size));
                result = included.get(0);
                for (int i = 1; i < included.size() && !result.isEmpty(); i++) {
                    result.retainAll(included.get(i));
                }
            }

            for (int i = 0; i < excluded.size() && !result.isEmpty(); i++) {
                result.removeAll(excluded.get(i).evaluate(index));
            }
            return result;
        }

        @Override
        public String toString() {
            return joinParts(parts, " & ");
        }
    }

    /** Matches pages that match at least one of its parts. */
    public static class Or extends QueryNode {
        private final List<QueryNode> parts;

        public Or(List<QueryNode> parts) {
            this.parts = new ArrayList<>(parts);
        }

        @Override
        public Set<Integer> evaluate(WebIndex index) {
            Set<Integer> result = new HashSet<>();
            for (QueryNode part : parts) {
                result.addAll(part.evaluate(index));
            }
            return result;
        }

        @Override
        public String toString() {
            return joinParts(parts, " | ");
        }
    }

    /** Formats a list of parts as "(a op b op c)" for debugging. */
    private static String joinParts(List<QueryNode> parts, String operator) {
        StringJoiner joiner = new StringJoiner(operator, "(", ")");
        for (QueryNode part : parts) {
            joiner.add(part.toString());
        }
        return joiner.toString();
    }
}
