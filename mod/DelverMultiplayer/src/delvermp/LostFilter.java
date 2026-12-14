package delvermp;

import com.interrupt.dungeoneer.game.Game;
import com.interrupt.dungeoneer.game.Options;
import com.interrupt.dungeoneer.gfx.shaders.ShaderData;
import com.interrupt.managers.ShaderManager;

/**
 * A screen filter that is named in the player's options but is no longer there.
 *
 * The game's options name the filter the finished picture is drawn through (Options > Graphics). A mod can add
 * one: Delver HD's setup writes its own, post_filter_HD, into options.txt. When that mod is later switched off or
 * unsubscribed the name stays. For a shader whose files it cannot find the game makes a stand-in that paints
 * everything magenta (so that a missing shader shows), and the whole picture is then drawn through that: the
 * level behind the main menu, and every level played, come out flat black and magenta. That is the game's own
 * doing, with or without this mod, but this mod's players are the ones likely to meet it (it works without
 * Delver HD, and many of them have tried Delver HD).
 *
 * So, once, when the game's mods and shaders are known: if the files of the filter the options name are not in
 * the game or in any mod that is on, this session is drawn without a filter, the way the game's own "Off" does
 * it. (Asking the game for the shader would not tell: it answers with the magenta stand-in.) Only the options
 * in memory change. options.txt is not written here, so the name is still there when the mod that owns it is
 * switched on again.
 * (The game writes its options when the player closes its own Options menu, as it always does.)
 *
 * The test option keepfilter leaves the options alone, to see the fault.
 */
final class LostFilter {
    private static boolean looked;

    private LostFilter() {
    }

    /** Main, every frame, on the game's drawing thread: looks once, when the game has its mods and its shaders. */
    static void frame() {
        if (looked) return;
        Options options = Options.instance;
        if (options == null || !ShaderManager.loaded || Game.modManager == null || Game.modManager.modsFound == null) return;
        looked = true;
        try {
            String filter = options.postProcessFilter;
            if (filter == null || filter.isEmpty() || !options.enablePostProcessing) return;
            if (there(filter)) return;
            if (Dev.has("keepfilter")) {
                Main.log("graphics: the options name the screen filter " + filter + ", which is not there; left as it is (keepfilter)");
                return;
            }
            options.postProcessFilter = null;
            // As the game's own Options menu does for "Off": the off-screen picture is still needed for FXAA.
            options.enablePostProcessing = options.fxaaEnabled;
            Main.log("graphics: the options name the screen filter " + filter + ", which no mod that is on provides"
                    + " (was its mod switched off or removed?). Drawing without a filter this session; options.txt is not changed."
                    + " To choose another: Options > Graphics.");
        } catch (Throwable problem) {
            Main.log("graphics: could not check the screen filter: " + problem.getClass().getSimpleName());
        }
    }

    /**
     * Whether both files of that shader are in the game or in a mod that is on. A mod's shaders.dat may name the
     * files; without an entry they are the shader's name with .vert and .frag, as the game has it.
     */
    private static boolean there(String filter) {
        ShaderData data = ShaderManager.getShaderManager().getShader(filter);
        String vertex = data != null && data.vertex != null ? data.vertex : filter + ".vert";
        String fragment = data != null && data.fragment != null ? data.fragment : filter + ".frag";
        // The game's own search through the mods that are on (it writes one line to its log for a file not found).
        return Game.modManager.findFile("shaders/" + vertex) != null && Game.modManager.findFile("shaders/" + fragment) != null;
    }
}
