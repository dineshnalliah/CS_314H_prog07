package assignment;

public class Query {
    public static void main(String[] args) throws Exception {
        WebQueryEngine engine = WebQueryEngine.fromIndex((WebIndex) Index.load("index.db"));
        for (String q : args) {
            System.out.println(q);
            for (Page p : engine.query(q)) {
                System.out.println("    " + p.getURL());
            }
        }
    }
}
