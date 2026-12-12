import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.jar.JarFile;

/**
 * Test only, never shipped: starts the game from a stand-in Steam library as if Steam had a Workshop item
 * subscribed, without Steam. The game asks Steam for its subscribed items' folders (SteamApi.api
 * .getWorkshopFolders()); in a copy with no steam_appid.txt, Steam never answers, so the game would never see a
 * Workshop folder. This wraps the game's SteamApi so that the answer has the stand-in item's folder added, and
 * passes everything else to the game's own. Nothing of Steam is called that the game would not call itself.
 *
 * It starts whatever delver.jar (in the working folder) names as its Main-Class, as "java -jar delver.jar" would,
 * so with the loader installed the loader is what starts, from delver.jar. Run from the game's folder with
 * delver.jar first on the class path:
 *
 *   jre-x64-windows\bin\java.exe -cp "delver.jar;<this class's folder>" StandInWorkshop <item folder> [game args]
 */
public final class StandInWorkshop {
    public static void main(String[] args) throws Throwable {
        final String item = new File(args[0]).getAbsolutePath();
        String main;
        JarFile jar = new JarFile("delver.jar");
        try {
            main = jar.getManifest().getMainAttributes().getValue("Main-Class");
        } finally {
            jar.close();
        }
        System.out.println("[stand-in] delver.jar starts " + main + "; the Workshop item is " + item);

        final Field api = Class.forName("com.interrupt.api.steam.SteamApi").getField("api");
        final Class<?> face = Class.forName("com.interrupt.api.steam.SteamApiInterface");
        // The game puts its own SteamApi in place as it starts; it is wrapped as soon as it is there.
        Thread wrapper = new Thread(new Runnable() {
            @Override
            public void run() {
                long until = System.currentTimeMillis() + 60000;
                try {
                    while (System.currentTimeMillis() < until) {
                        Object now = api.get(null);
                        if (now != null && !Proxy.isProxyClass(now.getClass())) {
                            api.set(null, wrap(face, now, item));
                            System.out.println("[stand-in] wrapped the game's " + now.getClass().getName());
                        }
                        Thread.sleep(1);
                    }
                } catch (Exception problem) {
                    System.out.println("[stand-in] " + problem);
                }
            }
        });
        wrapper.setDaemon(true);
        api.set(null, wrap(face, api.get(null), item));
        wrapper.start();
        Class.forName(main).getMethod("main", String[].class).invoke(null, (Object) Arrays.copyOfRange(args, 1, args.length));
    }

    private static Object wrap(Class<?> face, final Object real, final String item) {
        return Proxy.newProxyInstance(face.getClassLoader(), new Class<?>[]{face}, new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
                try {
                    Object answer = method.invoke(real, arguments);
                    if (method.getName().equals("getWorkshopFolders") && answer != null) {
                        answer.getClass().getMethod("add", Object.class).invoke(answer, item);
                        System.out.println("[stand-in] Workshop folders asked for: the stand-in item added");
                    }
                    return answer;
                } catch (InvocationTargetException thrown) {
                    throw thrown.getCause();
                }
            }
        });
    }
}
