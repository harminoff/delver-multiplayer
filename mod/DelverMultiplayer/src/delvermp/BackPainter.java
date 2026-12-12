package delvermp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Makes a back view of a monster's sprite frame from its front, at run time, from whatever art the game has
 * loaded. Plain Java on an array of RGBA8888 pixels (as libGDX's Pixmap holds them), with nothing of the game
 * or of libGDX in it, so the same code can be tried outside the game.
 *
 * Every size here is a fraction of the cell, never a count of pixels, so a texture mod's larger sheet gets the
 * same treatment as the base game's 32-pixel cells. A frame is worked on alone: its figure is found (the
 * opaque pixels), then one of the recipes below paints over what shows only from the front, and the frame is
 * mirrored left to right, so that what the figure holds in its right hand is seen on the other side.
 *
 *   head   (people, skeletons, goblins) the head is found under any hair tuft or hood point (the first row
 *          from the top as wide as a head), and everything inside its outline is painted with the colour
 *          of its hair, hood or bare scalp, in the sprite's own shades of it: lighter on the crown, darker
 *          low down and on one side. The face, eyes, ears inside the outline and beard go with it. Below
 *          the head, small marks on the chest and belt (buckles, straps, studs) are painted over with the
 *          colours around them.
 *   blob   (creatures) in a part of the figure, every colour used by only a small share of it (eyes, teeth,
 *          mouths, pupils) is painted over with the colours around it.
 *
 *   keep   only mirrored.
 *
 * A frame whose figure lies on the floor (the end of a death) and an empty frame are left as they are, and so
 * is every later frame of that death.
 */
final class BackPainter {
    /** How one monster's frames are painted; see the table below. */
    static final class Recipe {
        String kind = "head";
        /** head: how far down the figure (from the top of the head to the feet) the head reaches. */
        float head = 0.5f;
        /**
         * head: where the head's colour comes from: "top" (the most used colour of its top that is not skin),
         * "darkest" (the darkest well-used colour there: dark hair drawn much like the outline), "ring" (just
         * inside its outline: a hood), "skin" (bald).
         */
        String hair = "top";
        /** head: this much of the head from the top is left as it is (a crown). */
        float keepTop = 0f;
        /** head: the hair covers only this middle share of the head's width, the rest is scalp (a mohawk); 1 for all of it. */
        float stripe = 1f;
        /** head: this much of the body under the head has its small marks painted over (0: none). */
        float torso = 0.5f;
        /** The colours that cover this share of a part are its own; the rest are marks to paint over. */
        float cover = 0.75f;
        /** blob: the part worked on, as fractions of the figure's box (left, right, top, bottom). */
        float x0 = 0f, x1 = 1f, y0 = 0f, y1 = 1f;
        /** The outline's own dark colour inside a part counts as a mark too (eyes drawn in it). */
        boolean ink;
        /** With ink: the ink is the figure's darkest colour, not its outline's (a figure in a glow). */
        boolean inkDark;
        /** Pixels next to the outline are left alone (the dark line inside a glow). */
        boolean keepRing;
        /** A strong colour this many degrees of hue away from the part's own counts as a mark (green eyes on brown); 0: off. */
        float hue = 0f;
        /** Pixels this much brighter than the part's own colours count as marks (glints, teeth, eye whites). */
        float bright = 0f;
        /** blob: the part's own colours are those of the whole figure, not of the part alone. */
        boolean global;
        /** Mirrored left to right (on unless "nomirror"). */
        boolean mirror = true;
        final String spec;

        Recipe(String spec) {
            this.spec = spec;
            for (String word : spec.trim().split("\\s+")) {
                if (word.isEmpty()) continue;
                int equals = word.indexOf('=');
                String key = equals < 0 ? word : word.substring(0, equals), value = equals < 0 ? "" : word.substring(equals + 1);
                if (equals < 0 && (key.equals("head") || key.equals("blob") || key.equals("keep"))) kind = key;
                else if (key.equals("head")) head = Float.parseFloat(value);
                else if (key.equals("hair")) hair = value;
                else if (key.equals("keeptop")) keepTop = Float.parseFloat(value);
                else if (key.equals("stripe")) stripe = Float.parseFloat(value);
                else if (key.equals("torso")) torso = Float.parseFloat(value);
                else if (key.equals("cover")) cover = Float.parseFloat(value);
                else if (key.equals("ink")) ink = true;
                else if (key.equals("inkdark")) ink = inkDark = true;
                else if (key.equals("keepring")) keepRing = true;
                else if (key.equals("hue")) hue = Float.parseFloat(value);
                else if (key.equals("bright")) bright = Float.parseFloat(value);
                else if (key.equals("nomirror")) mirror = false;
                else if (key.equals("global")) global = true;
                else if (key.equals("box")) {
                    String[] f = value.split(":");
                    x0 = Float.parseFloat(f[0]);
                    x1 = Float.parseFloat(f[1]);
                    y0 = Float.parseFloat(f[2]);
                    y1 = Float.parseFloat(f[3]);
                } else throw new IllegalArgumentException("unknown word in a back-view recipe: " + word);
            }
        }
    }

    /** The recipe for a monster the table does not name. */
    static final Recipe DEFAULT = new Recipe("head");

    /**
     * Each of the game's monsters by name. A monster not named here (a mod's own) gets DEFAULT; a frame no
     * monster uses is left as it is.
     */
    private static final Map<String, Recipe> TABLE = new HashMap<String, Recipe>();

    private static void put(String spec, String... names) {
        Recipe recipe = new Recipe(spec);
        for (String name : names) TABLE.put(name.toUpperCase(), recipe);
    }

    static {
        // People: hair, bald heads, hoods.
        put("head head=0.5 hair=darkest stripe=0.45 torso=0.8", "THIEF", "ARCHER", "FRIENDLY MAN", "SLOWMAN");
        put("head head=0.52 hair=skin torso=0.6", "THIEF2", "FASTMAN");
        put("head head=0.5 hair=top torso=0.5", "DRUID");
        put("head head=0.55 hair=top torso=0.5", "DRUIDETTE");
        put("head head=0.58 hair=top torso=0.4", "MAGE");
        put("head head=0.55 hair=skin torso=0.4", "ZOMBIE");
        put("head head=0.45 hair=skin torso=0.5", "GOBLIN");
        put("head head=0.5 hair=top torso=0.5", "GOBLIN WARRIOR");
        put("head head=0.42 hair=skin torso=0.3", "SKELETON", "SKELETON MINION", "SKELETON MAGE");
        put("head head=0.42 hair=ring keeptop=0.2 torso=0.4", "LICH");
        // Creatures.
        put("blob ink cover=0.8", "SLIME");
        put("blob box=0.2:0.8:0.35:1 ink cover=0.8 bright=40", "RED_SLIME");
        put("blob box=0.25:0.75:0:1 ink cover=0.7 bright=60", "BAT", "VAMPIRE BAT");
        put("blob box=0.4:1:0.3:1 global ink cover=0.6 bright=40 hue=50", "SPIDER");
        put("blob ink cover=0.75 bright=40", "WORM");
        put("blob global cover=0.55 bright=30", "EYE");
        put("blob inkdark keepring cover=0.6", "ANIMATED SKULL");
        put("blob box=0.25:0.8:0.1:0.9 ink cover=0.75", "GHOST");
    }

    /** The recipe for a monster: by "THEME/NAME" if the table has that (two monsters of one name), else by name. */
    static Recipe recipeFor(String theme, String name) {
        if (name == null) return DEFAULT;
        Recipe recipe = theme == null ? null : TABLE.get((theme + "/" + name).toUpperCase());
        if (recipe == null) recipe = TABLE.get(name.toUpperCase());
        return recipe != null ? recipe : DEFAULT;
    }

    /** One frame of a sheet to make a back view of. */
    static final class Job {
        final int frame;
        final Recipe recipe;
        /** The monster's standing frame, to tell a figure lying down from it. */
        final int standing;
        /** Part of a death: left as it is if the figure lies flat. */
        final boolean dying;
        final String monster;

        Job(int frame, Recipe recipe, int standing, boolean dying, String monster) {
            this.frame = frame;
            this.recipe = recipe;
            this.standing = standing;
            this.dying = dying;
            this.monster = monster;
        }
    }

    /** What deriving one sheet did, for the log. */
    static final class Result {
        int painted, flat, empty;
    }

    /**
     * The back sheet: a copy of the front with each job's frame replaced by its back view.
     *
     * @param front   the front sheet's pixels, RGBA8888, row by row from the top
     * @param columns cells across (the game's atlas columns); cells are square
     */
    static int[] derive(int[] front, int width, int height, int columns, List<Job> jobs, Result result) {
        int[] back = front.clone();
        int c = width / columns;
        int rows = height / c;
        Map<Integer, Integer> standingHeights = new HashMap<Integer, Integer>();
        Map<Integer, int[]> references = new HashMap<Integer, int[]>();
        Map<String, Integer> fellAt = new HashMap<String, Integer>();
        List<Job> inOrder = new ArrayList<Job>(jobs);
        java.util.Collections.sort(inOrder, new java.util.Comparator<Job>() {
            @Override
            public int compare(Job a, Job b) {
                return a.frame - b.frame;
            }
        });
        for (Job job : inOrder) {
            if (job.frame < 0 || job.frame >= columns * rows) continue;
            Cell cell = new Cell(front, width, (job.frame % columns) * c, (job.frame / columns) * c, c);
            if (cell.empty()) {
                result.empty++;
                continue;
            }
            if (job.dying) {
                Integer standing = standingHeights.get(job.standing);
                if (standing == null) {
                    Cell up = job.standing >= 0 && job.standing < columns * rows
                            ? new Cell(front, width, (job.standing % columns) * c, (job.standing / columns) * c, c) : null;
                    standing = up == null || up.empty() ? c : up.bottom - up.top + 1;
                    standingHeights.put(job.standing, standing);
                }
                // Lying down: much lower than standing, and wider than high (the body, not a cloud over it);
                // and once down, down for the rest of the death.
                int[] box = cell.bodyBox();
                int high = box[3] - box[1] + 1, wide = box[2] - box[0] + 1;
                Integer fell = fellAt.get(job.monster);
                if ((fell != null && job.frame > fell) || high < standing * 0.62f || (high < standing * 0.8f && wide > high * 1.3f)) {
                    if (fell == null || job.frame < fell) fellAt.put(job.monster, job.frame);
                    result.flat++;
                    continue;
                }
            }
            // The colours of the monster's head as its standing frame has them, for frames where they are
            // hard to tell (a flash of a spell, a turned head).
            int[] reference = null;
            if (job.recipe.kind.equals("head") && job.standing >= 0 && job.standing < columns * rows) {
                reference = references.get(job.standing);
                if (reference == null && !references.containsKey(job.standing)) {
                    Cell up = new Cell(front, width, (job.standing % columns) * c, (job.standing / columns) * c, c);
                    reference = up.empty() ? null : up.headColours(job.recipe);
                    references.put(job.standing, reference);
                }
            }
            cell.paint(job.recipe, reference);
            cell.writeTo(back, width);
            result.painted++;
        }
        return back;
    }

    /** One cell being worked on: its pixels, copied out of the sheet. */
    static final class Cell {
        final int c, x0, y0;
        final int[] p;
        int top = -1, bottom = -1, left, right;
        /** One pixel of the base game's art, in this sheet's pixels. */
        final int unit;
        private int outline;
        /** The figure joined to its lowest row, while a head is looked for. */
        private boolean[] body;

        Cell(int[] sheet, int width, int x0, int y0, int c) {
            this.c = c;
            this.x0 = x0;
            this.y0 = y0;
            unit = Math.max(1, Math.round(c / 32f));
            p = new int[c * c];
            for (int y = 0; y < c; y++) System.arraycopy(sheet, (y0 + y) * width + x0, p, y * c, c);
            left = c;
            right = -1;
            for (int y = 0; y < c; y++) {
                for (int x = 0; x < c; x++) {
                    if (!solid(x, y)) continue;
                    if (top < 0) top = y;
                    bottom = y;
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            }
        }

        boolean empty() {
            return top < 0;
        }

        /** {left, top, right, bottom} of the part of the figure joined to its lowest row. */
        int[] bodyBox() {
            boolean[] seen = bodyMask();
            int l = c, t = c, r = -1, b = -1;
            for (int i = 0; i < seen.length; i++) {
                if (!seen[i]) continue;
                int x = i % c, y = i / c;
                l = Math.min(l, x);
                r = Math.max(r, x);
                t = Math.min(t, y);
                b = Math.max(b, y);
            }
            return new int[] {l, t, r, b};
        }

        /** The part of the figure joined to its lowest row (not a hat or a cloud flying above it). */
        boolean[] bodyMask() {
            boolean[] seen = new boolean[c * c];
            int[] queue = new int[c * c];
            int head = 0, tail = 0;
            for (int x = 0; x < c; x++) {
                if (solid(x, bottom)) {
                    seen[bottom * c + x] = true;
                    queue[tail++] = bottom * c + x;
                }
            }
            while (head < tail) {
                int i = queue[head++], x = i % c, y = i / c;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (solid(nx, ny) && !seen[ny * c + nx]) {
                            seen[ny * c + nx] = true;
                            queue[tail++] = ny * c + nx;
                        }
                    }
                }
            }
            return seen;
        }

        void writeTo(int[] sheet, int width) {
            for (int y = 0; y < c; y++) System.arraycopy(p, y * c, sheet, (y0 + y) * width + x0, c);
        }

        boolean solid(int x, int y) {
            return x >= 0 && y >= 0 && x < c && y < c && (p[y * c + x] & 0xff) >= 128;
        }

        /** On the figure's outline: within one art pixel of the outside. */
        boolean edge(int x, int y) {
            if (!solid(x, y)) return false;
            for (int k = 1; k <= unit; k++) {
                if (!solid(x - k, y) || !solid(x + k, y) || !solid(x, y - k) || !solid(x, y + k)) return true;
            }
            return false;
        }

        void paint(Recipe recipe, int[] reference) {
            outline = mode(edgeColours());
            if (recipe.kind.equals("head")) paintHead(recipe, reference);
            else if (recipe.kind.equals("blob")) {
                int w = right - left + 1, h = bottom - top + 1;
                boolean[] region = new boolean[c * c];
                int rx0 = left + (int) (recipe.x0 * w), rx1 = left + (int) Math.ceil(recipe.x1 * w);
                int ry0 = top + (int) (recipe.y0 * h), ry1 = top + (int) Math.ceil(recipe.y1 * h);
                for (int y = ry0; y < ry1 && y < c; y++) {
                    for (int x = rx0; x < rx1 && x < c; x++) region[y * c + x] = solid(x, y);
                }
                erase(region, recipe);
            }
            if (recipe.mirror) mirror();
        }

        // The head recipe

        /** Where a frame's head is. */
        private final class Head {
            int top, bottom, left, right, mid;
            boolean[] mask;
        }

        /** The frame's head, or null if it has none to find. */
        private Head findHead(Recipe recipe) {
            // The figure's middle, from its lower part (legs and hips; what it holds is mostly higher up).
            int minRun = Math.max(2, Math.round(c * 0.17f));
            int window = Math.max(1, Math.round(c * 0.08f));
            int bodyMid = lowerMiddle();
            body = bodyMask();
            // The top of the head: the first row with a run of the figure over that middle as wide as a head
            // is (a tuft of hair, a hood's point or a raised weapon is narrower).
            int headTop = -1;
            for (int y = top; y <= bottom && headTop < 0; y++) {
                int[] run = runNear(y, bodyMid, window);
                if (run != null && !body[y * c + (run[0] + run[1]) / 2] && !body[y * c + run[0]]) continue;
                if (run != null && run[1] - run[0] + 1 >= minRun) headTop = y;
            }
            if (headTop < 0) return null;
            int tall = bottom - headTop + 1;
            int headBottom = headTop + Math.max(2, Math.round(recipe.head * tall));
            // The head's columns: where its upper rows are (lower down, arms and shoulders reach out as far).
            int n = headBottom - headTop;
            int upper = Math.max(2, Math.min(n, Math.round(n * 0.5f)));
            int[] lefts = new int[upper], rights = new int[upper], mids = new int[upper];
            for (int i = 0; i < upper; i++) {
                int[] run = runNear(headTop + i, bodyMid, window);
                if (run == null) run = new int[] {bodyMid, bodyMid};
                lefts[i] = run[0];
                rights[i] = run[1];
                mids[i] = (run[0] + run[1]) / 2;
            }
            int hl = median(lefts), hr = median(rights), mid = median(mids);
            if (hr - hl < minRun) return null;
            // The head itself: on each row, the run through its middle, kept within its columns.
            boolean[] head = new boolean[c * c];
            for (int y = headTop; y < headBottom; y++) {
                int[] run = runThrough(y, mid, hl, hr);
                if (run == null) continue;
                for (int x = Math.max(run[0], hl - unit); x <= Math.min(run[1], hr + unit); x++) head[y * c + x] = true;
            }

            Head found = new Head();
            found.top = headTop;
            found.bottom = headBottom;
            found.left = hl;
            found.right = hr;
            found.mid = mid;
            found.mask = head;
            return found;
        }

        /** {skin, hair} of the frame's head, or null. */
        int[] headColours(Recipe recipe) {
            outline = mode(edgeColours());
            Head h = findHead(recipe);
            if (h == null) return null;
            int skin = faceColour(h.mask, h.top, h.bottom, h.left, h.right);
            return new int[] {skin, hairColour(recipe, h.mask, h.top, h.bottom, h.left, h.right, skin)};
        }

        private void paintHead(Recipe recipe, int[] reference) {
            Head h = findHead(recipe);
            if (h == null) return;
            int headTop = h.top, headBottom = h.bottom, hl = h.left, hr = h.right, mid = h.mid, n = headBottom - headTop;
            boolean[] head = h.mask;
            int skin = faceColour(head, headTop, headBottom, hl, hr);
            int hair = hairColour(recipe, head, headTop, headBottom, hl, hr, skin);
            // A head that seems bald now when it has hair standing (the hair hidden by a flash or an arm), or
            // whose face is another colour altogether (a mouth wide open), keeps its standing colours.
            if (reference != null) {
                boolean looksBald = hair == skin || near(hair, skin, 30) || near(hair, reference[0], 40);
                boolean hasHair = !near(reference[1], reference[0], 30);
                if (looksBald && (hasHair || !near(skin, reference[0], 60))) {
                    skin = reference[0];
                    hair = reference[1];
                }
            }
            int dark = shadeOf(hair, 0.8f, skin), light = lightOf(hair, skin);
            int scalpDark = shadeOf(skin, 0.8f, hair), scalpLight = lightOf(skin, hair);
            int keepBelow = headTop + Math.round(recipe.keepTop * n);
            int[] out = p.clone();
            for (int y = Math.max(headTop, keepBelow); y < headBottom; y++) {
                for (int x = hl - unit; x <= hr + unit; x++) {
                    if (x < 0 || x >= c || !head[y * c + x] || edge(x, y)) continue;
                    // Only the inside of the head's outline: a hand or weapon touching it keeps its own edge.
                    float down = (y - headTop) / (float) Math.max(1, n - 1);
                    float across = (x - hl) / (float) Math.max(1, hr - hl);
                    boolean scalp = Math.abs(across - 0.5f) > recipe.stripe / 2f;
                    int colour = scalp ? skin : hair;
                    if (down > 0.8f || across > 0.86f) colour = scalp ? scalpDark : dark;
                    else if (down < 0.22f && across > 0.2f && across < 0.65f) colour = scalp ? scalpLight : light;
                    out[y * c + x] = (p[y * c + x] & 0xff) | (colour & 0xffffff00);
                }
            }
            System.arraycopy(out, 0, p, 0, p.length);

            // The front of the body: its small marks, over the head's width only (hands and weapons are to the side).
            if (recipe.torso > 0f) {
                int torsoBottom = headBottom + Math.round(recipe.torso * (bottom - headBottom + 1));
                boolean[] region = new boolean[c * c];
                for (int y = headBottom; y < torsoBottom && y < c; y++) {
                    int[] run = runThrough(y, mid, hl, hr);
                    if (run == null) continue;
                    for (int x = Math.max(run[0], hl + unit); x <= Math.min(run[1], hr - unit); x++) region[y * c + x] = true;
                }
                Recipe marks = new Recipe("blob");
                marks.cover = 0.75f;
                marks.bright = 70f;
                erase(region, marks);
            }
        }

        /** The commonest colour in the middle of the face (not the outline). */
        private int faceColour(boolean[] head, int headTop, int headBottom, int hl, int hr) {
            int n = headBottom - headTop;
            Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
            for (int y = headTop + Math.round(n * 0.4f); y < headTop + Math.round(n * 0.85f); y++) {
                for (int x = hl + Math.round((hr - hl) * 0.25f); x <= hl + Math.round((hr - hl) * 0.75f); x++) {
                    int colour = p[y * c + x];
                    if (!head[y * c + x] || near(colour, outline, 30)) continue;
                    add(counts, colour);
                }
            }
            return counts.isEmpty() ? outline : mode(counts);
        }

        private int hairColour(Recipe recipe, boolean[] head, int headTop, int headBottom, int hl, int hr, int skin) {
            if (recipe.hair.equals("skin")) return skin;
            int n = headBottom - headTop;
            Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
            boolean ring = recipe.hair.equals("ring");
            int from = headTop + Math.round(recipe.keepTop * n);
            int to = headTop + Math.round(n * (ring ? 0.75f : 0.4f));
            for (int y = from; y < to; y++) {
                for (int x = Math.max(0, hl - unit); x <= Math.min(c - 1, hr + unit); x++) {
                    if (!head[y * c + x] || edge(x, y)) continue;
                    if (ring && !nextToEdge(x, y, 2 * unit)) continue;
                    int colour = p[y * c + x];
                    if (near(colour, skin, 40) || near(colour, outline, 24)) continue;
                    add(counts, colour);
                }
            }
            int total = 0;
            for (int count : counts.values()) total += count;
            // Too little of it to be hair: a bald head.
            if (total < Math.max(3, (hr - hl) * unit / 2)) return skin;
            if (recipe.hair.equals("darkest")) {
                // Dark hair drawn mostly in the outline's colour: its darkest other colour of some share.
                int best = mode(counts);
                for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
                    if (entry.getValue() * 8 >= total && lum(entry.getKey()) < lum(best)) best = entry.getKey();
                }
                return best;
            }
            return mode(counts);
        }

        private boolean nextToEdge(int x, int y, int within) {
            for (int k = 1; k <= within; k++) {
                if (edge(x - k, y) || edge(x + k, y) || edge(x, y - k) || edge(x, y + k)) return true;
            }
            return false;
        }

        /** The darkest colour that is a fair share (a twentieth) of the figure. */
        private int darkest() {
            Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
            int total = 0;
            for (int i = 0; i < p.length; i++) {
                if ((p[i] & 0xff) < 128) continue;
                add(counts, p[i]);
                total++;
            }
            int best = outline;
            float bestLum = Float.MAX_VALUE;
            for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
                if (entry.getValue() * 20 >= total && lum(entry.getKey()) < bestLum) {
                    bestLum = lum(entry.getKey());
                    best = entry.getKey();
                }
            }
            return best;
        }

        /** The middle column of the figure's lower quarter. */
        private int lowerMiddle() {
            int from = bottom - Math.max(1, (bottom - top) / 4);
            int count = 0;
            for (int y = from; y <= bottom; y++) for (int x = 0; x < c; x++) if (solid(x, y)) count++;
            int[] xs = new int[Math.max(1, count)];
            int i = 0;
            for (int y = from; y <= bottom; y++) for (int x = 0; x < c; x++) if (solid(x, y)) xs[i++] = x;
            return count == 0 ? (left + right) / 2 : median(xs);
        }

        /** [left, right] of the widest run in a row that reaches within `window` of column x; null if none. */
        private int[] runNear(int y, int x, int window) {
            int[] best = null;
            for (int a = 0; a < c; ) {
                if (!solid(a, y)) {
                    a++;
                    continue;
                }
                int start = a;
                while (a < c && solid(a, y)) a++;
                int end = a - 1;
                if (end >= x - window && start <= x + window && (best == null || end - start > best[1] - best[0])) best = new int[] {start, end};
            }
            return best;
        }

        /** [left, right] of the widest run of the figure in a row. */
        private int[] longestRun(int y) {
            int bestL = 0, bestR = -1;
            for (int x = 0; x < c; ) {
                if (!solid(x, y)) {
                    x++;
                    continue;
                }
                int start = x;
                while (x < c && solid(x, y)) x++;
                if (x - 1 - start > bestR - bestL) {
                    bestL = start;
                    bestR = x - 1;
                }
            }
            return new int[] {bestL, bestR};
        }

        /** The run of the figure through column x in a row, or the one nearest it within [l, r]; null if none. */
        private int[] runThrough(int y, int x, int l, int r) {
            int at = -1;
            for (int d = 0; d <= Math.max(x - l, r - x) && at < 0; d++) {
                if (x - d >= l && solid(x - d, y)) at = x - d;
                else if (x + d <= r && solid(x + d, y)) at = x + d;
            }
            if (at < 0) return null;
            int a = at, b = at;
            while (solid(a - 1, y)) a--;
            while (solid(b + 1, y)) b++;
            return new int[] {a, b};
        }

        // Painting marks over

        /**
         * Paints over the marks in a part of the figure: colours used by only a small share of it (or the
         * outline's colour, or a much brighter colour, if the recipe says), with the colours around them,
         * growing in from the part's own colours. The outline is left alone.
         */
        private void erase(boolean[] region, Recipe recipe) {
            int ink = recipe.inkDark ? darkest() : outline;
            Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
            int total = 0;
            for (int i = 0; i < p.length; i++) {
                if (!(recipe.global ? solid(i % c, i / c) : region[i]) || edge(i % c, i / c)) continue;
                if (recipe.ink && near(p[i], ink, 20)) continue;
                add(counts, p[i]);
                total++;
            }
            if (total == 0) return;
            List<Map.Entry<Integer, Integer>> byCount = new ArrayList<Map.Entry<Integer, Integer>>(counts.entrySet());
            java.util.Collections.sort(byCount, new java.util.Comparator<Map.Entry<Integer, Integer>>() {
                @Override
                public int compare(Map.Entry<Integer, Integer> a, Map.Entry<Integer, Integer> b) {
                    return b.getValue() - a.getValue();
                }
            });
            List<Integer> base = new ArrayList<Integer>();
            int covered = 0;
            float meanLum = 0f;
            for (Map.Entry<Integer, Integer> entry : byCount) {
                if (covered >= recipe.cover * total) break;
                base.add(entry.getKey());
                covered += entry.getValue();
                meanLum += lum(entry.getKey()) * entry.getValue();
            }
            if (base.isEmpty()) return;
            meanLum /= Math.max(1, covered);
            float ownHue = base.isEmpty() ? 0f : hueOf(base.get(0));
            boolean[] mark = new boolean[p.length];
            int marks = 0;
            for (int i = 0; i < p.length; i++) {
                if (!region[i] || edge(i % c, i / c)) continue;
                int colour = p[i];
                boolean own = false;
                for (int b : base) {
                    if (near(colour, b, 22)) {
                        own = true;
                        break;
                    }
                }
                if (recipe.ink && near(colour, ink, 20)) own = false;
                if (recipe.bright > 0f && lum(colour) > meanLum + recipe.bright) own = false;
                if (recipe.hue > 0f && chroma(colour) > 40 && hueApart(hueOf(colour), ownHue) > recipe.hue) own = false;
                if (recipe.keepRing && nextToEdge(i % c, i / c, unit)) own = true;
                if (!own) {
                    mark[i] = true;
                    marks++;
                }
            }
            if (marks == 0) return;
            // Grown in from the part's own pixels, one ring at a time, each mark taking the commonest colour
            // of its painted or own neighbours.
            int[] queue = new int[p.length];
            boolean[] queued = new boolean[p.length];
            int head = 0, tail = 0;
            for (int i = 0; i < p.length; i++) {
                if (mark[i] && hasOwnNeighbour(i, mark, region)) {
                    queue[tail++] = i;
                    queued[i] = true;
                }
            }
            int fallback = base.get(0);
            while (head < tail) {
                int i = queue[head++];
                int x = i % c, y = i / c;
                Map<Integer, Integer> around = new HashMap<Integer, Integer>();
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if ((dx == 0 && dy == 0) || nx < 0 || ny < 0 || nx >= c || ny >= c) continue;
                        int j = ny * c + nx;
                        if (region[j] && !mark[j] && solid(nx, ny) && !edge(nx, ny)) add(around, p[j]);
                    }
                }
                p[i] = (p[i] & 0xff) | ((around.isEmpty() ? fallback : mode(around)) & 0xffffff00);
                mark[i] = false;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= c || ny >= c) continue;
                        int j = ny * c + nx;
                        if (mark[j] && !queued[j]) {
                            queue[tail++] = j;
                            queued[j] = true;
                        }
                    }
                }
            }
            for (int i = 0; i < p.length; i++) {
                if (mark[i]) p[i] = (p[i] & 0xff) | (fallback & 0xffffff00);
            }
        }

        private boolean hasOwnNeighbour(int i, boolean[] mark, boolean[] region) {
            int x = i % c, y = i / c;
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy;
                    if (nx < 0 || ny < 0 || nx >= c || ny >= c) continue;
                    int j = ny * c + nx;
                    if (region[j] && !mark[j] && solid(nx, ny) && !edge(nx, ny)) return true;
                }
            }
            return false;
        }

        private void mirror() {
            for (int y = 0; y < c; y++) {
                for (int x = 0; x < c / 2; x++) {
                    int a = y * c + x, b = y * c + c - 1 - x;
                    int t = p[a];
                    p[a] = p[b];
                    p[b] = t;
                }
            }
        }

        // Colours

        private Map<Integer, Integer> edgeColours() {
            Map<Integer, Integer> counts = new HashMap<Integer, Integer>();
            for (int y = 0; y < c; y++) {
                for (int x = 0; x < c; x++) {
                    if (edge(x, y)) add(counts, p[y * c + x]);
                }
            }
            return counts;
        }

        /** A darker shade of a colour: the sprite's own if it has one close to it, else made. */
        private int shadeOf(int colour, float factor, int not) {
            int wanted = scale(colour, factor);
            int best = wanted;
            float bestD = 28f;
            for (int i = 0; i < p.length; i++) {
                int q = p[i];
                if ((q & 0xff) < 128 || near(q, outline, 12) || near(q, not, 20)) continue;
                float d = distance(q, wanted);
                if (d < bestD && lum(q) < lum(colour)) {
                    bestD = d;
                    best = q;
                }
            }
            return best;
        }

        /** A lighter shade of a colour, only if the sprite has one close to it (else the colour itself). */
        private int lightOf(int colour, int not) {
            int wanted = scale(colour, 1.25f);
            int best = colour;
            float bestD = 30f;
            for (int i = 0; i < p.length; i++) {
                int q = p[i];
                if ((q & 0xff) < 128 || near(q, not, 20)) continue;
                float d = distance(q, wanted);
                if (d < bestD && lum(q) > lum(colour)) {
                    bestD = d;
                    best = q;
                }
            }
            return best;
        }
    }

    static int scale(int colour, float factor) {
        int r = Math.min(255, Math.round(((colour >>> 24) & 0xff) * factor));
        int g = Math.min(255, Math.round(((colour >>> 16) & 0xff) * factor));
        int b = Math.min(255, Math.round(((colour >>> 8) & 0xff) * factor));
        return r << 24 | g << 16 | b << 8 | (colour & 0xff);
    }

    static int chroma(int colour) {
        int r = (colour >>> 24) & 0xff, g = (colour >>> 16) & 0xff, b = (colour >>> 8) & 0xff;
        return Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
    }

    /** Hue in degrees, 0 to 360. */
    static float hueOf(int colour) {
        float r = ((colour >>> 24) & 0xff) / 255f, g = ((colour >>> 16) & 0xff) / 255f, b = ((colour >>> 8) & 0xff) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        if (d <= 0f) return 0f;
        float h = max == r ? ((g - b) / d) % 6f : max == g ? (b - r) / d + 2f : (r - g) / d + 4f;
        h *= 60f;
        return h < 0f ? h + 360f : h;
    }

    static float hueApart(float a, float b) {
        float d = Math.abs(a - b) % 360f;
        return d > 180f ? 360f - d : d;
    }

    static float lum(int colour) {
        return 0.299f * ((colour >>> 24) & 0xff) + 0.587f * ((colour >>> 16) & 0xff) + 0.114f * ((colour >>> 8) & 0xff);
    }

    static float distance(int a, int b) {
        int dr = ((a >>> 24) & 0xff) - ((b >>> 24) & 0xff);
        int dg = ((a >>> 16) & 0xff) - ((b >>> 16) & 0xff);
        int db = ((a >>> 8) & 0xff) - ((b >>> 8) & 0xff);
        return (float) Math.sqrt(dr * dr + dg * dg + db * db);
    }

    static boolean near(int a, int b, float within) {
        return distance(a, b) < within;
    }

    private static void add(Map<Integer, Integer> counts, int colour) {
        // Colours are compared without their alpha.
        Integer key = colour | 0xff;
        Integer had = counts.get(key);
        counts.put(key, had == null ? 1 : had + 1);
    }

    private static int mode(Map<Integer, Integer> counts) {
        int best = 0xff, bestCount = -1;
        for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
            if (entry.getValue() > bestCount) {
                best = entry.getKey();
                bestCount = entry.getValue();
            }
        }
        return best;
    }

    private static int median(int[] values) {
        int[] sorted = values.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }
}
