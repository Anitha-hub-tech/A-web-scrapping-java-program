public class LinkRecord {
    public final String linkName;
    public final long downloadedBytes;
    public final long elapsedMillis;

    public LinkRecord(String linkName, long downloadedBytes, long elapsedMillis) {
        this.linkName = linkName;
        this.downloadedBytes = downloadedBytes;
        this.elapsedMillis = elapsedMillis;
    }
}
