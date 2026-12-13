package assignment;

import java.util.*;

// Turns a query string into a tree of QueryNodes.
// Step 1 (lexing): split the string into tokens like ( & | ! words and "phrases".
// Step 2 (parsing): arrange the tokens into a tree using the grammar below.
//
// Grammar (each rule has a method with the same name):
//   orExpr  := andExpr ( '|' andExpr )*
//   andExpr := unary ( ['&'] unary )*      <- no '&' means an implicit AND
//   unary   := '!' unary | primary
//   primary := '(' orExpr ')' | TERM       <- TERM is a word or a "quoted phrase"
//
// This handles everything in the assignment, plus a few extras:
//   - parentheses are optional, and & binds tighter than |, so "a & b | c" is "((a & b) | c)"
//   - ! works on anything, like !(a | b), and !!a is just a
//   - punctuation splits words like it does in page text, so "e-mail" means e AND mail
// Like the assignment's lexer, & | ! ( ) " are always operators, even mid-word.
public class QueryParser {

    // thrown when a query doesn't follow the grammar
    public static class QueryParseException extends Exception {
        private static final long serialVersionUID = 1L;

        public QueryParseException(String message) {
            super(message);
        }
    }

    // the kinds of token
    private enum Type { LEFT_PAREN, RIGHT_PAREN, AND, OR, NOT, TERM, END }

    // one token, TERM tokens also hold their word(s)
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
    private int current = 0; // the next token to read

    private QueryParser(List<Token> tokens) {
        this.tokens = tokens;
    }

    // parses a query, returns null if it has no search terms at all
    public static QueryNode parse(String query) throws QueryParseException {
        QueryParser parser = new QueryParser(tokenize(query));
        if (parser.peek() == Type.END) {
            return null;
        }
        QueryNode root = parser.orExpr();
        parser.expect(Type.END, "Unexpected text after the end of the query");
        return root;
    }

    // ===== Lexer =====

    // whitespace and operator characters end a word
    private static boolean endsWord(char c) {
        return Character.isWhitespace(c) || "()&|!\"".indexOf(c) >= 0;
    }

    // splits the query into tokens, with an END token at the end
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
                // a phrase, everything up to the closing quote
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
                // plain text, read until a space or operator
                int start = i;
                while (i < query.length() && !endsWord(query.charAt(i))) {
                    i++;
                }
                // "e-mail" gives two words, each its own token (so they get ANDed).
                // pure punctuation like "-" gives no words and is just ignored
                for (String word : WebIndex.splitWords(query.substring(start, i))) {
                    tokens.add(new Token(Type.TERM, List.of(word)));
                }
            }
        }

        tokens.add(new Token(Type.END));
        return tokens;
    }

    // ===== Parser, one method per grammar rule =====

    // orExpr := andExpr ( '|' andExpr )*
    private QueryNode orExpr() throws QueryParseException {
        List<QueryNode> parts = new ArrayList<>();
        parts.add(andExpr());
        while (peek() == Type.OR) {
            next();
            parts.add(andExpr());
        }
        return parts.size() == 1 ? parts.get(0) : new QueryNode.Or(parts);
    }

    // andExpr := unary ( ['&'] unary )*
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

    // unary := '!' unary | primary
    // uses a loop to count the !'s instead of recursing. two !'s cancel out,
    // so only an odd count actually negates (this stops "!!!!!!...x" from blowing up)
    private QueryNode unary() throws QueryParseException {
        int negations = 0;
        while (peek() == Type.NOT) {
            next();
            negations++;
        }
        QueryNode node = primary();
        return negations % 2 == 1 ? QueryNode.negate(node) : node;
    }

    // primary := '(' orExpr ')' | TERM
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

    // ===== Token helpers =====

    // can this token start a new term? (used to spot implicit ANDs)
    private static boolean startsUnary(Type type) {
        return type == Type.TERM || type == Type.NOT || type == Type.LEFT_PAREN;
    }

    // looks at the next token without using it up
    private Type peek() {
        return tokens.get(current).type;
    }

    // uses up and returns the next token (never moves past END)
    private Token next() {
        Token token = tokens.get(current);
        if (token.type != Type.END) {
            current++;
        }
        return token;
    }

    // the next token has to be this type, otherwise the query is invalid
    private void expect(Type type, String errorMessage) throws QueryParseException {
        if (peek() != type) {
            throw new QueryParseException(errorMessage);
        }
        next();
    }
}