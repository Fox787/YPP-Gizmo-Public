package main.java.general;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.GraphicsEnvironment;
import java.lang.reflect.InvocationTargetException;
import java.util.Arrays;

/** Getdown starts this module after updating, with its original game main class and arguments. */
public final class GizmoClientLauncher {
    private GizmoClientLauncher() {}

    public static void main(String[] args) {
        try {
            if (args.length == 0) {
                throw new IllegalArgumentException("Copy Gizmo.jar and extra.txt into the game's app folder, "
                        + "then start Puzzle Pirates using its normal launcher.");
            }
            runClient(args[0], Arrays.copyOfRange(args, 1, args.length));
        } catch (Throwable error) {
            error.printStackTrace();
            if (!GraphicsEnvironment.isHeadless()) {
                JOptionPane.showMessageDialog(null, error.toString(), "Gizmo launcher", JOptionPane.ERROR_MESSAGE);
            }
            System.exit(1);
        }
    }

    static void runClient(String gameClass, String[] args) throws Exception {
        // Keep Getdown's classpath, JVM options, native paths and working directory intact.
        // An automatic module can read the game's unnamed module without java.instrument.
        Class<?> game = Class.forName(gameClass, false, ClassLoader.getSystemClassLoader());
        var main = game.getMethod("main", String[].class);
        SwingUtilities.invokeAndWait(DRGizmoMain::new);
        try {
            main.invoke(null, (Object) args);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof Exception exception) throw exception;
            if (error.getCause() instanceof Error cause) throw cause;
            throw error;
        }
    }
}
