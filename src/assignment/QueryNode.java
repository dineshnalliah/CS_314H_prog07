package assignment;

import java.util.*;

// A piece of a parsed query. Each kind of node knows how to find the pages that match it.
// evaluate() always returns a brand new set, so callers can change it freely.
public abstract class QueryNode {

    // ids of every page that matches this part of the query
    public abstract Set<Integer> evaluate(WebIndex index);

    // one word becomes a Word node, several words become a Phrase node
    public static QueryNode term(List<String> words) {
        return words.size() == 1 ? new Word(words.get(0)) : new Phrase(words);
    }

    // negates a node, but !!x just gives back x
    public static QueryNode negate(QueryNode node) {
        return node instanceof Not ? ((Not) node).inner : new Not(node);
    }

    // pages containing a single word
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

    // pages where the words appear right next to each other, in order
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
                    return new HashSet<>(); // a word that's nowhere means the phrase is nowhere
                }
                postings.add(p);
                if (rarest == null || p.size() < rarest.size()) {
                    rarest = p;
                }
            }

            // only pages with the rarest word can match, so we only check those
            Set<Integer> result = new HashSet<>();
            for (int pageId : rarest.keySet()) {
                if (containsPhrase(postings, pageId)) {
                    result.add(pageId);
                }
            }
            return result;
        }

        // checks if there's a spot p where word 0 is at p, word 1 at p+1, word 2 at p+2, ...
        private static boolean containsPhrase(List<Map<Integer, int[]>> postings, int pageId) {
            int[][] positions = new int[postings.size()][];
            for (int i = 0; i < positions.length; i++) {
                positions[i] = postings.get(i).get(pageId);
                if (positions[i] == null) {
                    return false; // the page doesn't have one of the words
                }
            }

            for (int start : positions[0]) {
                boolean match = true;
                for (int i = 1; i < positions.length && match; i++) {
                    // positions are sorted, so binary search is quick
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

    // pages that don't match the inner query
    public static class Not extends QueryNode {
        private final QueryNode inner;

        public Not(QueryNode inner) {
            this.inner = inner;
        }

        @Override
        public Set<Integer> evaluate(WebIndex index) {
            Set<Integer> excluded = inner.evaluate(index); // done first to keep memory low
            Set<Integer> result = index.allPageIds();
            result.removeAll(excluded);
            return result;
        }

        @Override
        public String toString() {
            return "!" + inner;
        }
    }

    // pages that match every part
    public static class And extends QueryNode {
        private final List<QueryNode> parts;

        public And(List<QueryNode> parts) {
            this.parts = new ArrayList<>(parts);
        }

        // (a & !b) is done as "pages with a, minus pages with b" instead of building
        // the huge "everything except b" set. We also start from the smallest set so it only shrinks.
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
                        return pages; // one empty part means nothing can match
                    }
                    included.add(pages);
                }
            }

            Set<Integer> result;
            if (included.isEmpty()) {
                result = index.allPageIds(); // only negated parts, like (!a & !b)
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

    // pages that match at least one part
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

    // prints parts as "(a op b op c)", handy for debugging
    private static String joinParts(List<QueryNode> parts, String operator) {
        StringJoiner joiner = new StringJoiner(operator, "(", ")");
        for (QueryNode part : parts) {
            joiner.add(part.toString());
        }
        return joiner.toString();
    }
}