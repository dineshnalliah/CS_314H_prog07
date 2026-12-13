package assignment;

import java.util.*;

/**
 * Turns a query string into a tree of {@link QueryNode}s, in two steps: lexing (splitting the
 * string into tokens) and recursive-descent parsing (arranging the tokens into a tree).
 *
 * <h2>Grammar</h2>
 * The parser accepts the following grammar. Each rule has a method of the same name below.
 * <pre>
 *   query   := orExpr END
 *   orExpr  := andExpr ( '|' andExpr )*
 *   andExpr := unary ( ['&amp;'] unary )*        -- a missing '&amp;' is an implicit AND
 *   unary   := '!' unary | primary
 *   primary := '(' orExpr ')' | TERM
 * </pre>
 * where TERM is a single word or a quoted phrase ({@code "john paul george"}).
 *
 * This is a superset of the assignment's language, so every query from the assignment means
 * exactly what it should: fully parenthesized AND / OR, !word, "phrases" and implicit AND
 * all work. In addition:
 * <ul>
 *   <li>parentheses are optional, with '&amp;' (and implicit AND) binding tighter than '|', so
 *       {@code a & b | c} means {@code ((a & b) | c)};</li>
 *   <li>'!' can negate any query, e.g. {@code !(a | b)};</li>
 *   <li>a bare word containing punctuation, like {@code don't} or {@code e-mail}, is split into
 *       words exactly as page text is (see {@link WebIndex#splitWords}) and searched as the
 *       phrase {@code "don t"}, so it matches the pages where that text appears.</li>
 * </ul>
 */
public class QueryParser {

    /** Thrown when a query does not follow the grammar. */
    public static class QueryParseException extends Exception {
        private static final long serialVersionUID = 1L;

        public QueryParseException(String message) {
            super(message);
        }
    }

    /** The kinds of token. */
    private enum Type { LEFT_PAREN, RIGHT_PAREN, AND, OR, NOT, TERM, END }

    /** One token. For TERM tokens, {@code words} holds the normalized word(s) of the term. */
    private static class Token {
        final Type type;
        final List<String> words;

        Token(Type type, List<String> words) {
            this.type = type;
            this.words = words;
        }

        Token(Type type) {
            this(type, null);
        }
    }

    private final List<Token> tokens;
    private int current = 0; // index of the next token to read

    private QueryParser(List<Token> tokens) {
        this.tokens = tokens;
    }

    /**
     * Parses a query string.
     *
     * @return the root of the query's parse tree, or null if the query contains no search terms
     * @throws QueryParseException if the query is malformed
     */
    public static QueryNode parse(String query) throws QueryParseException {
        QueryParser parser = new QueryParser(tokenize(query));
        if (parser.peek() == Type.END) {
            return null;
        }
        QueryNode root = parser.orExpr();
        parser.expect(Type.END, "Unexpected text after the end of the query");
        return root;
    }

    // ------------------------------------------------------------------------------------------
    // Lexer
    // ------------------------------------------------------------------------------------------

    /** Characters that always end a bare word. ('!' only counts as NOT at the start of a token.) */
    private static boolean endsWord(char c) {
        return Character.isWhitespace(c) || "()&|\"".indexOf(c) >= 0;
    }

    /** Splits a query string into tokens, ending with an END token. */
    private static List<Token> tokenize(String query) throws QueryParseException {
        List<Token> tokens = new ArrayList<>();
        int i = 0;

        while (i < query.length()) {
            char c = query.charAt(i);

            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '(') {
                tokens.add(new Token(Type.LEFT_PAREN));
                i++;
            } else if (c == ')') {
                tokens.add(new Token(Type.RIGHT_PAREN));
                i++;
            } else if (c == '&') {
                tokens.add(new Token(Type.AND));
                i++;
            } else if (c == '|') {
                tokens.add(new Token(Type.OR));
                i++;
            } else if (c == '!') {
                tokens.add(new Token(Type.NOT));
                i++;
            } else if (c == '"') {
                // A phrase: everything up to the closing quote.
                int close = query.indexOf('"', i + 1);
                if (close < 0) {
                    throw new QueryParseException("Missing closing quotation mark");
                }
                List<String> words = WebIndex.splitWords(query.substring(i + 1, close));
                if (words.isEmpty()) {
                    throw new QueryParseException("Empty phrase");
                }
                tokens.add(new Token(Type.TERM, words));
                i = close + 1;
            } else {
                // A bare word: read until whitespace or an operator.
                int start = i;
                while (i < query.length() && !endsWord(query.charAt(i))) {
                    i++;
                }
                List<String> words = WebIndex.splitWords(query.substring(start, i));
                if (!words.isEmpty()) { // pure punctuation like "-" has no words; skip it
                    tokens.add(new Token(Type.TERM, words));
                }
            }
        }

        tokens.add(new Token(Type.END));
        return tokens;
    }

    // ------------------------------------------------------------------------------------------
    // Parser: one method per grammar rule
    // ------------------------------------------------------------------------------------------

    /** orExpr := andExpr ( '|' andExpr )* */
    private QueryNode orExpr() throws QueryParseException {
        List<QueryNode> parts = new ArrayList<>();
        parts.add(andExpr());
        while (peek() == Type.OR) {
            next();
            parts.add(andExpr());
        }
        return parts.size() == 1 ? parts.get(0) : new QueryNode.Or(parts);
    }

    /** andExpr := unary ( ['&'] unary )* */
    private QueryNode andExpr() throws QueryParseException {
        List<QueryNode> parts = new ArrayList<>();
        parts.add(unary());
        while (true) {
            if (peek() == Type.AND) {
                next();
                parts.add(unary());
            } else if (startsUnary(peek())) {
                parts.add(unary()); // implicit AND
            } else {
                break;
            }
        }
        return parts.size() == 1 ? parts.get(0) : new QueryNode.And(parts);
    }

    /** unary := '!' unary | primary */
    private QueryNode unary() throws QueryParseException {
        if (peek() == Type.NOT) {
            next();
            return new QueryNode.Not(unary());
        }
        return primary();
    }

    /** primary := '(' orExpr ')' | TERM */
    private QueryNode primary() throws QueryParseException {
        Token token = next();
        if (token.type == Type.LEFT_PAREN) {
            QueryNode inner = orExpr();
            expect(Type.RIGHT_PAREN, "Missing closing parenthesis");
            return inner;
        }
        if (token.type == Type.TERM) {
            return QueryNode.term(token.words);
        }
        throw new QueryParseException("Expected a word, phrase or '(' but found " + token.type);
    }

    // ------------------------------------------------------------------------------------------
    // Token helpers
    // ------------------------------------------------------------------------------------------

    /** @return true if a token of this type can begin a unary expression. */
    private static boolean startsUnary(Type type) {
        return type == Type.TERM || type == Type.NOT || type == Type.LEFT_PAREN;
    }

    /** @return the type of the next token, without consuming it. */
    private Type peek() {
        return tokens.get(current).type;
    }

    /** Consumes and returns the next token (END is never consumed, so this never runs off the end). */
    private Token next() {
        Token token = tokens.get(current);
        if (token.type != Type.END) {
            current++;
        }
        return token;
    }

    /** Consumes the next token, which must be of the given type. */
    private void expect(Type type, String errorMessage) throws QueryParseException {
        if (peek() != type) {
            throw new QueryParseException(errorMessage);
        }
        next();
    }
}
