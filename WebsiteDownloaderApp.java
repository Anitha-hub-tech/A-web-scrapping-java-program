import java.util.Scanner;

public class WebsiteDownloaderApp {
    public static void main(String[] args) {
        DBHelper.createTables();

        Scanner scanner = new Scanner(System.in);
        System.out.println("=== Algorithm Inc: Website Downloader ===");
        System.out.print("Enter website URL (e.g. https://example.com): ");
        String url = scanner.nextLine();

        try {
            WebsiteDownloader downloader = new WebsiteDownloader(url);
            downloader.runDownload();

            while (true) {
                System.out.print("Enter a website name to view saved report, or press Enter to exit: ");
                String name = scanner.nextLine();
                if (name.isEmpty()) break;

                DBHelper.displayReport(name);
            }

        } catch (Exception e) {
            e.printStackTrace();
        }
        scanner.close();
        System.out.println("Exiting program.");
    }
}
