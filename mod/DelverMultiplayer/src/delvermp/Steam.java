package delvermp;

import com.codedisaster.steamworks.SteamAPI;
import com.codedisaster.steamworks.SteamAuth;
import com.codedisaster.steamworks.SteamFriends;
import com.codedisaster.steamworks.SteamFriendsCallback;
import com.codedisaster.steamworks.SteamID;
import com.codedisaster.steamworks.SteamMatchmaking;
import com.codedisaster.steamworks.SteamMatchmakingCallback;
import com.codedisaster.steamworks.SteamNetworking;
import com.codedisaster.steamworks.SteamNetworkingCallback;
import com.codedisaster.steamworks.SteamResult;
import com.codedisaster.steamworks.SteamUser;
import com.codedisaster.steamworks.SteamUserCallback;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Steam lobbies, friends and the P2P carrier: every use of Steam in the mod is here or in SteamCarrier, and all of
 * it on the game's thread. The game starts Steam itself (when it was started from Steam, or a steam_appid.txt is
 * beside it) and runs Steam's callbacks every frame; this class waits until Steam is up, then makes its own
 * interfaces. Without Steam the mod works as before, by socket.
 *
 * Hosting: while a co-op run is hosted, it has a lobby: public (a search finds it), with room for more members
 * than the party (LOBBY_ROOM, twice Session.MAX_PLAYERS and at least eight), so that someone who enters it and
 * never plays cannot keep a friend out: who plays is the mod's to say (Session), not the lobby's. Its data says
 * it is this mod's ("mod" = "delvermp"), the protocol, the host's Steam name and SteamID, and whether the party
 * is full ("full", from 0.3.5; for an older host the member count says it). It is marked full and not joinable
 * while the party (the waiting room's, or the run's) is at its size, joinable again as soon as someone leaves,
 * and left when the session ends (Main.leave), which the host's game leaving the run and the game closing both
 * come to.
 *
 * Joining: F10 with no address named searches worldwide for this mod's lobbies, keeps those whose host (by the
 * lobby's data) is this player's Steam friend, and joins one; once in, the lobby's real owner must be that friend,
 * or it is left. Then a PacketLink goes to the owner and Session's HELLO goes over it. Accepting a friend's invite,
 * or "Join Game" on a friend in Steam while the game runs, joins that lobby the same way.
 *
 * Public lobbies (from 0.3.5): the host chooses, in its waiting room, whether its lobby is for friends only (as
 * before) or public ("open" = "1" in its data, and its stage: "room" or "run"). The menu's public list shows open
 * lobbies, the host named by the lobby's data. Joining one whose host is not a friend is allowed only from that
 * list and only while the lobby says it is open; an invite comes from a friend anyway.
 *
 * Who may connect: a host accepts a P2P session from each member of its lobby who is its Steam friend, or, when
 * its lobby is public, any member of it, while the party has room for them (Session.hasRoomFor: a player already
 * in the room or the run always has); a joiner talks only to its lobby's owner. Packets from anyone else are read
 * and dropped (Packets). Several joiners each have their own session with the host; they never talk to each
 * other.
 *
 * The mod check (from 0.5.0): the lobby's "mods" is a signature of the host's mods that change the game
 * (Mods.signature, "none" for none) and "modlist" the list itself in Mods' text form (left empty when longer than
 * Mods.LOBBY_LONGEST), set when the lobby is made and again when the host switches a mod. The friends and public
 * lists compare the signature with this game's, and the Mods page reads the list (through Mods.parse) to show
 * what to get, before anyone connects. A Workshop item is subscribed to (subscribe) or its page opened
 * (openWorkshopPage) only on the player's own click, and never from a test game.
 *
 * A test game never writes this player's Steam name into a lobby: it writes "Ava" (or hostname=NAME), as the
 * Workshop pictures do.
 */
final class Steam {
    private static final String MOD_KEY = "mod", MOD = "delvermp", PROTOCOL_KEY = "protocol", HOST_KEY = "host", OWNER_KEY = "owner",
            SINCE_KEY = "since", FULL_KEY = "full", OPEN_KEY = "open", STAGE_KEY = "stage", MODS_KEY = "mods", MODLIST_KEY = "modlist";
    /** Members a hosted lobby has room for: more than the party, so a stranger sitting in it keeps no one out. */
    private static final int LOBBY_ROOM = Math.max(8, 2 * Session.MAX_PLAYERS);
    /** A member who left the lobby counts as gone this long after, so their last packets are read first. */
    private static final long LEFT_GRACE = 3000;
    private static final long SEARCH_TIMEOUT = 20000, ENTER_TIMEOUT = 20000, REQUEST_PATIENCE = 15000, CREATE_TIMEOUT = 20000;

    /** Set once Steam is up, for Identity (read from any thread). */
    private static volatile String identityId, identityName;

    private final Main main;
    private boolean ready, failed;
    private SteamUser user;
    private SteamFriends friends;
    private SteamMatchmaking matchmaking;
    private SteamNetworking networking;
    private SteamCarrier carrier;
    private long me;
    /** Callbacks, kept for this class's frame. */
    private final ConcurrentLinkedQueue<Runnable> events = new ConcurrentLinkedQueue<Runnable>();

    // Hosting
    private enum HostState { NONE, CREATING, READY }

    private HostState hostState = HostState.NONE;
    private long hostClock;
    private SteamID hosted;
    private boolean partyFull;
    /** Whether the hosted lobby is public; the player's setting, read when hosting begins. */
    private boolean openLobby;
    /** "room" or "run": what the host is doing, for the public list. */
    private String stage = "run";
    /** P2P sessions asked for by someone not (yet) let in, and since when: they may enter the lobby a moment later. */
    private final Map<Long, Long> requests = new HashMap<Long, Long>();

    // Joining
    private enum JoinState { NONE, SEARCHING, ENTERING, IN }

    private JoinState joinState = JoinState.NONE;
    private long joinClock;
    private SteamID entering, joined;
    private long expectedOwner, joinedOwner;
    /** The host last tried; with several friends hosting, a second F10 after a failure tries another first. */
    private long lastTried;
    private long launchLobby;

    // Looking, for the menu's list of friends who are hosting: nothing is joined
    /** A Steam friend's co-op run, as the menu lists it. */
    static final class Hosting {
        long lobby, owner;
        String name;
        boolean sameVersion, full;
        /** Public lists only: whether the host is a friend, and whether it is still in its waiting room. */
        boolean friend, waiting;
        /** The host's mods: whether its lobby says they are this game's (true when it says nothing), and its list's text. */
        boolean modsMatch = true;
        String modList = "";
    }

    private boolean looking;
    private long lookClock;
    private int looks;
    private List<Hosting> hosting = new ArrayList<Hosting>();
    private List<Hosting> open = new ArrayList<Hosting>();
    /** Joining from the public list: the lobby may be a stranger's, if it says it is open. */
    private boolean joiningOpen;

    // Tests
    private long probeClock;
    private int probes;
    private boolean probedLobbies;

    Steam(Main main) {
        this.main = main;
    }

    // Starting

    /** Whether Steam is up and this class has its interfaces. */
    boolean ready() {
        return ready;
    }

    /** This player as an Identity id, once Steam is up; else null. */
    static String identity() {
        return identityId;
    }

    static String identityName() {
        return identityName;
    }

    static String identityOf(long steamId) {
        return "steam-" + steamId;
    }

    SteamCarrier carrier() {
        return carrier;
    }

    /** Every frame, at its start. */
    void frame() {
        if (!ready && !failed) start();
        if (!ready) return;
        for (Runnable event; (event = events.poll()) != null;) {
            try {
                event.run();
            } catch (Throwable problem) {
                Main.log("a Steam event failed: " + problem);
                problem.printStackTrace();
            }
        }
        long now = PacketLink.now();
        if (hostState == HostState.CREATING && now - hostClock > CREATE_TIMEOUT) {
            hostState = HostState.NONE;
            main.tell("Steam did not make a lobby: friends can't find this run on Steam (F9 tries again)");
        }
        if (joinState == JoinState.SEARCHING && now - joinClock > SEARCH_TIMEOUT) failJoin("Steam did not answer the search for friends' runs");
        if (joinState == JoinState.ENTERING && now - joinClock > ENTER_TIMEOUT) {
            leaveLobby(entering);
            entering = null;
            failJoin("Steam did not let this game into the host's lobby");
        }
        retryRequests(now);
        if (launchLobby != 0L && main.session.state() == Session.State.IDLE && Session.canAct()) {
            long lobby = launchLobby;
            launchLobby = 0L;
            Main.log("the game was started to join Steam lobby " + lobby + " (+connect_lobby)");
            main.session.steamJoinRequested(lobby, 0L);
        }
        if (Dev.has("p2pself")) probeSelf(now);
        if (Dev.has("steamprobe") && !probedLobbies) {
            probedLobbies = true;
            Main.log("steam probe: searching for this mod's lobbies, worldwide");
            requestList();
        }
    }

    private void start() {
        try {
            if (!SteamAPI.isSteamRunning()) return;
        } catch (Throwable notThere) {
            failed = true;
            return;
        }
        try {
            user = new SteamUser(new SteamUserCallback() {
                @Override
                public void onValidateAuthTicket(SteamID steamID, SteamAuth.AuthSessionResponse authSessionResponse, SteamID ownerSteamID) {
                }

                @Override
                public void onMicroTxnAuthorization(int appID, long orderID, boolean authorized) {
                }
            });
            friends = new SteamFriends(friendsCallback);
            matchmaking = new SteamMatchmaking(matchmakingCallback);
            networking = new SteamNetworking(networkingCallback, SteamNetworking.API.Client);
            networking.allowP2PPacketRelay(true);
            carrier = new SteamCarrier(this, networking);
            me = user.getSteamID().getNativeHandle();
            String name = Identity.cleanName(friends.getPersonaName());
            identityName = name.isEmpty() ? "Steam player" : name;
            identityId = identityOf(me);
            ready = true;
            int count = friends.getFriendCount(SteamFriends.FriendFlags.Immediate);
            Main.log("Steam is up: this player is \"" + friends.getPersonaName() + "\" (SteamID " + me + "), with " + count + " Steam friend(s); lobbies and P2P are on");
            if (Dev.on()) logFriends();
            launchLobby = launchLobby();
        } catch (Throwable problem) {
            failed = true;
            Main.log("Steam is running but the mod could not use it (" + problem + "); joining and hosting by socket only");
            problem.printStackTrace();
        }
    }

    /** Test runs: what the friends list reads as, without names (counts by state). */
    private void logFriends() {
        int count = friends.getFriendCount(SteamFriends.FriendFlags.Immediate);
        Map<String, Integer> states = new HashMap<String, Integer>();
        int named = 0;
        for (int i = 0; i < count; i++) {
            SteamID friend = friends.getFriendByIndex(i, SteamFriends.FriendFlags.Immediate);
            SteamFriends.PersonaState state = friends.getFriendPersonaState(friend);
            String key = String.valueOf(state);
            states.put(key, states.containsKey(key) ? states.get(key) + 1 : 1);
            if (friends.getFriendPersonaName(friend) != null && !friends.getFriendPersonaName(friend).isEmpty()) named++;
            if (friends.getFriendRelationship(friend) != SteamFriends.FriendRelationship.Friend) Main.log("steam: friend " + i + " has relationship " + friends.getFriendRelationship(friend));
        }
        Main.log("steam: friends list read: " + count + " friend(s), " + named + " with a name, by state " + states);
    }

    /** "+connect_lobby ID" on the command line: Steam starts a game that way to join a friend's lobby. */
    private static long launchLobby() {
        try {
            String command = System.getProperty("sun.java.command", "");
            String[] words = command.split("\\s+");
            for (int i = 0; i + 1 < words.length; i++) {
                if (words[i].equalsIgnoreCase("+connect_lobby")) return Long.parseLong(words[i + 1].trim());
            }
        } catch (Throwable notThere) {
            // nothing asked
        }
        return 0L;
    }

    // Names and friends

    String nameOf(long steamId) {
        if (!ready || steamId == 0L) return "someone";
        if (steamId == me) return friends.getPersonaName();
        String name = friends.getFriendPersonaName(SteamID.createFromNativeHandle(steamId));
        return name == null || name.isEmpty() ? "someone" : name;
    }

    boolean isFriend(long steamId) {
        if (!ready || steamId == 0L) return false;
        // Two test games on one Steam account: this player counts as their own friend, in tests only.
        if (steamId == me) return Dev.has("steamself");
        return friends.getFriendRelationship(SteamID.createFromNativeHandle(steamId)) == SteamFriends.FriendRelationship.Friend;
    }

    private boolean inLobby(SteamID lobby, long steamId) {
        if (lobby == null) return false;
        int count = matchmaking.getNumLobbyMembers(lobby);
        for (int i = 0; i < count; i++) {
            SteamID member = matchmaking.getLobbyMemberByIndex(lobby, i);
            if (member != null && member.getNativeHandle() == steamId) return true;
        }
        return false;
    }

    /**
     * Whether this SteamID may have a P2P connection with this game: for a host, a member of its lobby who is its
     * Steam friend (or any member, when the lobby is public), while the party has room for them; for a joiner,
     * the owner of the lobby it is in. Nobody else.
     */
    boolean mayConnect(long steamId, boolean opening) {
        if (steamId == 0L) return false;
        if (joinState == JoinState.IN && steamId == joinedOwner) return true;
        if (opening && hostState == HostState.READY && main.packetsAccepting()) {
            return inLobby(hosted, steamId) && (isFriend(steamId) || openLobby) && main.session.hasRoomFor(identityOf(steamId));
        }
        return false;
    }

    // The host's choice: public or friends only

    /** Public (anyone on Steam may find this run and join) or for friends only; said in the lobby's data at once. */
    void setOpen(boolean on) {
        openLobby = on;
        if (hostState == HostState.READY) {
            matchmaking.setLobbyData(hosted, OPEN_KEY, on ? "1" : "0");
            Main.log("Steam lobby is now " + (on ? "public: anyone on Steam can find it and join" : "for friends only"));
        }
    }

    boolean isOpen() {
        return openLobby;
    }

    /** What the host is doing, for the public list: "room" (its waiting room) or "run". */
    void setStage(String now) {
        stage = now;
        if (hostState == HostState.READY) matchmaking.setLobbyData(hosted, STAGE_KEY, now);
    }

    /** The name written into the lobby: this player's Steam name, or in a test game an invented one. */
    private static String lobbyName() {
        if (Dev.on()) {
            String asked = Dev.value("hostname");
            return asked == null || asked.isEmpty() ? "Ava" : Identity.cleanName(asked);
        }
        return identityName;
    }

    // Hosting

    /** Makes a lobby for the run being hosted. */
    void host() {
        if (!ready) return;
        leaveHosted();
        hostState = HostState.CREATING;
        hostClock = PacketLink.now();
        partyFull = false;
        openLobby = Settings.on(Settings.PUBLIC, false);
        SteamMatchmaking.LobbyType type = lobbyType();
        matchmaking.createLobby(type, LOBBY_ROOM);
        Main.log("asked Steam for a lobby (type " + type + ", room for " + LOBBY_ROOM + ")");
    }

    private static SteamMatchmaking.LobbyType lobbyType() {
        String asked = Dev.value("lobby");
        if (asked == null) return Dev.on() ? SteamMatchmaking.LobbyType.Private : SteamMatchmaking.LobbyType.Public;
        if (asked.equalsIgnoreCase("invisible")) return SteamMatchmaking.LobbyType.Invisible;
        if (asked.equalsIgnoreCase("public")) return SteamMatchmaking.LobbyType.Public;
        if (asked.equalsIgnoreCase("friends")) return SteamMatchmaking.LobbyType.FriendsOnly;
        return SteamMatchmaking.LobbyType.Private;
    }

    private void created(SteamResult result, SteamID lobby) {
        if (hostState != HostState.CREATING) {
            Main.log("a Steam lobby came after hosting stopped; leaving it");
            leaveLobby(lobby);
            return;
        }
        if (result != SteamResult.OK || lobby == null || !lobby.isValid()) {
            hostState = HostState.NONE;
            main.tell("Steam could not make a lobby (" + result + "): friends can't find this run on Steam (F9 tries again)");
            return;
        }
        hosted = lobby;
        hostState = HostState.READY;
        boolean data = matchmaking.setLobbyData(lobby, MOD_KEY, MOD)
                & matchmaking.setLobbyData(lobby, PROTOCOL_KEY, String.valueOf(Session.protocol()))
                & matchmaking.setLobbyData(lobby, HOST_KEY, lobbyName())
                & matchmaking.setLobbyData(lobby, OWNER_KEY, String.valueOf(me))
                & matchmaking.setLobbyData(lobby, SINCE_KEY, String.valueOf(System.currentTimeMillis() / 1000L))
                & matchmaking.setLobbyData(lobby, FULL_KEY, partyFull ? "1" : "0")
                & matchmaking.setLobbyData(lobby, OPEN_KEY, openLobby ? "1" : "0")
                & matchmaking.setLobbyData(lobby, STAGE_KEY, stage)
                & setMods(lobby);
        matchmaking.setLobbyJoinable(lobby, !partyFull);
        Main.log("Steam lobby " + lobby.getNativeHandle() + " made" + (data ? "" : " (some of its data was NOT set)") + ": mod=" + matchmaking.getLobbyData(lobby, MOD_KEY)
                + " protocol=" + matchmaking.getLobbyData(lobby, PROTOCOL_KEY) + " host=" + matchmaking.getLobbyData(lobby, HOST_KEY) + " owner="
                + matchmaking.getLobbyData(lobby, OWNER_KEY) + " mods=" + matchmaking.getLobbyData(lobby, MODS_KEY) + "; owner by Steam " + idOf(matchmaking.getLobbyOwner(lobby)) + ", members "
                + matchmaking.getNumLobbyMembers(lobby));
        main.tell(openLobby ? "Steam lobby ready and public: anyone can find it under Find a public game"
                : "Steam lobby ready: a Steam friend can join with F10, or invite one from Steam (Shift+Tab)");
    }

    /** The lobby's word on the host's mods (see the class comment). */
    private boolean setMods(SteamID lobby) {
        java.util.List<Mods.Entry> mods = Mods.counted();
        String list = Mods.text(mods);
        return matchmaking.setLobbyData(lobby, MODS_KEY, Mods.signature(mods))
                & matchmaking.setLobbyData(lobby, MODLIST_KEY, list.getBytes(Characters.UTF8).length <= Mods.LOBBY_LONGEST ? list : "");
    }

    /** The host switched a mod (in its room, with nobody in it): the lobby says so. */
    void modsChanged() {
        if (hostState != HostState.READY || hosted == null) return;
        boolean set = setMods(hosted);
        Main.log("Steam lobby: its mods are now " + matchmaking.getLobbyData(hosted, MODS_KEY) + (set ? "" : " (NOT all set)"));
    }

    private com.codedisaster.steamworks.SteamUGC workshop;

    /**
     * Subscribes this player to a Workshop item (Steam then downloads it; Delver finds it when started again).
     * Only ever on the player's own click; a test game never subscribes to anything.
     */
    boolean subscribe(long item) {
        if (Dev.on()) {
            Main.log("test game: subscribing to Workshop item " + item + " was asked for and NOT done (test games never subscribe)");
            return false;
        }
        if (!ready || item <= 0L) return false;
        if (workshop == null) workshop = new com.codedisaster.steamworks.SteamUGC(new WorkshopCallbacks());
        workshop.subscribeItem(new com.codedisaster.steamworks.SteamPublishedFileID(item));
        Main.log("asked Steam to subscribe to Workshop item " + item);
        return true;
    }

    static String workshopPage(long item) {
        return "https://" + workshopShown(item);
    }

    /** A Workshop item's page as the Mods page shows it, to type by hand. */
    static String workshopShown(long item) {
        return "steamcommunity.com/sharedfiles/filedetails/?id=" + item;
    }

    /** Opens a Workshop item's page: in Steam's overlay, or without Steam in the browser. Never from a test game. */
    boolean openWorkshopPage(long item) {
        if (Dev.on()) {
            Main.log("test game: opening the page of Workshop item " + item + " was asked for and NOT done");
            return false;
        }
        if (item <= 0L) return false;
        if (ready) {
            friends.activateGameOverlayToWebPage(workshopPage(item));
        } else if (com.badlogic.gdx.Gdx.net != null) {
            com.badlogic.gdx.Gdx.net.openURI(workshopPage(item));
        } else {
            return false;
        }
        Main.log("opened the page of Workshop item " + item);
        return true;
    }

    /** Steam's word on a subscription (on its callback thread): logged on the game's thread. */
    private final class WorkshopCallbacks implements com.codedisaster.steamworks.SteamUGCCallback {
        @Override
        public void onSubscribeItem(final com.codedisaster.steamworks.SteamPublishedFileID item, final SteamResult result) {
            events.add(new Runnable() {
                @Override
                public void run() {
                    Main.log("Steam: subscribing to Workshop item " + item.getNativeHandle() + ": " + result);
                    main.tell(result == SteamResult.OK ? "Subscribed: Steam downloads it. Close Delver and start it again from Steam" : "Steam could not subscribe (" + result + ")");
                }
            });
        }

        @Override
        public void onUGCQueryCompleted(com.codedisaster.steamworks.SteamUGCQuery query, int numResultsReturned, int totalMatchingResults, boolean isCachedData,
                SteamResult result) {
        }

        @Override
        public void onUnsubscribeItem(com.codedisaster.steamworks.SteamPublishedFileID publishedFileID, SteamResult result) {
        }

        @Override
        public void onRequestUGCDetails(com.codedisaster.steamworks.SteamUGCDetails details, SteamResult result) {
        }

        @Override
        public void onCreateItem(com.codedisaster.steamworks.SteamPublishedFileID publishedFileID, boolean needsToAcceptWLA, SteamResult result) {
        }

        @Override
        public void onSubmitItemUpdate(boolean needsToAcceptWLA, SteamResult result) {
        }

        @Override
        public void onDownloadItemResult(int appID, com.codedisaster.steamworks.SteamPublishedFileID publishedFileID, SteamResult result) {
        }

        @Override
        public void onUserFavoriteItemsListChanged(com.codedisaster.steamworks.SteamPublishedFileID publishedFileID, boolean wasAddRequest, SteamResult result) {
        }

        @Override
        public void onSetUserItemVote(com.codedisaster.steamworks.SteamPublishedFileID publishedFileID, boolean voteUp, SteamResult result) {
        }

        @Override
        public void onGetUserItemVote(com.codedisaster.steamworks.SteamPublishedFileID publishedFileID, boolean votedUp, boolean votedDown, boolean voteSkipped,
                SteamResult result) {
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
    }

    /** A Steam friend who is online now, for the waiting room's invite list. */
    static final class Friend {
        final long id;
        final String name;

        Friend(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    /** This player's Steam friends who are online now, by name; empty without Steam. */
    List<Friend> onlineFriends() {
        List<Friend> online = new ArrayList<Friend>();
        if (!ready) return online;
        int count = friends.getFriendCount(SteamFriends.FriendFlags.Immediate);
        for (int i = 0; i < count; i++) {
            SteamID friend = friends.getFriendByIndex(i, SteamFriends.FriendFlags.Immediate);
            if (friend == null || !friend.isValid()) continue;
            if (friends.getFriendPersonaState(friend) == SteamFriends.PersonaState.Offline) continue;
            String name = friends.getFriendPersonaName(friend);
            online.add(new Friend(friend.getNativeHandle(), name == null ? "" : name));
        }
        java.util.Collections.sort(online, new java.util.Comparator<Friend>() {
            @Override
            public int compare(Friend a, Friend b) {
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return online;
    }

    /** Whether the hosted lobby is up, so a friend can be invited to it. */
    boolean canInvite() {
        return ready && hostState == HostState.READY && hosted != null;
    }

    /**
     * Sends a Steam friend an invite to the hosted lobby, which Steam shows them as a message with a button
     * to join. Only ever on the player's own click; a test game never sends one (Dev).
     */
    boolean invite(long friend) {
        if (!canInvite()) return false;
        if (Dev.on()) {
            Main.log("test game: an invite was asked for and NOT sent (test games never invite anyone)");
            return false;
        }
        boolean sent = matchmaking.inviteUserToLobby(hosted, SteamID.createFromNativeHandle(friend));
        Main.log("invited a Steam friend to the lobby: " + (sent ? "sent" : "Steam said no"));
        return sent;
    }

    /**
     * The party is at its size (the waiting room's or the run's: as many players as the host chose, Session.partySize) or not: the lobby is marked
     * full and not joinable while it is, and joinable again once someone has left.
     */
    void partyFull(boolean full) {
        if (partyFull == full) return;
        partyFull = full;
        if (hostState == HostState.READY) {
            matchmaking.setLobbyJoinable(hosted, !full);
            matchmaking.setLobbyData(hosted, FULL_KEY, full ? "1" : "0");
            Main.log("Steam lobby marked " + (full ? "not joinable (the party is full)" : "joinable again"));
        }
    }

    private void leaveHosted() {
        if (hosted != null) {
            leaveLobby(hosted);
            Main.log("left the Steam lobby " + hosted.getNativeHandle() + " this game hosted");
        }
        hosted = null;
        hostState = HostState.NONE;
        requests.clear();
    }

    boolean hostingLobby() {
        return hostState == HostState.READY;
    }

    /** A P2P session asked for: let in now, later (once in the lobby), or never. */
    private void sessionRequested(long steamId) {
        if (mayConnect(steamId, true)) {
            accept(steamId);
            return;
        }
        if (hostState == HostState.READY && (isFriend(steamId) || openLobby)) {
            // Perhaps not in the lobby yet: Steam may tell of the session before the lobby tells of the member. Or
            // the party is full for now: someone may leave in the meantime.
            requests.put(steamId, PacketLink.now());
            boolean room = main.session.hasRoomFor(identityOf(steamId));
            Main.log("a P2P session was asked for by " + nameOf(steamId) + " (" + steamId + "), " + (room ? "not yet in the lobby" : "but the party is full")
                    + "; waiting");
            return;
        }
        Main.log("ignored a P2P session asked for by " + steamId + (hostState != HostState.READY ? " (this game is not hosting a lobby)"
                : isFriend(steamId) ? "" : " (not a Steam friend of this player)"));
    }

    private void retryRequests(long now) {
        for (Iterator<Map.Entry<Long, Long>> it = requests.entrySet().iterator(); it.hasNext();) {
            Map.Entry<Long, Long> request = it.next();
            if (mayConnect(request.getKey(), true)) {
                it.remove();
                accept(request.getKey());
            } else if (now - request.getValue() > REQUEST_PATIENCE) {
                it.remove();
                Main.log("gave up on the P2P session asked for by " + request.getKey() + ": never in the lobby with room in the party");
            }
        }
    }

    private void accept(long steamId) {
        boolean done = networking.acceptP2PSessionWithUser(SteamID.createFromNativeHandle(steamId));
        Main.log("accepted the P2P session asked for by " + nameOf(steamId) + " (" + steamId + "), a lobby member and "
                + (isFriend(steamId) ? "a friend" : "not a friend (the lobby is public)") + (done ? "" : " (Steam said no)"));
    }

    void forgetRequests() {
        requests.clear();
    }

    // Joining

    /** F10 with no address: looks for a friend's run. */
    void search() {
        if (!ready) return;
        leaveJoined();
        joinState = JoinState.SEARCHING;
        joinClock = PacketLink.now();
        requestList();
        main.tell("Looking on Steam for a friend's co-op run...");
    }

    /** Asks Steam which friends are hosting a co-op run, for the menu to list. Joins nothing. */
    void look() {
        if (!ready) return;
        if (looking && PacketLink.now() - lookClock < 10000L) return;
        looking = true;
        lookClock = PacketLink.now();
        requestList();
    }

    /** How many looks have been answered: the menu draws its list again when this changes. */
    int looks() {
        if (looking && PacketLink.now() - lookClock >= 10000L) {
            looking = false;
            hosting = new ArrayList<Hosting>();
            looks++;
            Main.log("Steam did not answer the look for friends' runs");
        }
        return looks;
    }

    /** The friends found hosting at the last look, the newest run first. */
    List<Hosting> friendsHosting() {
        return hosting;
    }

    /** The public runs found at the last look (friends' among them), those that can be joined first. */
    List<Hosting> publicHosting() {
        return open;
    }

    private void requestList() {
        matchmaking.addRequestLobbyListStringFilter(MOD_KEY, MOD, SteamMatchmaking.LobbyComparison.Equal);
        matchmaking.addRequestLobbyListDistanceFilter(SteamMatchmaking.LobbyDistanceFilter.Worldwide);
        matchmaking.addRequestLobbyListResultCountFilter(50);
        matchmaking.requestLobbyList();
    }

    private static final class Found {
        SteamID lobby;
        long owner, since;
        String name, hostSaid, mods, modList;
        int protocol, members;
        boolean full, open, waiting;
    }

    private void listed(int count) {
        List<Found> all = new ArrayList<Found>();
        for (int i = 0; i < count; i++) {
            SteamID lobby = matchmaking.getLobbyByIndex(i);
            if (lobby == null || !lobby.isValid()) continue;
            Found found = new Found();
            found.lobby = lobby;
            found.owner = parseLong(matchmaking.getLobbyData(lobby, OWNER_KEY));
            found.since = parseLong(matchmaking.getLobbyData(lobby, SINCE_KEY));
            found.protocol = (int) parseLong(matchmaking.getLobbyData(lobby, PROTOCOL_KEY));
            found.members = matchmaking.getNumLobbyMembers(lobby);
            String fullSaid = matchmaking.getLobbyData(lobby, FULL_KEY);
            // An older host's lobby had room for two: there the member count says it.
            found.full = fullSaid == null || fullSaid.isEmpty() ? found.members >= 2 : "1".equals(fullSaid);
            found.name = Identity.cleanName(nameOf(found.owner));
            found.hostSaid = Identity.cleanName(matchmaking.getLobbyData(lobby, HOST_KEY));
            found.open = "1".equals(matchmaking.getLobbyData(lobby, OPEN_KEY));
            found.waiting = "room".equals(matchmaking.getLobbyData(lobby, STAGE_KEY));
            found.mods = matchmaking.getLobbyData(lobby, MODS_KEY);
            found.modList = matchmaking.getLobbyData(lobby, MODLIST_KEY);
            all.add(found);
        }
        if (Dev.has("steamprobe")) {
            for (Found found : all) {
                Main.log("steam probe: lobby " + found.lobby.getNativeHandle() + " owner " + found.owner + (found.owner == me ? " (this player)" : "")
                        + ", protocol " + found.protocol + ", members " + found.members + ", since " + found.since + ", host name "
                        + matchmaking.getLobbyData(found.lobby, HOST_KEY));
            }
            Main.log("steam probe: " + count + " lobby(ies) listed");
        }
        if (looking) {
            looking = false;
            String mine = Mods.signature(Mods.counted());
            List<Found> theirs = new ArrayList<Found>();
            for (Found found : all) {
                if (isFriend(found.owner)) theirs.add(found);
            }
            java.util.Collections.sort(theirs, new java.util.Comparator<Found>() {
                @Override
                public int compare(Found a, Found b) {
                    return Long.compare(b.since, a.since);
                }
            });
            List<Hosting> now = new ArrayList<Hosting>();
            for (Found found : theirs) {
                Hosting one = new Hosting();
                one.lobby = found.lobby.getNativeHandle();
                one.owner = found.owner;
                one.name = found.name;
                one.sameVersion = found.protocol == Session.protocol();
                one.full = found.full;
                modsOf(one, found, mine);
                now.add(one);
            }
            hosting = now;
            List<Hosting> anyone = new ArrayList<Hosting>();
            for (Found found : all) {
                if (!found.open || (found.owner == me && !Dev.has("steamself")) || found.owner == 0L) continue;
                Hosting one = new Hosting();
                one.lobby = found.lobby.getNativeHandle();
                one.owner = found.owner;
                one.friend = isFriend(found.owner);
                // A stranger's name is only what their lobby says; a friend's is Steam's.
                one.name = one.friend && !found.name.isEmpty() ? found.name : found.hostSaid.isEmpty() ? "A player" : found.hostSaid;
                one.sameVersion = found.protocol == Session.protocol();
                one.full = found.full;
                one.waiting = found.waiting;
                modsOf(one, found, mine);
                anyone.add(one);
            }
            java.util.Collections.sort(anyone, new java.util.Comparator<Hosting>() {
                @Override
                public int compare(Hosting a, Hosting b) {
                    // Those that can be joined first, then those in their waiting room.
                    int ra = (a.sameVersion && !a.full ? 0 : 2) + (a.waiting ? 0 : 1), rb = (b.sameVersion && !b.full ? 0 : 2) + (b.waiting ? 0 : 1);
                    return ra - rb;
                }
            });
            open = anyone;
            looks++;
            Main.log("Steam look: " + count + " of this mod's lobbies listed, " + now.size() + " hosted by a friend, " + anyone.size() + " public");
        }
        if (joinState != JoinState.SEARCHING) return;
        List<Found> friendly = new ArrayList<Found>();
        for (Found found : all) {
            if (isFriend(found.owner)) friendly.add(found);
        }
        Main.log("Steam lobby search: " + count + " of this mod's lobbies listed, " + friendly.size() + " hosted by a friend");
        if (friendly.isEmpty()) {
            failJoin("No Steam friend of yours is hosting a co-op run" + (count > 0 ? " (" + count + " other run(s) found, not friends')" : ""));
            return;
        }
        List<Found> good = new ArrayList<Found>();
        for (Found found : friendly) {
            if (found.protocol == Session.protocol() && !found.full) good.add(found);
        }
        if (good.isEmpty()) {
            Found one = friendly.get(0);
            failJoin(one.protocol != Session.protocol() ? one.name + " is hosting with a different version of the multiplayer mod" : one.name + "'s party is full");
            return;
        }
        // The newest first; after a failed try, the host last tried goes last.
        java.util.Collections.sort(good, new java.util.Comparator<Found>() {
            @Override
            public int compare(Found a, Found b) {
                if ((a.owner == lastTried) != (b.owner == lastTried)) return a.owner == lastTried ? 1 : -1;
                return Long.compare(b.since, a.since);
            }
        });
        Found chosen = good.get(0);
        List<String> others = new ArrayList<String>();
        for (int i = 1; i < good.size(); i++) others.add(good.get(i).name);
        main.tell("Joining " + chosen.name + "'s run on Steam" + (others.isEmpty() ? "" : " (also hosting: " + join(others, 3) + "; F11 then F10 tries the next)"));
        enter(chosen.lobby, chosen.owner);
    }

    /** What a lobby says of its host's mods, against this game's signature (an older host's says nothing). */
    private static void modsOf(Hosting one, Found found, String mine) {
        String said = found.mods == null ? "" : found.mods.trim();
        one.modsMatch = said.isEmpty() || said.equals(mine);
        String list = found.modList == null ? "" : found.modList;
        one.modList = list.length() <= Mods.TEXT_LONGEST ? list : "";
    }

    /** Joins a lobby; once in, its owner must be a friend (and the one expected, when one is). */
    private void enter(SteamID lobby, long owner) {
        joinState = JoinState.ENTERING;
        joinClock = PacketLink.now();
        entering = lobby;
        expectedOwner = owner;
        lastTried = owner;
        matchmaking.joinLobby(lobby);
        Main.log("asked to enter Steam lobby " + lobby.getNativeHandle() + (owner != 0L ? " of " + nameOf(owner) + " (" + owner + ")" : ""));
    }

    /** An invite accepted, or "Join Game" in Steam, or +connect_lobby: that lobby, as F10 would join. */
    void joinLobby(long lobby, long friend) {
        if (!ready) return;
        leaveJoined();
        joiningOpen = false;
        main.tell("Joining " + (friend != 0L ? nameOf(friend) + "'s" : "a friend's") + " run on Steam...");
        enter(SteamID.createFromNativeHandle(lobby), 0L);
    }

    /** A run chosen from the public list: its host may be a stranger, if the lobby still says it is open. */
    void joinOpenLobby(long lobby, long owner, String name) {
        if (!ready) return;
        leaveJoined();
        joiningOpen = true;
        main.tell("Joining " + (name == null || name.isEmpty() ? "a public" : name + "'s") + " run on Steam...");
        enter(SteamID.createFromNativeHandle(lobby), owner);
    }

    private void entered(SteamID lobby, SteamMatchmaking.ChatRoomEnterResponse response) {
        if (joinState != JoinState.ENTERING || entering == null || !entering.equals(lobby)) {
            if (hosted == null || !hosted.equals(lobby)) Main.log("entered Steam lobby " + lobby.getNativeHandle() + " unasked (" + response + ")");
            return;
        }
        entering = null;
        if (response != SteamMatchmaking.ChatRoomEnterResponse.Success) {
            failJoin("Steam did not let this game into the lobby (" + response + ")");
            return;
        }
        long owner = idOf(matchmaking.getLobbyOwner(lobby));
        String why = null;
        if (!MOD.equals(matchmaking.getLobbyData(lobby, MOD_KEY))) why = "That Steam lobby is not a Delver Multiplayer run";
        else if (parseLong(matchmaking.getLobbyData(lobby, PROTOCOL_KEY)) != Session.protocol()) why = nameOf(owner) + " is hosting with a different version of the multiplayer mod";
        else if (owner == 0L || (!isFriend(owner) && !(joiningOpen && "1".equals(matchmaking.getLobbyData(lobby, OPEN_KEY)))))
            why = joiningOpen ? "That run is no longer public" : "That lobby's host is not your Steam friend: not joining";
        else if (expectedOwner != 0L && owner != expectedOwner) why = "That lobby is not " + nameOf(expectedOwner) + "'s any more";
        if (why != null) {
            Main.log("left Steam lobby " + lobby.getNativeHandle() + ", owner " + owner + ": " + why);
            leaveLobby(lobby);
            failJoin(why);
            return;
        }
        joined = lobby;
        joinedOwner = owner;
        joinState = JoinState.IN;
        Main.log("in Steam lobby " + lobby.getNativeHandle() + " of " + nameOf(owner) + " (" + owner + "), " + matchmaking.getNumLobbyMembers(lobby) + " member(s)");
        main.tell("In " + nameOf(owner) + "'s Steam lobby: connecting...");
        main.joinOverSteam(SteamCarrier.peer(owner));
    }

    private void failJoin(String why) {
        joinState = JoinState.NONE;
        main.session.connectFailed(why);
    }

    private void leaveJoined() {
        if (entering != null) leaveLobby(entering);
        if (joined != null) {
            leaveLobby(joined);
            Main.log("left the Steam lobby " + joined.getNativeHandle() + " this game had joined");
        }
        entering = null;
        joined = null;
        joinedOwner = 0L;
        joinState = JoinState.NONE;
    }

    /** The session is over: every lobby is left. */
    void leave() {
        if (!ready) return;
        leaveHosted();
        leaveJoined();
    }

    private void leaveLobby(SteamID lobby) {
        if (lobby != null && ready) matchmaking.leaveLobby(lobby);
    }

    private void memberChanged(SteamID lobby, SteamID changed, SteamMatchmaking.ChatMemberStateChange change) {
        long who = idOf(changed);
        boolean gone = change != SteamMatchmaking.ChatMemberStateChange.Entered;
        if (hosted != null && hosted.equals(lobby)) {
            Main.log("Steam lobby: " + nameOf(who) + " (" + who + ") " + change + (gone ? "" : isFriend(who) ? ", a friend" : ", NOT a friend: will not be let in"));
            if (gone && carrier != null) carrier.lostLater(SteamCarrier.peer(who), "They left the Steam lobby", LEFT_GRACE);
        } else if (joined != null && joined.equals(lobby)) {
            Main.log("Steam lobby: " + nameOf(who) + " (" + who + ") " + change);
            if (gone && who == joinedOwner && carrier != null) carrier.lostLater(SteamCarrier.peer(who), "The host left the Steam lobby", LEFT_GRACE);
        }
    }

    // Callbacks: kept for frame(), which runs them on the game's thread in its own time.

    private final SteamMatchmakingCallback matchmakingCallback = new SteamMatchmakingCallback() {
        @Override
        public void onFavoritesListChanged(int ip, int queryPort, int connPort, int appID, int flags, boolean add, int accountID) {
        }

        @Override
        public void onLobbyInvite(SteamID steamIDUser, SteamID steamIDLobby, long gameID) {
            final long from = idOf(steamIDUser), lobby = idOf(steamIDLobby);
            events.add(new Runnable() {
                @Override
                public void run() {
                    Main.log("a Steam lobby invite came from " + nameOf(from) + " (" + from + ") to lobby " + lobby + "; accepting it in Steam joins");
                }
            });
        }

        @Override
        public void onLobbyEnter(final SteamID steamIDLobby, int chatPermissions, boolean blocked, final SteamMatchmaking.ChatRoomEnterResponse response) {
            events.add(new Runnable() {
                @Override
                public void run() {
                    entered(steamIDLobby, response);
                }
            });
        }

        @Override
        public void onLobbyDataUpdate(SteamID steamIDLobby, SteamID steamIDMember, boolean success) {
        }

        @Override
        public void onLobbyChatUpdate(final SteamID steamIDLobby, final SteamID steamIDUserChanged, SteamID steamIDMakingChange,
                final SteamMatchmaking.ChatMemberStateChange stateChange) {
            events.add(new Runnable() {
                @Override
                public void run() {
                    memberChanged(steamIDLobby, steamIDUserChanged, stateChange);
                }
            });
        }

        @Override
        public void onLobbyChatMessage(SteamID steamIDLobby, SteamID steamIDUser, SteamMatchmaking.ChatEntryType entryType, int chatID) {
        }

        @Override
        public void onLobbyGameCreated(SteamID steamIDLobby, SteamID steamIDGameServer, int ip, short port) {
        }

        @Override
        public void onLobbyMatchList(final int lobbiesMatching) {
            events.add(new Runnable() {
                @Override
                public void run() {
                    listed(lobbiesMatching);
                }
            });
        }

        @Override
        public void onLobbyKicked(SteamID steamIDLobby, SteamID steamIDAdmin, boolean kickedDueToDisconnect) {
            final long lobby = idOf(steamIDLobby);
            events.add(new Runnable() {
                @Override
                public void run() {
                    Main.log("Steam put this game out of lobby " + lobby);
                    if (joined != null && joined.getNativeHandle() == lobby && carrier != null) carrier.lost(SteamCarrier.peer(joinedOwner), "Steam put this game out of the host's lobby");
                }
            });
        }

        @Override
        public void onLobbyCreated(final SteamResult result, final SteamID steamIDLobby) {
            events.add(new Runnable() {
                @Override
                public void run() {
                    created(result, steamIDLobby);
                }
            });
        }

        @Override
        public void onFavoritesListAccountsUpdated(SteamResult result) {
        }
    };

    private final SteamNetworkingCallback networkingCallback = new SteamNetworkingCallback() {
        @Override
        public void onP2PSessionConnectFail(final SteamID steamIDRemote, final SteamNetworking.P2PSessionError sessionError) {
            events.add(new Runnable() {
                @Override
                public void run() {
                    long who = idOf(steamIDRemote);
                    Main.log("Steam: the P2P session with " + nameOf(who) + " (" + who + ") failed: " + sessionError);
                    if (carrier != null) carrier.lost(SteamCarrier.peer(who), "Steam lost the connection (" + sessionError + ")");
                }
            });
        }

        @Override
        public void onP2PSessionRequest(final SteamID steamIDRemote) {
            events.add(new Runnable() {
                @Override
                public void run() {
                    sessionRequested(idOf(steamIDRemote));
                }
            });
        }
    };

    private final SteamFriendsCallback friendsCallback = new SteamFriendsCallback() {
        @Override
        public void onPersonaStateChange(SteamID steamID, SteamFriends.PersonaChange change) {
        }

        @Override
        public void onGameOverlayActivated(boolean active) {
        }

        @Override
        public void onGameLobbyJoinRequested(final SteamID steamIDLobby, final SteamID steamIDFriend) {
            events.add(new Runnable() {
                @Override
                public void run() {
                    long lobby = idOf(steamIDLobby), friend = idOf(steamIDFriend);
                    Main.log("Steam asks to join lobby " + lobby + " of " + nameOf(friend) + " (" + friend + ")");
                    main.session.steamJoinRequested(lobby, friend);
                }
            });
        }

        @Override
        public void onAvatarImageLoaded(SteamID steamID, int image, int width, int height) {
        }
    };

    // Tests

    /**
     * p2pself: every two seconds, a small packet on the probe channel to this player's own SteamID, saying which
     * process sent it; and every packet on that channel is logged with who it says sent it. Shows where Steam
     * delivers a packet sent to one's own id (two test games share one account).
     */
    private void probeSelf(long now) {
        java.nio.ByteBuffer in = java.nio.ByteBuffer.allocateDirect(256);
        try {
            for (int size; (size = networking.isP2PPacketAvailable(SteamCarrier.PROBE_CHANNEL)) > 0;) {
                in.clear();
                SteamID from = new SteamID();
                int got = networking.readP2PPacket(from, in, SteamCarrier.PROBE_CHANNEL);
                byte[] bytes = new byte[Math.max(0, got)];
                in.get(bytes);
                String text = new String(bytes, "UTF-8");
                Main.log("p2p probe: arrived from SteamID " + from.getNativeHandle() + ": \"" + text + "\"" + (text.contains("process " + pid() + " ") ? " (sent by this process)" : " (sent by ANOTHER process)"));
            }
            if (now - probeClock < 2000 || probes >= 10) return;
            probeClock = now;
            probes++;
            byte[] text = ("probe " + probes + " from process " + pid() + " ").getBytes("UTF-8");
            java.nio.ByteBuffer out = java.nio.ByteBuffer.allocateDirect(text.length);
            out.put(text);
            out.flip();
            boolean sent = networking.sendP2PPacket(SteamID.createFromNativeHandle(me), out, SteamNetworking.P2PSend.Reliable, SteamCarrier.PROBE_CHANNEL);
            Main.log("p2p probe: sent probe " + probes + " to this player's own SteamID " + me + ": " + (sent ? "Steam took it" : "Steam refused it"));
        } catch (Exception problem) {
            Main.log("p2p probe: " + problem);
        }
    }

    private static String pid() {
        String name = java.lang.management.ManagementFactory.getRuntimeMXBean().getName();
        int at = name.indexOf('@');
        return at < 0 ? name : name.substring(0, at);
    }

    // Helpers

    private static long idOf(SteamID id) {
        return id == null ? 0L : id.getNativeHandle();
    }

    private static long parseLong(String text) {
        try {
            return Long.parseLong(text.trim());
        } catch (Throwable notANumber) {
            return 0L;
        }
    }

    private static String join(List<String> names, int most) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < names.size() && i < most; i++) {
            if (i > 0) out.append(", ");
            out.append(names.get(i));
        }
        if (names.size() > most) out.append(" and ").append(names.size() - most).append(" more");
        return out.toString();
    }
}
