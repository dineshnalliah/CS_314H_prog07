package assignment;
import java.net.URL;

/**
 * The Page class holds anything that the QueryEngine returns to the server.  The field and method
 * we provided here is the bare minimum requirement to be a Page - feel free to add anything you
 * want as long as you don't break the getURL method.
 */
public class Page {
    // The URL the page was located at.
    private URL url;

    /**
     * Creates a Page with a given URL.
     * @param url The url of the page.
     */
    public Page(URL url) {
        this.url = url;
    }

    /**
     * @return the URL of the page.
     */
    public URL getURL() { return url; }

    /**
     * Two pages are equal if their URLs are textually equal. (URL.equals is avoided on purpose: it
     * may perform DNS lookups and treats some different URLs as equal.)
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Page)) {
            return false;
        }
        return String.valueOf(url).equals(String.valueOf(((Page) other).url));
    }

    @Override
    public int hashCode() {
        return String.valueOf(url).hashCode();
    }

    @Override
    public String toString() {
        return String.valueOf(url);
    }
}
