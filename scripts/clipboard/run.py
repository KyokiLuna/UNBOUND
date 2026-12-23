"""Linux X11 diagnostic. Uses only a new private Xvfb server and its clipboard."""
import os
from pathlib import Path
import select
import socket
import struct
import subprocess
import sys
import tempfile


def private_display(test):
    env = os.environ.copy()
    for key in ('WAYLAND_DISPLAY', 'DISPLAY', 'XAUTHORITY', 'XDG_SESSION_TYPE'):
        env.pop(key, None)
    with tempfile.TemporaryDirectory(prefix='unbound-display-') as tmp:
        auth = Path(tmp) / 'auth'
        fields = [b'', b'', b'MIT-MAGIC-COOKIE-1', os.urandom(16)]
        auth.write_bytes(b'\xff\xff' + b''.join(struct.pack('!H', len(s)) + s for s in fields))
        auth.chmod(0o600)
        read, write = os.pipe()
        with os.fdopen(read, 'rb') as ready, os.fdopen(write, 'wb') as notify:
            display = subprocess.Popen(['Xvfb', '-auth', str(auth), '-nolisten', 'tcp',
                    '-displayfd', str(write), '-screen', '0', '1024x768x24', '-noreset'],
                    pass_fds=(write,), env=env)
            try:
                notify.close()
                if not select.select([ready], [], [], 15)[0]:
                    raise RuntimeError('Timed out creating private display')
                number = ready.readline().strip()
                if not number.isdigit() or display.poll() is not None:
                    raise RuntimeError('No private display')
                # -displayfd can run without X lockfiles. Verify the kernel's peer credentials.
                with socket.socket(socket.AF_UNIX) as peer:
                    peer.connect(b'/tmp/.X11-unix/X' + number)
                    owner, uid, _ = struct.unpack('3i', peer.getsockopt(socket.SOL_SOCKET, socket.SO_PEERCRED, 12))
                    if owner != display.pid or uid != os.getuid():
                        raise RuntimeError('X socket does not belong to the private Xvfb child')
                name = ':' + number.decode('ascii')
                env.update(DISPLAY=name, UNBOUND_XVFB_DISPLAY=name, XAUTHORITY=str(auth),
                           UNBOUND_XVFB_PID=str(display.pid), MALLOC_ARENA_MAX='2')
                test(env)
            finally:
                display.terminate()
                display.wait(timeout=10)


def clipboard_test(env):
    subprocess.run(['./gradlew', '--offline', '--no-daemon', '--max-workers=1',
        '-Dorg.gradle.jvmargs=-Xmx512m -XX:ActiveProcessorCount=4', '--console=plain',
        '-I', 'scripts/clipboard/isolated.gradle', 'isolatedClipboardTest'],
        check=True, env=env)


if __name__ == '__main__':
    os.chdir(Path(__file__).resolve().parents[2])
    if sys.argv[1:] != ['--private-display']:
        if len(sys.argv) != 1:
            raise SystemExit('usage: python3 scripts/clipboard/run.py')
        os.execv(sys.executable, [sys.executable, 'scripts/memory_reserve.py', '--peak-mib', '3200',
                 '--', sys.executable, __file__, '--private-display'])
    private_display(clipboard_test)
