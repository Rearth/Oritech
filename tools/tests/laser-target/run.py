"""Run native laser regression checks in an explicitly supplied disposable runtime."""
import argparse
import json
import os
from pathlib import Path
import re
import socket
import subprocess
import tempfile
import time
import zipfile

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--runtime', type=Path, required=True)
parser.add_argument('--java', type=Path, default=Path('java'))
parser.add_argument('--neoforge-version', required=True)
parser.add_argument('--expect-crash', action='store_true')
args = parser.parse_args()
runtime = args.runtime.resolve()
properties = (runtime / 'server.properties').read_text()
assert re.search(r'^server-ip=127\.0\.0\.1$', properties, re.M), 'Requires loopback-only test runtime'
assert re.search(r'^online-mode=false$', properties, re.M), 'Requires disposable offline test runtime'
port = int(re.search(r'^server-port=(\d+)$', properties, re.M)[1])
with socket.socket() as connection:
    assert connection.connect_ex(('127.0.0.1', port)) != 0, 'Runtime already running'
java = str(args.java)
javac = str(args.java.with_name('javac.exe' if os.name == 'nt' else 'javac'))
patched = list((runtime / 'libraries/net/neoforged/minecraft-server-patched' / args.neoforge_version).glob('*.jar'))
assert len(patched) == 1
native_args = [runtime / 'libraries/net/neoforged/neoforge' / patched[0].parent.name /
               ('win_args.txt' if os.name == 'nt' else 'unix_args.txt')]
assert native_args[0].is_file(), 'No NeoForge launch arguments matching patched Minecraft version'
jars = patched + [p for folder in ['libraries', 'mods'] for p in (runtime / folder).rglob('*.jar')
                  if '/net/neoforged/minecraft-server-patched/' not in p.as_posix() and '/net/minecraft/server/' not in p.as_posix()]
destination = runtime / 'mods/excluded-laser-target-regression.jar'
result = runtime / 'laser-target-regression.json'
assert not destination.exists() and not result.exists(), 'Retain old results; use a fresh test runtime'
process = None
with tempfile.TemporaryDirectory(prefix='oritech-laser-regression-') as temporary:
    temporary = Path(temporary)
    source = Path(__file__).with_name('LaserTargetRegression.java').resolve()
    compile_args = ['-encoding', 'UTF-8', '-proc:none', '--release', '25', '-classpath',
                    os.pathsep.join(str(p) for p in jars), '-d', str(temporary), str(source)]
    argfile = temporary / 'compile.args'
    argfile.write_text('\n'.join('"' + value.replace('\\', '/') + '"' for value in compile_args))
    subprocess.run([javac, '@' + str(argfile)], check=True)
    with zipfile.ZipFile(destination, 'x', zipfile.ZIP_DEFLATED) as jar:
        jar.writestr('META-INF/neoforge.mods.toml', 'modLoader="javafml"\nloaderVersion="[1,)"\nlicense="CC0-1.0"\n[[mods]]\nmodId="oritech_laser_regression"\nversion="1"\n')
        for path in temporary.rglob('*.class'):
            jar.write(path, path.relative_to(temporary).as_posix())
    log_path = runtime / 'laser-target-regression.log'
    try:
        with log_path.open('x', encoding='utf-8') as log:
            process = subprocess.Popen([java, '-Xms1G', '-Xmx6G', '-Doritech.laser.fixture=true',
                                        '-Doritech.laser.fixed=' + str(not args.expect_crash).lower(),
                                        '@' + str(native_args[0].relative_to(runtime)), '--nogui'],
                                       cwd=runtime, stdin=subprocess.PIPE, stdout=log, stderr=subprocess.STDOUT)
            deadline = time.monotonic() + 600
            while 'Done (' not in log_path.read_text(encoding='utf-8', errors='replace'):
                assert process.poll() is None and time.monotonic() < deadline, 'Startup failed; inspect log'
                time.sleep(1)
            process.stdin.write(b'lasertargetregression\n')
            process.stdin.flush()
            deadline = time.monotonic() + 120
            while not result.exists():
                assert process.poll() is None and time.monotonic() < deadline, 'Regression timeout'
                time.sleep(1)
            proof = json.loads(result.read_text())
            assert proof['phase'] == 'passed', proof.get('error')
            print(json.dumps(proof))
    finally:
        if process is not None and process.poll() is None:
            try:
                process.stdin.write(b'stop\n')
                process.stdin.flush()
                process.wait(timeout=180)
            except (BrokenPipeError, subprocess.TimeoutExpired):
                if process.poll() is None:
                    process.kill()
                    process.wait(timeout=30)
        if process is None or process.poll() is not None:
            destination.unlink()
