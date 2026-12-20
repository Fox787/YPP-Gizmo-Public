package main.java.general;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Starts Gizmo and the installed game together without requiring a Java agent. */
public final class GizmoClientLauncher {
    private GizmoClientLauncher() {}

    public static void main(String[] args) {
        try {
            if (args.length > 0 && "--client".equals(args[0])) {
                runClient(args[1], Arrays.copyOfRange(args, 2, args.length));
            } else {
                Path launcher = Path.of(GizmoClientLauncher.class.getProtectionDomain()
                        .getCodeSource().getLocation().toURI()).toAbsolutePath();
                launch(launcher, args);
            }
        } catch (Throwable error) {
            error.printStackTrace();
            JOptionPane.showMessageDialog(null, error.toString(), "Gizmo launcher", JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }
    }

    private static void runClient(String gameClass, String[] args) throws Exception {
        // Install the same Swing listeners as premain before the game creates its windows.
        SwingUtilities.invokeAndWait(DRGizmoMain::new);
        try {
            Class.forName(gameClass).getMethod("main", String[].class).invoke(null, (Object) args);
        } catch (InvocationTargetException error) {
            if (error.getCause() instanceof Exception exception) throw exception;
            if (error.getCause() instanceof Error cause) throw cause;
            throw error;
        }
    }

    private static void launch(Path launcher, String[] args) throws Exception {
        Path app = launcher.getParent();
        Path javaExe = app.getParent().resolve("runtime/bin/javaw.exe");
        Path gizmo = app.resolve("Gizmo.jar");
        if (!Files.isRegularFile(javaExe) || !Files.isRegularFile(gizmo)) {
            throw new IllegalStateException("Put this launcher and Gizmo.jar in the game's app folder.");
        }
        List<String> classpath = new ArrayList<>(List.of(launcher.toString(), gizmo.toString()));
        List<String> vmArgs = new ArrayList<>(List.of("-Dcom.threerings.getdown=true"));
        List<String> gameArgs = new ArrayList<>();
        String gameClass = null;
        for (String line : Files.readAllLines(app.resolve("getdown.txt"), StandardCharsets.UTF_8)) {
            String[] setting = line.split("=", 2);
            if (setting.length != 2) continue;
            String key = setting[0].trim();
            String value = windowsValue(setting[1], app);
            if (value == null) continue;
            switch (key) {
                case "code": classpath.add(app.resolve(value).toString()); break;
                case "jvmarg": vmArgs.add(value); break;
                case "apparg": gameArgs.add(value); break;
                case "class": gameClass = value; break;
                default: break;
            }
        }
        if (gameClass == null) throw new IllegalStateException("No game main class in getdown.txt.");
        Path extra = app.resolve("extra.txt");
        if (Files.isRegularFile(extra)) {
            for (String line : Files.readAllLines(extra, StandardCharsets.UTF_8)) {
                String value = windowsValue(line, app);
                if (value == null || value.isEmpty() || value.startsWith("#")) continue;
                // Gizmo is started directly; loading it a second time as an agent is unnecessary.
                if (value.startsWith("-javaagent:") && value.toLowerCase(java.util.Locale.ROOT).contains("gizmo")) continue;
                vmArgs.add(value);
            }
        }
        List<String> command = new ArrayList<>(List.of(javaExe.toString()));
        command.addAll(vmArgs);
        command.addAll(List.of("-classpath", String.join(File.pathSeparator, classpath),
                GizmoClientLauncher.class.getName(), "--client", gameClass));
        command.addAll(gameArgs);
        command.addAll(Arrays.asList(args));
        new ProcessBuilder(command).directory(app.toFile()).redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.appendTo(app.resolve("gizmo-launcher.log").toFile()))
                .start();
    }

    private static String windowsValue(String raw, Path app) {
        String value = raw.trim();
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            if (end < 0 || !"windows".equalsIgnoreCase(value.substring(1, end).trim())) return null;
            value = value.substring(end + 1).trim();
        }
        return value.replace("%APPDIR%", app.toString());
    }
}
