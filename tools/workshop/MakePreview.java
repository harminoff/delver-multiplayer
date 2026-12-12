import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;

/**
 * Draws the Workshop preview image, modPreview.png: a torch-lit dungeon corridor with two adventurers in it and the
 * mod's name, square, 640 by 640. Everything is drawn here (no game art), so it can be made again at any time:
 *
 *   java tools\workshop\MakePreview.java workshop\modPreview.png
 *
 * The scene is drawn as pixel art at 160 by 160 and scaled up four times; the words are drawn at full size in a
 * blocky letter of their own, large enough to read on a Workshop thumbnail.
 */
public final class MakePreview {
    private static final int BASE = 160, SCALE = 4, SIZE = BASE * SCALE;
    private static final int VX = 80, TOP = 78, BOTTOM = 112, LEFT = 62, RIGHT = 98;

    public static void main(String[] args) throws Exception {
        File out = new File(args.length > 0 ? args[0] : "modPreview.png");
        BufferedImage scene = new BufferedImage(BASE, BASE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = scene.createGraphics();
        corridor(g);
        torch(g, 22, 72);
        torch(g, 136, 72);
        knight(g, 56, 139);
        mage(g, 106, 139);
        g.dispose();
        light(scene);

        BufferedImage image = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB);
        Graphics2D big = image.createGraphics();
        big.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        big.drawImage(scene, 0, 0, SIZE, SIZE, null);
        // Darker behind the words, so they stand out.
        big.setPaint(new GradientPaint(0, 0, new Color(8, 6, 10, 235), 0, 250, new Color(8, 6, 10, 0)));
        big.fillRect(0, 0, SIZE, 250);
        big.setPaint(new GradientPaint(0, SIZE - 120, new Color(8, 6, 10, 0), 0, SIZE, new Color(8, 6, 10, 230)));
        big.fillRect(0, SIZE - 120, SIZE, 120);
        words(big, "DELVER", 14, 26, new Color(255, 222, 120), new Color(214, 132, 40));
        words(big, "MULTIPLAYER", 8, 142, new Color(250, 246, 236), new Color(176, 188, 210));
        words(big, "2-PLAYER CO-OP", 6, SIZE - 66, new Color(255, 222, 120), new Color(230, 160, 60));
        big.dispose();
        ImageIO.write(image, "png", out);
        System.out.println("Wrote " + out + " (" + out.length() + " bytes, " + SIZE + " by " + SIZE + ")");
    }

    // ---- The corridor ----------------------------------------------------------------------------------

    private static void corridor(Graphics2D g) {
        g.setColor(new Color(18, 14, 20));
        g.fillRect(0, 0, BASE, BASE);
        // Ceiling, floor, walls, in one-point perspective towards the stairs at the end.
        fill(g, new Color(28, 23, 26), 0, 0, BASE, 0, RIGHT, TOP, LEFT, TOP);
        fill(g, new Color(58, 50, 47), 0, BASE, BASE, BASE, RIGHT, BOTTOM, LEFT, BOTTOM);
        fill(g, new Color(72, 62, 60), 0, 0, LEFT, TOP, LEFT, BOTTOM, 0, BASE);
        fill(g, new Color(66, 57, 56), BASE, 0, RIGHT, TOP, RIGHT, BOTTOM, BASE, BASE);
        // Floor tiles: lines to the vanishing point, and rows closer together further away.
        g.setColor(new Color(40, 34, 32));
        for (int i = -4; i <= 4; i++) g.drawLine(VX + i * 40, BASE, VX + i * 4, BOTTOM);
        for (double t = 0.08; t < 1; t = t * 1.0 + 0.11 + t * 0.35) {
            int y = (int) Math.round(BOTTOM + (BASE - BOTTOM) * t);
            g.drawLine(0, y, BASE, y);
        }
        // Bricks on both walls.
        Color mortar = new Color(44, 37, 36);
        for (int side = 0; side < 2; side++) {
            int wallX = side == 0 ? LEFT : RIGHT, edge = side == 0 ? 0 : BASE;
            for (int row = 0; row <= 12; row++) {
                double f = row / 12.0;
                int yEdge = (int) Math.round(0 + BASE * f), yWall = (int) Math.round(TOP + (BOTTOM - TOP) * f);
                g.setColor(mortar);
                g.drawLine(edge, yEdge, wallX, yWall);
                if (row == 12) break;
                // Joints between bricks, staggered row by row, closer together towards the far end.
                for (int c = 0; c < 6; c++) {
                    double along = (c + (row % 2) * 0.5) / 6.0;
                    double depth = Math.pow(along, 0.55);
                    int x = (int) Math.round(edge + (wallX - edge) * depth);
                    double nextF = (row + 1) / 12.0;
                    int y0 = (int) Math.round(BASE * f + (TOP + (BOTTOM - TOP) * f - BASE * f) * depth);
                    int y1 = (int) Math.round(BASE * nextF + (TOP + (BOTTOM - TOP) * nextF - BASE * nextF) * depth);
                    g.drawLine(x, y0 + 1, x, y1 - 1);
                }
            }
        }
        // The way on: a dark opening with stairs going down.
        g.setColor(new Color(6, 5, 8));
        g.fillRect(LEFT + 4, TOP + 4, RIGHT - LEFT - 8, BOTTOM - TOP - 4);
        for (int s = 0; s < 5; s++) {
            int c = 40 - s * 7;
            g.setColor(new Color(c + 8, c, c - 2 < 0 ? 0 : c - 2));
            g.fillRect(LEFT + 6 + s, BOTTOM - 4 - s * 5, RIGHT - LEFT - 12 - 2 * s, 2);
        }
        g.setColor(new Color(92, 80, 74));
        g.drawRect(LEFT + 3, TOP + 3, RIGHT - LEFT - 6, BOTTOM - TOP - 3);
    }

    private static void fill(Graphics2D g, Color color, int... xy) {
        Polygon shape = new Polygon();
        for (int i = 0; i < xy.length; i += 2) shape.addPoint(xy[i], xy[i + 1]);
        g.setColor(color);
        g.fillPolygon(shape);
    }

    private static void torch(Graphics2D g, int x, int y) {
        g.setColor(new Color(60, 40, 24));
        g.fillRect(x - 1, y, 3, 9);
        g.setColor(new Color(30, 22, 16));
        g.fillRect(x - 2, y + 8, 5, 2);
        g.setColor(new Color(232, 96, 30));
        g.fillRect(x - 2, y - 5, 5, 5);
        g.setColor(new Color(255, 190, 60));
        g.fillRect(x - 1, y - 7, 3, 6);
        g.setColor(new Color(255, 244, 190));
        g.fillRect(x, y - 4, 1, 3);
    }

    // ---- The two adventurers ------------------------------------------------------------------------------

    /** A rectangle with a dark outline round it. */
    private static void part(Graphics2D g, Color color, int x, int y, int w, int h) {
        g.setColor(new Color(20, 15, 18));
        g.fillRect(x - 1, y - 1, w + 2, h + 2);
        g.setColor(color);
        g.fillRect(x, y, w, h);
    }

    private static void knight(Graphics2D g, int x, int feet) {
        Color steel = new Color(170, 178, 192), shade = new Color(110, 118, 132);
        // Sword, raised.
        part(g, new Color(222, 228, 236), x - 12, feet - 58, 2, 28);
        part(g, new Color(232, 190, 64), x - 15, feet - 31, 8, 2);
        part(g, new Color(96, 64, 40), x - 12, feet - 29, 2, 5);
        part(g, new Color(74, 78, 92), x - 5, feet - 13, 4, 13);
        part(g, new Color(74, 78, 92), x + 1, feet - 13, 4, 13);
        part(g, new Color(44, 34, 30), x - 6, feet - 3, 5, 3);
        part(g, new Color(44, 34, 30), x + 1, feet - 3, 5, 3);
        part(g, new Color(58, 92, 168), x - 7, feet - 31, 14, 19);
        part(g, shade, x - 10, feet - 30, 3, 9);
        part(g, steel, x - 11, feet - 30, 3, 4);
        part(g, new Color(96, 64, 40), x - 7, feet - 19, 14, 2);
        // Shield.
        part(g, new Color(168, 42, 38), x + 5, feet - 29, 9, 13);
        g.setColor(new Color(232, 190, 64));
        g.fillRect(x + 9, feet - 28, 1, 11);
        g.fillRect(x + 6, feet - 24, 7, 1);
        // Helmet with a slit and a plume.
        part(g, new Color(200, 48, 44), x - 1, feet - 50, 3, 6);
        part(g, steel, x - 5, feet - 44, 10, 13);
        g.setColor(shade);
        g.fillRect(x + 3, feet - 44, 2, 13);
        g.setColor(new Color(16, 12, 14));
        g.fillRect(x - 4, feet - 39, 8, 1);
        g.setColor(new Color(255, 214, 120));
        g.fillRect(x - 3, feet - 39, 1, 1);
        g.fillRect(x + 1, feet - 39, 1, 1);
    }

    private static void mage(Graphics2D g, int x, int feet) {
        Color robe = new Color(62, 138, 74), dark = new Color(40, 94, 51);
        // Staff with a glowing stone.
        part(g, new Color(110, 76, 44), x + 10, feet - 52, 2, 52);
        part(g, new Color(120, 230, 255), x + 9, feet - 56, 4, 4);
        part(g, new Color(44, 34, 30), x - 6, feet - 3, 5, 3);
        part(g, new Color(44, 34, 30), x + 1, feet - 3, 5, 3);
        // Robe, wider at the hem.
        g.setColor(new Color(20, 15, 18));
        g.fillPolygon(new int[]{x - 8, x + 8, x + 10, x - 10}, new int[]{feet - 33, feet - 33, feet - 2, feet - 2}, 4);
        g.setColor(robe);
        g.fillPolygon(new int[]{x - 7, x + 7, x + 9, x - 9}, new int[]{feet - 32, feet - 32, feet - 3, feet - 3}, 4);
        g.setColor(dark);
        g.fillRect(x - 1, feet - 30, 2, 27);
        part(g, new Color(232, 190, 64), x - 8, feet - 20, 16, 2);
        part(g, robe, x + 6, feet - 31, 4, 10);
        part(g, new Color(224, 176, 138), x + 9, feet - 23, 3, 3);
        part(g, robe, x - 10, feet - 31, 4, 12);
        // Hood, with a face in its shadow.
        part(g, dark, x - 6, feet - 47, 12, 16);
        g.setColor(robe);
        g.fillRect(x - 5, feet - 46, 10, 3);
        g.setColor(new Color(150, 112, 88));
        g.fillRect(x - 3, feet - 41, 6, 6);
        g.setColor(new Color(20, 15, 18));
        g.fillRect(x - 2, feet - 39, 1, 1);
        g.fillRect(x + 1, feet - 39, 1, 1);
    }

    // ---- Light ------------------------------------------------------------------------------------------

    /** Warm torchlight and the staff's cold glow, added to the scene; darker towards the corners. */
    private static void light(BufferedImage scene) {
        double[][] lights = {{22, 66, 46, 1.0, 0.62, 0.28}, {136, 66, 46, 1.0, 0.62, 0.28}, {117, 81, 24, 0.35, 0.8, 1.0}, {80, 138, 60, 0.6, 0.45, 0.3}};
        for (int y = 0; y < BASE; y++) {
            for (int x = 0; x < BASE; x++) {
                int rgb = scene.getRGB(x, y);
                double r = (rgb >> 16 & 255) / 255.0, gr = (rgb >> 8 & 255) / 255.0, b = (rgb & 255) / 255.0;
                double lr = 0.45, lg = 0.42, lb = 0.46;
                for (double[] l : lights) {
                    double d = Math.hypot(x - l[0], y - l[1]) / l[2];
                    double strength = Math.max(0, 1 - d);
                    strength *= strength;
                    lr += l[3] * strength * 1.4;
                    lg += l[4] * strength * 1.4;
                    lb += l[5] * strength * 1.4;
                }
                double corner = Math.hypot(x - BASE / 2.0, y - BASE / 2.0) / (BASE * 0.72);
                double vignette = Math.max(0.35, 1 - corner * corner);
                int nr = clamp(r * lr * vignette * 1.25), ng = clamp(gr * lg * vignette * 1.25), nb = clamp(b * lb * vignette * 1.25);
                scene.setRGB(x, y, nr << 16 | ng << 8 | nb);
            }
        }
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v * 255)));
    }

    // ---- Words, in a blocky letter of their own -------------------------------------------------------------

    private static final String LETTERS = "ABCDEILMOPRTUVY2- ";
    private static final String[][] GLYPHS = {
            {".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"},
            {"####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."},
            {".###.", "#...#", "#....", "#....", "#....", "#...#", ".###."},
            {"####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."},
            {"#####", "#....", "#....", "####.", "#....", "#....", "#####"},
            {".###.", "..#..", "..#..", "..#..", "..#..", "..#..", ".###."},
            {"#....", "#....", "#....", "#....", "#....", "#....", "#####"},
            {"#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#"},
            {".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."},
            {"####.", "#...#", "#...#", "####.", "#....", "#....", "#...."},
            {"####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"},
            {"#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."},
            {"#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."},
            {"#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#.."},
            {"#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#.."},
            {".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"},
            {".....", ".....", ".....", ".###.", ".....", ".....", "....."},
            {".....", ".....", ".....", ".....", ".....", ".....", "....."},
    };

    /** A line of words centred across the image, each letter's dot 'dot' pixels, with a dark outline and a shadow. */
    private static void words(Graphics2D g, String text, int dot, int top, Color upper, Color lower) {
        int width = text.length() * 6 * dot - dot;
        int left = (SIZE - width) / 2;
        int pad = Math.max(3, dot / 2);
        // Shadow, then outline, then the letters with a light top and a darker foot.
        paint(g, text, dot, left + pad, top + pad, new Color(0, 0, 0, 170), null, 0);
        for (int dx = -pad; dx <= pad; dx += pad) {
            for (int dy = -pad; dy <= pad; dy += pad) paint(g, text, dot, left + dx, top + dy, new Color(22, 14, 12), null, 0);
        }
        paint(g, text, dot, left, top, upper, lower, 7 * dot);
    }

    private static void paint(Graphics2D g, String text, int dot, int left, int top, Color color, Color lower, int height) {
        if (lower != null) g.setPaint(new GradientPaint(0, top, color, 0, top + height, lower));
        else g.setColor(color);
        for (int i = 0; i < text.length(); i++) {
            int which = LETTERS.indexOf(text.charAt(i));
            if (which < 0) throw new IllegalArgumentException("no letter for " + text.charAt(i));
            String[] glyph = GLYPHS[which];
            for (int row = 0; row < 7; row++) {
                for (int col = 0; col < 5; col++) {
                    if (glyph[row].charAt(col) == '#') g.fillRect(left + (i * 6 + col) * dot, top + row * dot, dot, dot);
                }
            }
        }
    }
}
