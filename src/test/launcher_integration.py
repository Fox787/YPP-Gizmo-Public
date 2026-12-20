"""Exercise the shipped YPP updater with a local two-version game fixture.

python src/test/launcher_integration.py --jdk <JDK> --runtime <stock YPP runtime>
    --getdown <YPP app/getdown-dop.jar>
Build first. Uses only the standard library; never writes to the supplied YPP installation.
"""
import argparse
import functools
import hashlib
import http.server
import json
from pathlib import Path
import shutil
import subprocess
import threading
import time
import zipfile


def run(command, **kwargs):
    result = subprocess.run([str(part) for part in command], capture_output=True,
                            text=True, timeout=45, **kwargs)
    if result.returncode:
        raise AssertionError(f"Command failed: {command[0]}\n{result.stdout}\n{result.stderr}")
    return result


def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


class Server(http.server.SimpleHTTPRequestHandler):
    requests = []

    def log_message(self, *_):
        pass

    def do_GET(self):
        self.requests.append(self.path)
        super().do_GET()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--jdk', type=Path, required=True)
    parser.add_argument('--runtime', type=Path, required=True)
    parser.add_argument('--getdown', type=Path, required=True)
    options = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    work = root / 'outputs' / ('launcher-integration-' + time.strftime('%Y%m%d-%H%M%S'))
    work.mkdir(parents=True)
    java = (options.runtime.resolve() / 'bin' / 'java.exe')
    javac = options.jdk.resolve() / 'bin' / 'javac.exe'
    getdown = options.getdown.resolve()
    runtime_hashes = {str(p.relative_to(options.runtime)): sha(p)
                      for p in options.runtime.rglob('*') if p.is_file()}
    original_updater = sha(getdown)
    source = work / 'Game.java'
    source.write_text('''package fixture;
import java.nio.file.*;
import java.util.*;
import com.sun.java.accessibility.util.EventQueueMonitor;
public class Game {
    static {
        try {
            var field = EventQueueMonitor.class.getDeclaredField("topLevelWindowListener");
            field.setAccessible(true);
            Object listener = field.get(null);
            if (listener == null || !listener.getClass().getName().endsWith(".DRGizmoMain")
                    || !"ypp.gizmo".equals(listener.getClass().getModule().getName()))
                throw new AssertionError("Gizmo must initialize before the game, including static initializers");
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    public static void main(String[] args) throws Exception {
        if (ModuleLayer.boot().findModule("java.instrument").isPresent())
            throw new AssertionError("Test must use the unmodified trimmed YPP runtime");
        // A named main module otherwise drops default classpath roots needed by the real game.
        Class.forName("sun.misc.SignalHandler");
        Class.forName("java.sql.Driver");
        Class.forName("javax.transaction.xa.XAResource");
        if (!Arrays.equals(args, new String[]{"argument with spaces", "-looks-like-option"}))
            throw new AssertionError("Game arguments changed: " + Arrays.toString(args));
        if (!"keep me".equals(System.getProperty("probe.custom")))
            throw new AssertionError("Custom extra.txt option was lost");
        Path app = Path.of(System.getProperty("appdir"));
        if (!app.toRealPath().equals(Path.of("").toRealPath()))
            throw new AssertionError("Working directory changed");
        if (!System.getProperty("java.library.path").equals(app + "/native-test"))
            throw new AssertionError("Native library path changed");
        String version = new String(Game.class.getResourceAsStream("/build.txt").readAllBytes()).trim();
        if (!version.equals("2")) throw new AssertionError("Started stale game: " + version);
        Files.writeString(app.resolve("game-started.txt"), "PASS updated game 2, Gizmo initialized first, stock Java, arguments, JVM options, native paths");
        System.exit(0);
    }
}
''', encoding='utf-8')
    classes = work / 'classes'
    run([javac, '--release', '16', '-d', classes, source])
    remote = work / 'remote'
    remote.mkdir()
    handler = functools.partial(Server, directory=str(remote))
    server = http.server.ThreadingHTTPServer(('127.0.0.1', 0), handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    base = f'http://127.0.0.1:{server.server_port}'
    try:
        for version in (1, 2):
            folder = remote / str(version)
            (folder / 'code').mkdir(parents=True)
            with zipfile.ZipFile(folder / 'code/game.jar', 'w') as jar:
                jar.write(classes / 'fixture/Game.class', 'fixture/Game.class')
                jar.writestr('build.txt', str(version))
            (folder / 'getdown.txt').write_text(f'''version = {version}
appbase = {base}/%VERSION%
latest = {base}/latest/getdown.txt
ui.name = Gizmo updater regression test
ui.min_show_seconds = 0
code = code/game.jar
class = fixture.Game
use_code_cache = true
jvmarg = -Dappdir=%APPDIR%
jvmarg = -Djava.awt.headless=true
jvmarg = -Djava.library.path=%APPDIR%/native-test
jvmarg = --add-opens=jdk.accessibility/com.sun.java.accessibility.util=ALL-UNNAMED
apparg = argument with spaces
apparg = -looks-like-option
''', encoding='utf-8')
            run([java, '-cp', getdown, 'com.threerings.getdown.tools.Digester', folder])
        (remote / 'latest').mkdir()
        shutil.copy2(remote / '2/getdown.txt', remote / 'latest/getdown.txt')
        # A space in the installation path catches quoting/argument-splitting regressions.
        app = work / 'client with spaces' / 'app'
        shutil.copytree(remote / '1', app)
        shutil.copy2(root / 'dist/Gizmo.jar', app / 'Gizmo.jar')
        (app / 'extra.txt').write_text('-Dprobe.custom=keep me\n' +
                                     (root / 'dist/extra.txt').read_text(), encoding='utf-8')
        gizmo_hash = sha(app / 'Gizmo.jar')
        extra_hash = sha(app / 'extra.txt')
        for attempt in range(2):
            marker = app / 'game-started.txt'
            marker.unlink(missing_ok=True)
            with (work / f'updater-{attempt}.log').open('w', encoding='utf-8') as log:
                updater = subprocess.Popen([str(java), '-Dsilent=launch', '-Dno_log_redir=true',
                                            '-Dconnect_timeout=5', '-Dread_timeout=5', '-cp', str(getdown),
                                            'com.threerings.getdown.launcher.Getdown', str(app)],
                                           cwd=app, stdout=log, stderr=log)
                try:
                    updater.wait(timeout=45)
                    deadline = time.monotonic() + 10
                    while not marker.exists() and time.monotonic() < deadline:
                        time.sleep(0.1)
                    assert marker.exists(), f'Game did not start; inspect {work}'
                    assert updater.returncode == 0, f'Updater failed; inspect {work}'
                finally:
                    if updater.poll() is None:
                        updater.kill()
                        updater.wait()
            assert sha(app / 'code/game.jar') == sha(remote / '2/code/game.jar')
            assert sha(app / 'Gizmo.jar') == gizmo_hash
            assert sha(app / 'extra.txt') == extra_hash
        assert '/2/code/game.jar' in Server.requests, 'Updater did not download the newer game'
        assert not (app / 'GizmoClientLauncher.jar').exists()
        assert original_updater == sha(getdown), 'Supplied updater changed'
        assert runtime_hashes == {str(p.relative_to(options.runtime)): sha(p)
                                  for p in options.runtime.rglob('*') if p.is_file()}, 'Runtime changed'
        evidence = {'result': marker.read_text(), 'requests': Server.requests,
                    'runtime_unchanged': True, 'updater_unchanged': True,
                    'gizmo_unchanged_by_update': True, 'subsequent_launch_passed': True}
        (work / 'result.json').write_text(json.dumps(evidence, indent=2), encoding='utf-8')
        print(f'PASS: real YPP updater downloaded game 2 and launched it with Gizmo twice. Evidence: {work}')
    finally:
        server.shutdown()
        server.server_close()


if __name__ == '__main__':
    main()
