import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintStream;
import java.util.Arrays;
import java.util.Date;

/**
 * Test only, never shipped: stands in for delver.exe in Steam's %command% where the real game need not run.
 * Adds a line saying it was started, with what and from where, to the file named by FAKE_DELVER_LOG, and exits.
 */
public final class FakeDelver {
    public static void main(String[] args) throws Exception {
        PrintStream out = new PrintStream(new FileOutputStream(System.getenv("FAKE_DELVER_LOG"), true), true, "UTF-8");
        out.println(new Date() + " fake delver.exe started, arguments " + Arrays.asList(args) + ", working folder " + new File("").getAbsolutePath());
        out.close();
        System.exit(args.length > 0 && args[0].startsWith("exit=") ? Integer.parseInt(args[0].substring(5)) : 0);
    }
}
