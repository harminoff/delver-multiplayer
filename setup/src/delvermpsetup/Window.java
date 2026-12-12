package delvermpsetup;

import java.awt.Dimension;
import java.awt.GraphicsEnvironment;
import java.io.File;

import javax.swing.JDialog;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;

/**
 * The small message window, shown only when something went wrong (or for check without a command). It stays on
 * top, and closes by itself after a minute so that it can never keep the game from starting.
 */
final class Window {
    private Window() {
    }

    private static boolean off() {
        return "1".equals(System.getenv("DELVERMP_SETUP_NO_WINDOW")) || GraphicsEnvironment.isHeadless();
    }

    private static int seconds() {
        try {
            return Math.max(1, Integer.parseInt(System.getenv("DELVERMP_SETUP_WINDOW_SECONDS").trim()));
        } catch (Exception unset) {
            return 60;
        }
    }

    static void problem(Report report, File log, boolean starting) {
        StringBuilder text = new StringBuilder("Delver Multiplayer's setup ran into a problem:\n");
        for (String problem : report.problems()) text.append("\n- ").append(problem).append('\n');
        text.append('\n').append(starting
                ? "Delver starts when you close this (or in a minute), but Delver Multiplayer may not work this time."
                : "Delver could not be started.");
        text.append("\n\nWhat the setup did is written in ").append(log == null ? "no file (none could be written)" : log.getPath()).append('.');
        if (off()) {
            report.line("(No message window was shown: this is a test run, or there is no screen.)");
            return;
        }
        report.line("A message window said so.");
        show("Delver Multiplayer setup", text.toString(), JOptionPane.WARNING_MESSAGE, starting ? "Start Delver" : "Close");
    }

    static void info(Report report) {
        if (off()) {
            System.out.print(report.text());
            return;
        }
        show("Delver Multiplayer setup", report.text(), JOptionPane.INFORMATION_MESSAGE, "Close");
    }

    private static void show(final String title, final String text, final int kind, final String button) {
        try {
            SwingUtilities.invokeAndWait(new Runnable() {
                @Override
                public void run() {
                    try {
                        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                    } catch (Throwable plain) {
                        // The plain look will do.
                    }
                    JTextArea words = new JTextArea(text);
                    words.setEditable(false);
                    words.setLineWrap(true);
                    words.setWrapStyleWord(true);
                    words.setOpaque(false);
                    words.setColumns(56);
                    words.setFont(UIManager.getFont("Label.font"));
                    JScrollPane scroll = new JScrollPane(words);
                    scroll.setBorder(null);
                    scroll.setOpaque(false);
                    scroll.getViewport().setOpaque(false);
                    int rows = Math.min(24, Math.max(6, text.length() / 60 + text.split("\n").length));
                    scroll.setPreferredSize(new Dimension(520, rows * 18));
                    JOptionPane pane = new JOptionPane(scroll, kind, JOptionPane.DEFAULT_OPTION, null, new Object[]{button}, button);
                    final JDialog dialog = pane.createDialog(title);
                    dialog.setAlwaysOnTop(true);
                    dialog.setModal(true);
                    Timer timer = new Timer(seconds() * 1000, event -> dialog.dispose());
                    timer.setRepeats(false);
                    timer.start();
                    dialog.setVisible(true);
                    timer.stop();
                    dialog.dispose();
                }
            });
        } catch (Throwable noWindow) {
            // No window could be shown; the log has it all.
        }
    }
}
