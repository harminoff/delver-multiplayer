import com.interrupt.dungeoneer.game.ModManager;

/**
 * Test only, never shipped: stands in for Harminoff's Mod Loader, whose jar delver.l4j.ini has Java start as an agent
 * with the game's own delver.jar. As that one does, it fills in the game's hook for a script loader before the game starts.
 */
public final class StandInAgent {
    public static void premain(String arguments) {
        ModManager.setScriptingApi(new delvermods.loader.Loader());
    }
}
