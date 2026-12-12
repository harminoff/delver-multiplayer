package delvermpsetup;

import java.awt.Rectangle;
import java.awt.Robot;
import java.io.File;

import javax.imageio.ImageIO;

/**
 * Test only, never shipped: shows the setup's problem window as a failed launch would, moves it to the top left
 * corner of the screen (where nothing else covers it), saves a picture of it, and closes it.
 *
 *   java -cp "DelverMultiplayerSetup.jar;<this class's folder>" delvermpsetup.WindowShot <picture.png>
 */
public final class WindowShot {
    public static void main(final String[] args) throws Exception {
        System.setProperty("sun.java2d.d3d", "false");   // as Setup.main does
        final Report report = new Report();
        report.problem("delver.jar is read-only, so the code mod loader could not be put in, and Delver starts without code mods this time. "
                + "Clear \"Read-only\" in delver.jar's Properties (in C:\\Program Files (x86)\\Steam\\steamapps\\common\\Delver), then start Delver again.");
        Thread shooter = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(2000);
                    for (java.awt.Window each : java.awt.Window.getWindows()) {
                        if (!each.isShowing()) continue;
                        each.setLocation(40, 40);
                        Thread.sleep(800);
                        Rectangle at = each.getBounds();
                        ImageIO.write(new Robot().createScreenCapture(at), "png", new File(args[0]));
                        java.awt.image.BufferedImage drawn = new java.awt.image.BufferedImage(at.width, at.height, java.awt.image.BufferedImage.TYPE_INT_RGB);
                        java.awt.Graphics2D pen = drawn.createGraphics();
                        each.printAll(pen);
                        pen.dispose();
                        ImageIO.write(drawn, "png", new File(args[0].replace(".png", "-drawn.png")));
                        System.out.println("Saved " + args[0] + " (" + at.width + " by " + at.height + ")");
                        each.dispose();
                    }
                } catch (Exception problem) {
                    problem.printStackTrace();
                }
            }
        });
        shooter.setDaemon(true);
        shooter.start();
        Window.problem(report, new File("C:\\Program Files (x86)\\Steam\\steamapps\\common\\Delver\\multiplayer-setup-log.txt"), true);
        System.out.println(report.text());
        System.exit(0);
    }
}
