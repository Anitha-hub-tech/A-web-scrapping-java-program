import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.*;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HashSet;
import java.util.Scanner;
import java.util.Set;

public class WebsiteDownloader {

    private static final int CONNECT_TIMEOUT_MS = 10000;
    private static final int READ_TIMEOUT_MS = 20000;
    private static final String USER_AGENT = "Mozilla/5.0";

    private String websiteName;
    private File downloadRoot;
    private URL startUrl;

    public WebsiteDownloader(String url) throws MalformedURLException {
        this.startUrl = new URL(url);
        this.websiteName = startUrl.getHost();
        this.downloadRoot = new File("src", websiteName);
        if (!downloadRoot.exists()) downloadRoot.mkdirs();
    }

    public static void main(String[] args) {
        try {
            String url;
            if (args.length > 0) url = args[0];
            else {
                System.out.print("Enter website URL (e.g. https://example.com): ");
                Scanner sc = new Scanner(System.in, StandardCharsets.UTF_8);
                url = sc.nextLine().trim();
                if (url.isEmpty()) {
                    System.out.println("No URL provided. Exiting.");
                    return;
                }
            }
            WebsiteDownloader wd = new WebsiteDownloader(url);
            wd.runDownload();
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    public void runDownload() {
        long websiteStart = System.currentTimeMillis();

        try {
            // Download homepage first
            File homepage = downloadAndSave(startUrl.toString(), "index.html");

            // Parse links from the homepage (if homepage download succeeded)
            Document doc = Jsoup.parse(homepage, "UTF-8", startUrl.toString());
            Elements links = doc.select("a[href], link[href], script[src], img[src]");

            try (Connection conn = DBHelper.connect()) {

                // Insert main website record
                String insertWebsiteSQL = "INSERT INTO website (website_name, download_start_date_time) VALUES (?, ?) RETURNING id";
                PreparedStatement psWebsite = conn.prepareStatement(insertWebsiteSQL);
                psWebsite.setString(1, websiteName);
                psWebsite.setTimestamp(2, new Timestamp(websiteStart));
                ResultSet rs = psWebsite.executeQuery();
                rs.next();
                int websiteId = rs.getInt(1);

                // Prepare link insert statement
                String insertLinkSQL = "INSERT INTO link (link_name, website_id, total_elapsed_time, total_downloaded_kilobytes, status) VALUES (?, ?, ?, ?, ?)";
                PreparedStatement psLink = conn.prepareStatement(insertLinkSQL);

                // Keep track of unique links
                Set<String> uniqueLinks = new HashSet<>();

                for (Element el : links) {
                    String link = el.absUrl("href");
                    if (link.isEmpty()) link = el.absUrl("src");
                    if (link.isEmpty() || uniqueLinks.contains(link)) continue;
                    uniqueLinks.add(link);

                    // Initial insert for all extracted links
                    psLink.setString(1, link);
                    psLink.setInt(2, websiteId);
                    psLink.setLong(3, 0);  // elapsed time initially 0
                    psLink.setLong(4, 0);  // downloaded KB initially 0
                    psLink.setString(5, "PENDING");  // status
                    psLink.executeUpdate();
                }

                // Now download each link and update status, elapsed time, size
                for (String link : uniqueLinks) {
                    long start = System.currentTimeMillis();
                    File downloaded = null;
                    String status = "FAILED";
                    long sizeKb = 0;

                    try {
                        downloaded = downloadAndSave(link, null);
                        if (downloaded != null && downloaded.exists() && downloaded.length() > 0) {
                            status = "SUCCESS";
                            sizeKb = downloaded.length() / 1024;
                        }
                    } catch (Exception ex) {
                        System.out.println("Download exception for " + link + ": " + ex.getMessage());
                        status = "FAILED";
                        sizeKb = 0;
                    }

                    long elapsed = System.currentTimeMillis() - start;

                    // Update link record
                    String updateLinkSQL = "UPDATE link SET total_elapsed_time = ?, total_downloaded_kilobytes = ?, status = ? WHERE link_name = ? AND website_id = ?";
                    try (PreparedStatement psUpdate = conn.prepareStatement(updateLinkSQL)) {
                        psUpdate.setLong(1, elapsed);
                        psUpdate.setLong(2, sizeKb);
                        psUpdate.setString(3, status);
                        psUpdate.setString(4, link);
                        psUpdate.setInt(5, websiteId);
                        psUpdate.executeUpdate();
                    } catch (SQLException sqle) {
                        System.out.println("Failed to update link record for: " + link);
                        sqle.printStackTrace();
                    }
                }

                long websiteElapsed = System.currentTimeMillis() - websiteStart;

                // Update website record with totals
                String updateWebsiteSQL = "UPDATE website SET download_end_date_time = ?, total_elapsed_time = ?, total_downloaded_kilobytes = ? WHERE id = ?";
                try (PreparedStatement psUpdate = conn.prepareStatement(updateWebsiteSQL)) {
                    psUpdate.setTimestamp(1, new Timestamp(System.currentTimeMillis()));
                    psUpdate.setLong(2, websiteElapsed);
                    psUpdate.setLong(3, getDirectorySizeKb(downloadRoot));
                    psUpdate.setInt(4, websiteId);
                    psUpdate.executeUpdate();
                }

                System.out.println("Website download complete: " + websiteName);

            } catch (SQLException e) {
                System.out.println("Database error:");
                e.printStackTrace();
            }

        } catch (IOException e) {
            System.out.println("General IO error:");
            e.printStackTrace();
        }
    }

    private File downloadAndSave(String linkUrl, String forcedFileName) {
        HttpURLConnection con = null;
        InputStream in = null;
        OutputStream out = null;
        File outputFile = null;

        try {
            URL url = new URL(linkUrl);
            String resourceHost = sanitizeFileName(url.getHost());

            String rawPath = url.getPath();
            if (rawPath == null || rawPath.isEmpty()) rawPath = "/";
            if (rawPath.endsWith("/")) rawPath += "index.html";

            File targetDir = new File(downloadRoot, resourceHost);
            if (forcedFileName != null && !forcedFileName.trim().isEmpty()) {
                outputFile = new File(targetDir, sanitizeFileName(forcedFileName));
            } else {
                String[] segments = rawPath.split("/");
                outputFile = targetDir;
                for (String seg : segments) {
                    if (seg == null || seg.isEmpty()) continue;
                    outputFile = new File(outputFile, sanitizeFileName(seg));
                }
            }

            File parent = outputFile.getParentFile();
            if (parent != null && !parent.exists()) {
                boolean ok = parent.mkdirs();
                if (!ok && !parent.exists()) {
                    System.out.println("Unable to create directories for: " + parent.getAbsolutePath());
                    return null;
                }
            }

            con = (HttpURLConnection) new URL(linkUrl).openConnection();
            con.setConnectTimeout(CONNECT_TIMEOUT_MS);
            con.setReadTimeout(READ_TIMEOUT_MS);
            con.setRequestProperty("User-Agent", USER_AGENT);
            con.setInstanceFollowRedirects(true);

            int response = con.getResponseCode();
            if (response >= 400) {
                System.out.println("Failed to download: " + linkUrl + " (HTTP " + response + ")");
                return null;
            }

            in = con.getInputStream();
            out = new BufferedOutputStream(new FileOutputStream(outputFile));

            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            out.flush();

            if (outputFile.exists() && outputFile.length() > 0) {
                System.out.println("Saved: " + linkUrl + " -> " + outputFile.getAbsolutePath());
                return outputFile;
            } else {
                if (outputFile.exists()) outputFile.delete();
                return null;
            }

        } catch (MalformedURLException mue) {
            System.out.println("Invalid URL: " + linkUrl);
            return null;
        } catch (IOException ioe) {
            System.out.println("Failed to download: " + linkUrl + " (" + ioe.getMessage() + ")");
            if (outputFile != null && outputFile.exists()) outputFile.delete();
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (IOException ignored) {}
            try { if (out != null) out.close(); } catch (IOException ignored) {}
            if (con != null) con.disconnect();
        }
    }

    private String sanitizeFileName(String name) {
        if (name == null) return "_";
        String cleaned = name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (cleaned.isEmpty()) cleaned = "_";
        if (cleaned.length() > 200) cleaned = cleaned.substring(0, 200);
        return cleaned;
    }

    private long getDirectorySizeKb(File dir) {
        long size = 0;
        if (dir == null || !dir.exists()) return 0;
        File[] files = dir.listFiles();
        if (files == null) return 0;
        for (File f : files) {
            if (f.isFile()) size += f.length();
            else size += getDirectorySizeKb(f);
        }
        return size / 1024;
    }
}
