import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

public class DBHelper {

    // PostgreSQL connection details
    private static final String URL = "jdbc:postgresql://localhost:5432/webdownloader"; // corrected DB name
    private static final String USER = "postgres"; // your PostgreSQL username
    private static final String PASSWORD = "1";    // your PostgreSQL password

    // Load PostgreSQL driver
    static {
        try {
            Class.forName("org.postgresql.Driver");
            System.out.println("PostgreSQL JDBC Driver Registered!");
        } catch (ClassNotFoundException e) {
            System.err.println("PostgreSQL JDBC Driver not found. Include it in your library path!");
            e.printStackTrace();
        }
    }

    // Connect to PostgreSQL
    public static Connection connect() throws SQLException {
        return DriverManager.getConnection(URL, USER, PASSWORD);
    }

    // Create tables if they don't exist
    public static void createTables() {
        String createWebsite = "CREATE TABLE IF NOT EXISTS website ("
                + "id SERIAL PRIMARY KEY,"
                + "website_name VARCHAR(255) NOT NULL,"
                + "download_start_date_time TIMESTAMP,"
                + "download_end_date_time TIMESTAMP,"
                + "total_elapsed_time BIGINT,"
                + "total_downloaded_kilobytes BIGINT"
                + ");";

        String createLink = "CREATE TABLE IF NOT EXISTS link ("
                + "id SERIAL PRIMARY KEY,"
                + "link_name TEXT NOT NULL,"
                + "website_id INT REFERENCES website(id) ON DELETE CASCADE,"
                + "total_elapsed_time BIGINT,"
                + "total_downloaded_kilobytes BIGINT"
                + ");";

        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            stmt.execute(createWebsite);
            stmt.execute(createLink);
            System.out.println("Tables created successfully (if they did not exist).");
        } catch (SQLException e) {
            System.err.println("Error creating tables:");
            e.printStackTrace();
        }
    }

    // Insert a website record
    public static int insertWebsite(String name, long elapsedTime, long downloadedKB) {
        String sql = "INSERT INTO website (website_name, download_start_date_time, download_end_date_time, total_elapsed_time, total_downloaded_kilobytes) "
                + "VALUES (?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP + INTERVAL '1 second', ?, ?) RETURNING id;";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setLong(2, elapsedTime);
            ps.setLong(3, downloadedKB);

            ResultSet rs = ps.executeQuery();
            if (rs.next()) {
                int id = rs.getInt("id");
                System.out.println("Inserted website with ID: " + id);
                return id;
            }
        } catch (SQLException e) {
            System.err.println("Error inserting website:");
            e.printStackTrace();
        }
        return -1;
    }

    // Insert a link record
    public static void insertLink(String linkName, int websiteId, long elapsedTime, long downloadedKB) {
        String sql = "INSERT INTO link (link_name, website_id, total_elapsed_time, total_downloaded_kilobytes) VALUES (?, ?, ?, ?);";
        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, linkName);
            ps.setInt(2, websiteId);
            ps.setLong(3, elapsedTime);
            ps.setLong(4, downloadedKB);

            ps.executeUpdate();
            System.out.println("Inserted link: " + linkName);
        } catch (SQLException e) {
            System.err.println("Error inserting link:");
            e.printStackTrace();
        }
    }

    // Display downloaded website report
    public static void displayReport(String websiteName) {
        String selectWebsite = "SELECT * FROM website WHERE website_name = ?";
        String selectLinks = "SELECT * FROM link WHERE website_id = ?";

        try (Connection conn = connect();
             PreparedStatement psWebsite = conn.prepareStatement(selectWebsite)) {

            psWebsite.setString(1, websiteName);
            ResultSet rsWebsite = psWebsite.executeQuery();

            if (rsWebsite.next()) {
                int websiteId = rsWebsite.getInt("id");
                System.out.println("Website: " + rsWebsite.getString("website_name"));
                System.out.println("Download start: " + rsWebsite.getTimestamp("download_start_date_time"));
                System.out.println("Download end: " + rsWebsite.getTimestamp("download_end_date_time"));
                System.out.println("Total time (ms): " + rsWebsite.getLong("total_elapsed_time"));
                System.out.println("Total downloaded KB: " + rsWebsite.getLong("total_downloaded_kilobytes"));

                try (PreparedStatement psLinks = conn.prepareStatement(selectLinks)) {
                    psLinks.setInt(1, websiteId);
                    ResultSet rsLinks = psLinks.executeQuery();

                    System.out.println("Links downloaded:");
                    while (rsLinks.next()) {
                        System.out.println("- " + rsLinks.getString("link_name") +
                                " (" + rsLinks.getLong("total_downloaded_kilobytes") + " KB, " +
                                rsLinks.getLong("total_elapsed_time") + " ms)");
                    }
                }
            } else {
                System.out.println("No data found for website: " + websiteName);
            }

        } catch (SQLException e) {
            System.err.println("Error displaying report:");
            e.printStackTrace();
        }
    }
}
