import com.codedisaster.steamworks.SteamAPI;
import com.codedisaster.steamworks.SteamAPICall;
import com.codedisaster.steamworks.SteamAuth;
import com.codedisaster.steamworks.SteamID;
import com.codedisaster.steamworks.SteamPublishedFileID;
import com.codedisaster.steamworks.SteamRemoteStorage;
import com.codedisaster.steamworks.SteamResult;
import com.codedisaster.steamworks.SteamUGC;
import com.codedisaster.steamworks.SteamUGCCallback;
import com.codedisaster.steamworks.SteamUGCDetails;
import com.codedisaster.steamworks.SteamUGCQuery;
import com.codedisaster.steamworks.SteamUGCUpdateHandle;
import com.codedisaster.steamworks.SteamUser;
import com.codedisaster.steamworks.SteamUserCallback;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts Delver Multiplayer's upload folder on the Steam Workshop, as Delver's editor does from Mods > Upload Mod to
 * Workshop, with the change notes and the description, which the editor leaves to be pasted in by hand. Adapted
 * from the Delver HD project's uploader (tools/workshop/WorkshopUpload.java there), without its screenshots.
 *
 * It uses the Steam library that comes in the editor's own jar (steamworks4j), so it runs with DelvEdit.jar on
 * the class path, from a folder that holds the game's steam_appid.txt, with Steam running and signed in. It asks
 * for no name or password: Steam itself is who uploads. tools/upload-workshop.ps1 starts it.
 *
 *   --folder DIR         the upload folder (it holds modInfo.json once the item exists, and modPreview.png)
 *   --title TEXT         the item's title
 *   --notes FILE         the change notes for this upload
 *   --description FILE   the item's description (left as it is if not given)
 *   --visibility WHO     public, friends or private (left as it is if not given; FRIENDS-ONLY for a new item)
 *   --screenshots DIR    pictures for the item's page beside its preview: every screenshot-*.png or .jpg in DIR,
 *                        in name order. The ones an earlier upload put there are taken off first, so the page
 *                        shows exactly these. (The game's Steam library is too old to offer this call, so it is
 *                        made straight to steam_api64.dll, which has it: see Pictures.)
 *   --loader-id ID       the Workshop id of Harminoff's Mod Loader, for {LOADER_ID} in the texts
 *   --create             make a new item when the folder has no modInfo.json; without it that is an error
 *   --check              upload nothing: say what would be sent, and what Steam has for the item now
 *   --plan               upload nothing and ask Steam nothing: only say what would be sent
 *
 * In the description and the change notes, lines that start with ";;" are notes for whoever edits the file and
 * are not sent, {ITEM_ID} is replaced with the item's id (for a new item, once Steam has made it) and {LOADER_ID} with
 * --loader-id, the id of Harminoff's Mod Loader. {ITEM_ID} is filled in README.txt in the folder too before it goes up;
 * {LOADER_ID} is there already (tools/package-workshop.ps1). Nothing goes up that still has {LOADER_ID} in it.
 */
public final class WorkshopUpload implements SteamUGCCallback, SteamUserCallback {
    private static final int DELVER = 249630;
    /** Steam takes no more than this in a description or in change notes. */
    private static final int LONGEST = 8000;
    private static final String ID = "{ITEM_ID}";
    private static final String LOADER = "{LOADER_ID}";

    private SteamUGC ugc;
    private boolean answered;
    private SteamResult result;
    private boolean agreement;
    private long made;
    private SteamUGCDetails found;
    /** The original file names of the pictures the item's page has beside its preview, by their index there. */
    private final java.util.List<String> there = new java.util.ArrayList<String>();
    private static boolean steamStarted;

    public static void main(String[] args) {
        int code;
        try {
            code = new WorkshopUpload().run(args);
        } catch (Throwable problem) {
            System.out.println("FAILED: " + problem.getMessage());
            code = 1;
        }
        if (steamStarted) {
            try {
                SteamAPI.shutdown();
            } catch (Throwable ignored) {
            }
        }
        System.exit(code);
    }

    private int run(String[] args) throws Throwable {
        String folderName = null, title = null, notesFile = null, descriptionFile = null, visibilityName = null, screenshotsName = null, loaderId = null;
        boolean create = false, check = false, plan = false;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("--create")) create = true;
            else if (arg.equals("--check")) check = true;
            else if (arg.equals("--plan")) plan = true;
            else if (!arg.startsWith("--")) throw new IllegalArgumentException("unknown: " + arg);
            else if (i + 1 >= args.length || args[i + 1].startsWith("--")) throw new IllegalArgumentException(arg + " needs a value");
            else if (arg.equals("--folder")) folderName = args[++i];
            else if (arg.equals("--title")) title = args[++i];
            else if (arg.equals("--notes")) notesFile = args[++i];
            else if (arg.equals("--description")) descriptionFile = args[++i];
            else if (arg.equals("--loader-id")) loaderId = args[++i];
            else if (arg.equals("--visibility")) visibilityName = args[++i];
            else if (arg.equals("--screenshots")) screenshotsName = args[++i];
            else throw new IllegalArgumentException("unknown: " + arg);
        }
        if (check && plan) throw new IllegalArgumentException("--check and --plan: one or the other");
        java.util.List<File> screenshots = new java.util.ArrayList<File>();
        if (screenshotsName != null) {
            File[] all = new File(screenshotsName).listFiles();
            if (all == null) throw new IllegalArgumentException("no folder " + screenshotsName);
            java.util.Arrays.sort(all);
            for (File one : all) {
                String name = one.getName().toLowerCase();
                if (!one.isFile() || !name.startsWith("screenshot-") || !(name.endsWith(".png") || name.endsWith(".jpg"))) continue;
                if (one.length() >= 1024 * 1024) throw new IllegalArgumentException(one.getName() + " is " + one.length() + " bytes; keep a picture under 1 MB");
                screenshots.add(one);
            }
            System.out.println("Pictures for the page: " + screenshots.size() + " in " + screenshotsName);
        }
        if (folderName == null) throw new IllegalArgumentException("--folder is needed");
        File folder = new File(folderName).getCanonicalFile();
        if (!folder.isDirectory()) throw new IllegalArgumentException("no such folder: " + folder);
        File preview = new File(folder, "modPreview.png");
        if (!preview.isFile()) throw new IllegalArgumentException("no modPreview.png in " + folder);
        String notes = notesFile == null ? "" : text(notesFile, "change notes");
        String description = descriptionFile == null ? null : text(descriptionFile, "description");
        if (loaderId != null) {
            notes = notes.replace(LOADER, loaderId);
            if (description != null) description = description.replace(LOADER, loaderId);
        }
        File players = new File(folder, "README.txt");
        boolean noLoader = notes.contains(LOADER) || (description != null && description.contains(LOADER)) || (players.isFile() && read(players).contains(LOADER));
        if (noLoader) {
            String why = LOADER + " is still in the texts: the Workshop id of Harminoff's Mod Loader goes in workshop\\loader-id.txt, then make the folder again";
            if (!check && !plan) throw new IllegalArgumentException(why);
            System.out.println("NOT READY TO UPLOAD: " + why);
        }
        SteamRemoteStorage.PublishedFileVisibility visibility = visibility(visibilityName);

        File info = new File(folder, "modInfo.json");
        long id = 0;
        if (info.isFile()) {
            // The editor writes it without quotes: {workshopId:123,title:A Mod,image:modPreview.png}
            Matcher at = Pattern.compile("\"?workshopId\"?\\s*:\\s*\"?(\\d+)").matcher(read(info));
            if (!at.find()) throw new IllegalArgumentException("no workshopId in " + info + " (it should not be in the upload folder before the item exists)");
            id = Long.parseLong(at.group(1));
        }
        if (id != 0 && create) throw new IllegalArgumentException("--create, but the folder's modInfo.json already names item " + id + ": leave --create out to update it");
        if (id == 0 && !create && !check && !plan) {
            throw new IllegalArgumentException("no modInfo.json in " + folder + ": this would be a new Workshop item; pass --create (-Create) if that is meant");
        }
        if (title == null && id == 0) throw new IllegalArgumentException("--title is needed for a new item");
        File readme = new File(folder, "README.txt");

        long[] size = size(folder);
        System.out.println("Folder: " + folder + " (" + size[1] + " files, " + size[0] / 1024 + " KB)");
        System.out.println("Item: " + (id == 0 ? "a new one" : String.valueOf(id)));
        if (title != null) System.out.println("Title: " + title);
        System.out.println("Change notes: " + (notes.isEmpty() ? "none" : notes.length() + " characters, starting \"" + start(notes) + "\""));
        System.out.println("Description: " + (description == null ? "left as it is" : bytes(description) + " bytes"
                + (description.contains(ID) ? (id == 0 ? ", with the new item's id put in once Steam has made it" : ", with " + id + " put in") : "")));
        System.out.println("Visibility: " + (visibility != null ? name(visibility) : id == 0 ? "friends only (a new item)" : "left as it is"));
        if (readme.isFile() && read(readme).contains(ID)) {
            System.out.println("README.txt: " + (id == 0 ? "the new item's id put in once Steam has made it" : "item " + id + " put in"));
        }
        if (plan) {
            System.out.println("Planned only: Steam was not asked anything, and nothing was uploaded.");
            return 0;
        }

        steamStarted = true;
        if (!SteamAPI.init()) {
            throw new IllegalStateException("Steam did not answer: is Steam running and signed in, and is this started from a folder with steam_appid.txt?");
        }
        ugc = new SteamUGC(this);
        SteamID me = new SteamUser(this).getSteamID();

        if (id != 0) {
            // What Steam has now, and whose it is: an update to somebody else's item would only fail at the end.
            SteamUGCQuery query = ugc.createQueryUGCDetailsRequest(new SteamPublishedFileID(id));
            ugc.setReturnLongDescription(query, true);
            ugc.setReturnAdditionalPreviews(query, true);
            answered = false;
            ugc.sendQueryUGCRequest(query);
            await(30, "asking Steam about the item");
            if (found == null || result != SteamResult.OK) throw new IllegalStateException("Steam has no item " + id + " to show (" + result + ")");
            boolean mine = found.getOwnerID().equals(me);
            System.out.println("On Steam now: \"" + found.getTitle() + "\", last updated "
                    + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").format(new java.util.Date(found.getTimeUpdated() * 1000L))
                    + ", " + (mine ? "yours" : "NOT this Steam account's"));
            if (!mine) throw new IllegalStateException("item " + id + " belongs to another Steam account than the one signed in");
            System.out.println("Pictures on the page now, beside the preview: " + (there.isEmpty() ? "none" : there.toString()));
            if (description != null) {
                String there = found.getDescription() == null ? "" : found.getDescription().replace("\r\n", "\n").trim();
                String wanted = description.replace(ID, String.valueOf(id));
                System.out.println("Description on Steam now: " + (there.equals(wanted) ? "the same as the file"
                        : "not the same as the file (" + there.length() + " characters there): the file's replaces it"));
            }
        }
        if (check) {
            if (!screenshots.isEmpty()) {
                new Pictures();   // finds Steam's DLL and its two calls; changes nothing
                System.out.println("Pictures: Steam's library has the calls to add " + screenshots.size() + " and take the old ones off");
            }
            System.out.println("Checked: Steam answers" + (id == 0 ? "" : " and the item is yours") + ". Nothing was uploaded.");
            return 0;
        }

        if (id == 0) {
            answered = false;
            ugc.createItem(DELVER, SteamRemoteStorage.WorkshopFileType.Community);
            await(60, "making the new item");
            if (result != SteamResult.OK || made == 0) throw new IllegalStateException("Steam made no new item: " + result);
            id = made;
            // As the editor writes it, so that it and this both update the same item from now on.
            Files.write(info.toPath(), ("{workshopId:" + id + ",title:" + title + ",image:modPreview.png}").getBytes(StandardCharsets.UTF_8));
            System.out.println("New item: " + id + " (written to " + info + ")");
            if (visibility == null) visibility = SteamRemoteStorage.PublishedFileVisibility.FriendsOnly;
        }
        // The players' README names the item's folder in its launch line.
        if (readme.isFile()) {
            String text = read(readme);
            if (text.contains(ID)) Files.write(readme.toPath(), text.replace(ID, String.valueOf(id)).getBytes(StandardCharsets.UTF_8));
        }
        if (description != null) description = description.replace(ID, String.valueOf(id));
        notes = notes.replace(ID, String.valueOf(id));

        SteamUGCUpdateHandle update = ugc.startItemUpdate(DELVER, new SteamPublishedFileID(id));
        if (title != null && !ugc.setItemTitle(update, title)) throw new IllegalStateException("Steam did not take the title");
        if (description != null && !ugc.setItemDescription(update, description)) throw new IllegalStateException("Steam did not take the description");
        if (visibility != null && !ugc.setItemVisibility(update, visibility)) throw new IllegalStateException("Steam did not take the visibility");
        if (!ugc.setItemPreview(update, preview.getPath())) throw new IllegalStateException("Steam did not take the preview image");
        if (!ugc.setItemContent(update, folder.getPath())) throw new IllegalStateException("Steam did not take the folder");
        if (!screenshots.isEmpty()) {
            Pictures pictures = new Pictures();
            int taken = 0;
            for (int i = there.size() - 1; i >= 0; i--) {
                if (!there.get(i).startsWith("screenshot-")) continue;
                if (!pictures.remove(update.getNativeHandle(), i)) throw new IllegalStateException("Steam did not take picture " + there.get(i) + " off");
                taken++;
            }
            for (File picture : screenshots) {
                if (!pictures.add(update.getNativeHandle(), picture.getAbsolutePath())) throw new IllegalStateException("Steam did not take " + picture.getName());
            }
            System.out.println("Pictures: " + screenshots.size() + " added" + (taken > 0 ? ", " + taken + " from an earlier upload taken off" : ""));
        }
        submit(update, notes);
        if (result != SteamResult.OK) throw new IllegalStateException("the upload failed: " + result);
        System.out.println("Uploaded: https://steamcommunity.com/sharedfiles/filedetails/?id=" + id + (visibility != null ? " (" + name(visibility) + ")" : ""));
        if (agreement) {
            System.out.println("NOTE: Steam says the Workshop agreement is still to be accepted, and the item stays hidden until it is:"
                    + " https://steamcommunity.com/sharedfiles/workshoplegalagreement");
        }
        return 0;
    }

    /**
     * Adding and taking off the pictures an item's page shows beside its preview. The Steam library the game
     * ships (steamworks4j 1.6.0) has no call for it, but the steam_api64.dll it loads does, so the two calls
     * are made straight to that DLL, already loaded and started in this process (Java's own foreign function
     * interface, Java 22 or later). The interface name is the one the game's library itself asks for.
     */
    private static final class Pictures {
        private final java.lang.foreign.Arena arena = java.lang.foreign.Arena.global();
        private final java.lang.foreign.Linker linker = java.lang.foreign.Linker.nativeLinker();
        private final java.lang.foreign.SymbolLookup steam;
        private final java.lang.foreign.MemorySegment ugc;
        private final java.lang.invoke.MethodHandle add, remove;

        Pictures() throws Throwable {
            steam = library();
            java.lang.foreign.ValueLayout.OfInt INT = java.lang.foreign.ValueLayout.JAVA_INT;
            java.lang.foreign.AddressLayout PTR = java.lang.foreign.ValueLayout.ADDRESS;
            java.lang.foreign.MemorySegment client = (java.lang.foreign.MemorySegment) call("SteamClient", java.lang.foreign.FunctionDescriptor.of(PTR)).invoke();
            int user = (int) call("SteamAPI_GetHSteamUser", java.lang.foreign.FunctionDescriptor.of(INT)).invoke();
            int pipe = (int) call("SteamAPI_GetHSteamPipe", java.lang.foreign.FunctionDescriptor.of(INT)).invoke();
            if (client.address() == 0L || user == 0 || pipe == 0) throw new IllegalStateException("steam_api64.dll is not the one Steam was started through");
            ugc = (java.lang.foreign.MemorySegment) call("SteamAPI_ISteamClient_GetISteamUGC", java.lang.foreign.FunctionDescriptor.of(PTR, PTR, INT, INT, PTR))
                    .invoke(client, user, pipe, arena.allocateFrom("STEAMUGC_INTERFACE_VERSION009"));
            if (ugc.address() == 0L) throw new IllegalStateException("Steam has no STEAMUGC_INTERFACE_VERSION009");
            add = call("SteamAPI_ISteamUGC_AddItemPreviewFile", java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_BOOLEAN, PTR, java.lang.foreign.ValueLayout.JAVA_LONG, PTR, INT));
            remove = call("SteamAPI_ISteamUGC_RemoveItemPreview", java.lang.foreign.FunctionDescriptor.of(java.lang.foreign.ValueLayout.JAVA_BOOLEAN, PTR, java.lang.foreign.ValueLayout.JAVA_LONG, INT));
        }

        /** One more picture (k_EItemPreviewType_Image is 0). */
        boolean add(long update, String path) throws Throwable {
            return (boolean) add.invoke(ugc, update, arena.allocateFrom(path), 0);
        }

        boolean remove(long update, int index) throws Throwable {
            return (boolean) remove.invoke(ugc, update, index);
        }

        private java.lang.invoke.MethodHandle call(String name, java.lang.foreign.FunctionDescriptor shape) {
            return linker.downcallHandle(steam.find(name).orElseThrow(() -> new IllegalStateException("steam_api64.dll has no " + name)), shape);
        }

        /** The steam_api64.dll the game's library unpacked into this run's temporary folder and loaded: the same one, by its path. */
        private java.lang.foreign.SymbolLookup library() throws java.io.IOException {
            java.nio.file.Path newest = null;
            try (java.util.stream.Stream<java.nio.file.Path> all = Files.walk(new File(System.getProperty("java.io.tmpdir")).toPath())) {
                for (java.nio.file.Path one : (Iterable<java.nio.file.Path>) all::iterator) {
                    if (!one.getFileName().toString().equalsIgnoreCase("steam_api64.dll")) continue;
                    if (newest == null || Files.getLastModifiedTime(one).compareTo(Files.getLastModifiedTime(newest)) > 0) newest = one;
                }
            }
            if (newest == null) throw new IllegalStateException("no steam_api64.dll under " + System.getProperty("java.io.tmpdir"));
            return java.lang.foreign.SymbolLookup.libraryLookup(newest, arena);
        }
    }

    /** Sends an update off and waits for Steam to say how it went (in result), saying each stage as it comes. */
    private void submit(SteamUGCUpdateHandle update, String notes) throws InterruptedException {
        answered = false;
        SteamAPICall sent = ugc.submitItemUpdate(update, notes);
        if (sent == null || !sent.isValid()) throw new IllegalStateException("Steam did not start the upload");
        SteamUGC.ItemUpdateInfo progress = new SteamUGC.ItemUpdateInfo();
        String last = "";
        long until = System.currentTimeMillis() + 20 * 60 * 1000L;
        while (!answered) {
            if (System.currentTimeMillis() > until) throw new IllegalStateException("no answer from Steam after twenty minutes");
            SteamAPI.runCallbacks();
            SteamUGC.ItemUpdateStatus status = ugc.getItemUpdateProgress(update, progress);
            String now = String.valueOf(status);
            if (status != SteamUGC.ItemUpdateStatus.Invalid && !now.equals(last)) {
                System.out.println("  " + now + (progress.getBytesTotal() > 0 ? " (" + progress.getBytesTotal() / 1024 + " KB)" : ""));
                last = now;
            }
            Thread.sleep(100);
        }
    }

    /** Waits for Steam's answer to what was just asked. */
    private void await(int seconds, String what) throws InterruptedException {
        long until = System.currentTimeMillis() + seconds * 1000L;
        while (!answered) {
            if (System.currentTimeMillis() > until) throw new IllegalStateException("no answer from Steam, " + what);
            SteamAPI.runCallbacks();
            Thread.sleep(50);
        }
    }

    private static SteamRemoteStorage.PublishedFileVisibility visibility(String name) {
        if (name == null || name.isEmpty()) return null;
        String wanted = name.toLowerCase();
        if (wanted.equals("public")) return SteamRemoteStorage.PublishedFileVisibility.Public;
        if (wanted.equals("friends")) return SteamRemoteStorage.PublishedFileVisibility.FriendsOnly;
        if (wanted.equals("private") || wanted.equals("hidden")) return SteamRemoteStorage.PublishedFileVisibility.Private;
        throw new IllegalArgumentException("visibility is public, friends or private, not " + name);
    }

    private static String name(SteamRemoteStorage.PublishedFileVisibility visibility) {
        if (visibility == null) return "visibility unknown";
        switch (visibility) {
            case Public: return "public";
            case FriendsOnly: return "friends only";
            case Private: return "private";
            default: return String.valueOf(visibility);
        }
    }

    private static String read(File file) throws Exception {
        String all = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        // Without the mark some editors put before the first letter.
        return !all.isEmpty() && all.charAt(0) == 0xFEFF ? all.substring(1) : all;
    }

    /** A text file as it is sent: without the ";;" lines, trimmed, and short enough for Steam. */
    private static String text(String name, String what) throws Exception {
        File file = new File(name);
        if (!file.isFile()) throw new IllegalArgumentException("no such file for the " + what + ": " + file);
        StringBuilder kept = new StringBuilder();
        for (String line : read(file).replace("\r\n", "\n").split("\n", -1)) {
            if (line.trim().startsWith(";;")) continue;
            kept.append(line).append('\n');
        }
        String all = kept.toString().trim();
        // An id is longer than its placeholder by at most a few characters: kept a little under.
        if (bytes(all) + 16 >= LONGEST) {
            throw new IllegalArgumentException("the " + what + " is too long for Steam (" + bytes(all) + " bytes; under " + (LONGEST - 16) + " fit): " + file);
        }
        return all;
    }

    private static int bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8).length;
    }

    private static String start(String text) {
        String line = text.split("\n")[0];
        return line.length() > 60 ? line.substring(0, 60) + "..." : line;
    }

    /** How many bytes and how many files a folder holds. */
    private static long[] size(File folder) {
        long[] sum = new long[2];
        File[] all = folder.listFiles();
        for (int i = 0; all != null && i < all.length; i++) {
            if (all[i].isDirectory()) {
                long[] inner = size(all[i]);
                sum[0] += inner[0];
                sum[1] += inner[1];
            } else {
                sum[0] += all[i].length();
                sum[1]++;
            }
        }
        return sum;
    }

    @Override
    public void onUGCQueryCompleted(SteamUGCQuery query, int returned, int matching, boolean cached, SteamResult result) {
        this.result = result;
        found = null;
        if (result == SteamResult.OK && returned > 0) {
            SteamUGCDetails details = new SteamUGCDetails();
            if (ugc.getQueryUGCResult(query, 0, details) && details.getResult() == SteamResult.OK) found = details;
            there.clear();
            int pictures = ugc.getQueryUGCNumAdditionalPreviews(query, 0);
            for (int i = 0; i < pictures; i++) {
                SteamUGC.ItemAdditionalPreview one = new SteamUGC.ItemAdditionalPreview();
                there.add(ugc.getQueryUGCAdditionalPreview(query, 0, i, one) && one.getOriginalFileName() != null ? one.getOriginalFileName() : "");
            }
        }
        ugc.releaseQueryUserUGCRequest(query);
        answered = true;
    }

    @Override
    public void onCreateItem(SteamPublishedFileID id, boolean needsToAcceptWLA, SteamResult result) {
        this.result = result;
        made = id == null ? 0 : id.getNativeHandle();
        agreement |= needsToAcceptWLA;
        answered = true;
    }

    @Override
    public void onSubmitItemUpdate(boolean needsToAcceptWLA, SteamResult result) {
        this.result = result;
        agreement |= needsToAcceptWLA;
        answered = true;
    }

    @Override
    public void onSubscribeItem(SteamPublishedFileID id, SteamResult result) {
    }

    @Override
    public void onUnsubscribeItem(SteamPublishedFileID id, SteamResult result) {
    }

    @Override
    public void onRequestUGCDetails(SteamUGCDetails details, SteamResult result) {
    }

    @Override
    public void onDownloadItemResult(int app, SteamPublishedFileID id, SteamResult result) {
    }

    @Override
    public void onUserFavoriteItemsListChanged(SteamPublishedFileID id, boolean added, SteamResult result) {
    }

    @Override
    public void onSetUserItemVote(SteamPublishedFileID id, boolean up, SteamResult result) {
    }

    @Override
    public void onGetUserItemVote(SteamPublishedFileID id, boolean up, boolean down, boolean skipped, SteamResult result) {
    }

    @Override
    public void onStartPlaytimeTracking(SteamResult result) {
    }

    @Override
    public void onStopPlaytimeTracking(SteamResult result) {
    }

    @Override
    public void onStopPlaytimeTrackingForAllItems(SteamResult result) {
    }

    @Override
    public void onValidateAuthTicket(SteamID id, SteamAuth.AuthSessionResponse response, SteamID owner) {
    }

    @Override
    public void onMicroTxnAuthorization(int app, long order, boolean authorized) {
    }
}
