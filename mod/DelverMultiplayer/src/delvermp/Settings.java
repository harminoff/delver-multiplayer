package delvermp;

import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The player's own multiplayer settings, kept from one start of the game to the next: a small file beside the
 * game ("multiplayer-settings.txt", in the folder Identity keeps its file in), a "key=value" line for each
 * setting. Lines starting with # and lines that are not "key=value" are left out; a key the mod does not know
 * is kept as it is, so a setting written by a later version survives an earlier one.
 *
 * Two games run from one folder (as the tests do) would share the file. A game that names its identity file
 * (DELVERMP_ID_FILE, see Identity) gets a settings file of its own named after it: "multiplayer-id-join.txt"
 * goes with "multiplayer-settings-join.txt", and any other name "NAME.txt" with "NAME-settings.txt".
 *
 * Read on first use; set() keeps the value and writes the file at once. Game thread only.
 */
final class Settings {
    static final String DEFAULT_FILE = "multiplayer-settings.txt";

    /** Which figure stands for this player in the other game (Figure): one of Figure.NAMES. */
    static final String FIGURE = "figure";
    /** Whether the other players' names are shown over them: "on" (the default) or "off". */
    static final String NAME_TAGS = "nametags";
    /** Whether the host's lobby is public (anyone on Steam may find it and join), or for friends only. */
    static final String PUBLIC = "public";
    /** How many players the host's co-op run takes, the host among them (Session.partySize reads it). */
    static final String PLAYERS = "players";
    /** Quick messages (QuickMessages): "on" (the default) or "off", which neither shows nor sends any. */
    static final String QUICK = "quickmessages";
    /** The letter that opens the quick message list (T unless the game uses that key; QuickMessages.key). */
    static final String QUICK_KEY = "quickkey";

    /** How the connection is doing, on the screen while playing (Readout): "on" or "off" (the default). */
    static final String READOUT = "connection";

    private static Map<String, String> values;

    private Settings() {
    }

    /** The value kept for the key, or the fallback when there is none. */
    static String get(String key, String fallback) {
        load();
        String value = values.get(key);
        return value == null || value.isEmpty() ? fallback : value;
    }

    /** "on", "yes", "true" or "1" is on; "off", "no", "false" or "0" is off; anything else is the fallback. */
    static boolean on(String key, boolean fallback) {
        String value = get(key, "").trim().toLowerCase(java.util.Locale.ROOT);
        if (value.equals("on") || value.equals("yes") || value.equals("true") || value.equals("1")) return true;
        if (value.equals("off") || value.equals("no") || value.equals("false") || value.equals("0")) return false;
        return fallback;
    }

    /** Keeps the value and writes the file. A key is letters, digits, dots, dashes and underscores; a value is one line. */
    static void set(String key, String value) {
        if (key == null || !key.matches("[A-Za-z0-9_.\\-]{1,64}")) throw new IllegalArgumentException("not a settings key: " + key);
        String clean = value == null ? "" : value.replaceAll("[\\r\\n]", " ").trim();
        load();
        if (clean.equals(values.get(key))) return;
        values.put(key, clean);
        save();
    }

    static void set(String key, boolean on) {
        set(key, on ? "on" : "off");
    }

    /** A whole number kept for the key, held between low and high; the fallback when there is none or it is not a number. */
    static int number(String key, int fallback, int low, int high) {
        String value = get(key, "").trim();
        if (value.isEmpty()) return fallback;
        try {
            return Math.max(low, Math.min(high, Integer.parseInt(value)));
        } catch (NumberFormatException notANumber) {
            return fallback;
        }
    }

    /** Writes every setting to the file. */
    static synchronized void save() {
        load();
        File file = new File(fileName());
        StringBuilder out = new StringBuilder("# Delver Multiplayer settings: one key=value a line\n");
        for (Map.Entry<String, String> entry : values.entrySet()) out.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        try {
            Files.write(file.toPath(), out.toString().getBytes("UTF-8"));
        } catch (Throwable unwritable) {
            Main.log("could not keep the settings in " + file + " (they last until the game closes): " + unwritable);
        }
    }

    private static synchronized void load() {
        if (values != null) return;
        values = new LinkedHashMap<String, String>();
        File file = new File(fileName());
        try {
            if (file.isFile()) {
                for (String line : new String(Files.readAllBytes(file.toPath()), "UTF-8").split("\\r?\\n")) {
                    String trimmed = line.trim();
                    if (trimmed.startsWith("﻿")) trimmed = trimmed.substring(1);
                    int equals = trimmed.indexOf('=');
                    if (trimmed.startsWith("#") || equals <= 0) continue;
                    String key = trimmed.substring(0, equals).trim();
                    if (key.matches("[A-Za-z0-9_.\\-]{1,64}")) values.put(key, trimmed.substring(equals + 1).trim());
                }
                Main.log("settings from " + file.getName() + ": " + values);
            }
        } catch (Throwable unreadable) {
            Main.log("could not read " + file + ": " + unreadable);
        }
    }

    /** The settings file's name: beside the identity file, and named after it when one is named. */
    static String fileName() {
        String id = System.getenv("DELVERMP_ID_FILE");
        if (id == null || id.trim().isEmpty()) return DEFAULT_FILE;
        String named = Identity.fileName();
        if (named.equals(Identity.DEFAULT_FILE)) return DEFAULT_FILE;
        if (named.startsWith("multiplayer-id")) return "multiplayer-settings" + named.substring("multiplayer-id".length());
        int dot = named.lastIndexOf('.');
        return (dot > 0 ? named.substring(0, dot) : named) + "-settings" + (dot > 0 ? named.substring(dot) : ".txt");
    }
}
