package delvermpsetup;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;

/**
 * What this setup carries inside its own jar: version.txt, and the code mod loader's two compiled classes under
 * loader/ (resources, not classes of this jar: they are only ever copied into delver.jar).
 */
final class Payload {
    /** The loader's classes, as they are named inside delver.jar. */
    static final String[] LOADER = {"delvermods/loader/Boot.class", "delvermods/loader/Loader.class"};

    private Payload() {
    }

    static byte[] bytes(String path) throws IOException {
        InputStream in = Payload.class.getResourceAsStream("/" + path);
        if (in == null) throw new IOException("this setup was built without " + path);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out);
            return out.toByteArray();
        } finally {
            in.close();
        }
    }

    /** One of the loader's classes, by its name inside delver.jar. */
    static byte[] loader(String name) throws IOException {
        return bytes("loader/" + name);
    }

    static String loaderSummary() {
        StringBuilder all = new StringBuilder();
        for (String name : LOADER) {
            if (all.length() > 0) all.append(", ");
            try {
                byte[] bytes = loader(name);
                all.append(name.substring(name.lastIndexOf('/') + 1)).append(' ').append(bytes.length).append(" bytes sha256 ").append(sha256(bytes));
            } catch (IOException missing) {
                all.append(name).append(" MISSING");
            }
        }
        return all.toString();
    }

    /** This setup's own jar, or null if that can't be told. */
    static File ownJar() {
        try {
            return new File(Payload.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getAbsoluteFile();
        } catch (Throwable unknown) {
            return null;
        }
    }

    static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buffer = new byte[65536];
        for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) out.write(buffer, 0, read);
    }

    static String sha256(byte[] bytes) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception never) {
            return "?";
        }
    }

    static String hex(byte[] bytes) {
        StringBuilder text = new StringBuilder();
        for (byte b : bytes) text.append(String.format("%02x", b & 0xff));
        return text.toString();
    }
}
