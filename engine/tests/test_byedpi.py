"""Проверка ByeDPI с патчем на локальных адресах, без интернета.

    python engine/tests/test_byedpi.py путь/к/ciadpi
"""
import os, re, socket, ssl, struct, subprocess, sys, tempfile, threading, time, unittest

EXE = os.path.abspath(sys.argv.pop(1))
LO = "127.0.0.1"


def free_port():
    with socket.socket() as s:
        s.bind((LO, 0))
        return s.getsockname()[1]


class Proxy:
    def __init__(self, args, **env):
        self.port = free_port()
        self.controls = []
        self.out = tempfile.TemporaryFile()
        self.p = subprocess.Popen([EXE, "-i", LO, "-p", str(self.port), "-I", "0.0.0.0", "-x", "1", *args],
                                  stdout=self.out, stderr=subprocess.STDOUT, env={**os.environ, **env})
        for _ in range(100):
            try:
                socket.create_connection((LO, self.port), 0.2).close()
                return
            except OSError:
                time.sleep(0.03)
        raise RuntimeError(self.log())

    def log(self):
        self.out.seek(0)
        return self.out.read().decode(errors="replace")

    def __enter__(self): return self
    def __exit__(self, *_): [c.close() for c in self.controls]; self.p.kill(); self.p.wait(); self.out.close()

    def tcp(self, port):
        s = socket.create_connection((LO, self.port), 5)
        s.sendall(b"\5\1\0"); assert s.recv(2) == b"\5\0"
        s.sendall(b"\5\1\0\1" + socket.inet_aton(LO) + struct.pack(">H", port))
        assert s.recv(10)[1] == 0
        return s

    def udp(self):
        c = socket.create_connection((LO, self.port), 5)
        c.sendall(b"\5\1\0"); c.recv(2)
        c.sendall(b"\5\3\0\1\0\0\0\0\0\0")
        r = c.recv(10); assert r[1] == 0
        u = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); u.settimeout(1)
        u.connect((LO, struct.unpack(">H", r[8:10])[0]))
        self.controls.append(c)   # UDP живёт, пока открыто это соединение
        return u


def pack(ip, port, data): return b"\0\0\0\1" + socket.inet_aton(ip) + struct.pack(">H", port) + data
def unpack(d): return socket.inet_ntoa(d[4:8]), struct.unpack(">H", d[8:10])[0], d[10:]


def echo(tag):
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM); s.bind((LO, 0))
    def run():
        while True:
            try: d, a = s.recvfrom(4096)
            except ConnectionError: continue
            except OSError: return
            s.sendto(tag + d, a)
    threading.Thread(target=run, daemon=True).start()
    return s, s.getsockname()[1]


def client_hello(host):
    ctx = ssl.create_default_context(); i, o = ssl.MemoryBIO(), ssl.MemoryBIO()
    try: ctx.wrap_bio(i, o, server_hostname=host).do_handshake()
    except ssl.SSLWantReadError: pass
    return o.read()


# начало ServerHello: на другой ответ ByeDPI честно считает, что сайт подменили
HELLO = b"\x16\x03\x03\x00\x30\x02\x00\x00\x2c\x03\x03"


class Server:
    """Первые drop соединений сбрасывает после запроса, остальным отвечает."""
    def __init__(self, drop=0, mute=0, delay=0.2):
        self.s = socket.create_server((LO, 0)); self.port = self.s.getsockname()[1]; self.seen = 0; self.drop = drop; self.mute = mute; self.delay = delay; self.held = []
        threading.Thread(target=self.run, daemon=True).start()

    def run(self):
        while True:
            try: c, _ = self.s.accept()
            except OSError: return
            self.seen += 1
            if self.seen <= self.mute:
                self.held.append(c); continue   # запрос принят, ответа нет: так выглядит DPI
            threading.Thread(target=self.one, args=(c, self.seen <= self.drop), daemon=True).start()

    def one(self, c, drop):
        c.recv(1)
        if drop:
            c.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii" if os.name != "nt" else "hh", 1, 0)); c.close(); return
        time.sleep(self.delay); c.sendall(HELLO); time.sleep(0.5); c.close()


class Udp(unittest.TestCase):
    def test_dns_goes_to_forwarder_and_keeps_source(self):
        s, port = echo(b"doh:")
        with Proxy(["-Ku", "-a2", "-t5", "-An"], SZG_DNS_PORT=str(port)) as p:
            u = p.udp(); u.send(pack("10.111.222.2", 53, b"query"))
            self.assertEqual(unpack(u.recv(4096)), ("10.111.222.2", 53, b"doh:query"))
        s.close()

    def test_quic_is_dropped_and_socket_survives(self):
        s, port = echo(b"e:")
        with Proxy([], SZG_NO_QUIC="1") as p:
            u = p.udp(); u.send(pack("192.0.2.1", 443, b"quic"))
            u.send(pack(LO, port, b"voice"))
            self.assertEqual(unpack(u.recv(4096)), (LO, port, b"e:voice"))
        s.close()

    def test_one_socket_many_peers(self):
        a, pa = echo(b"a:"); b, pb = echo(b"b:")
        with Proxy([]) as p:
            u = p.udp()
            for port, tag in ((pa, b"a:"), (pb, b"b:"), (pa, b"a:")):
                u.send(pack(LO, port, b"x")); self.assertEqual(unpack(u.recv(4096)), (LO, port, tag + b"x"))
        a.close(); b.close()


class Groups(unittest.TestCase):
    """Порядок групп — как в CommandLine.combined."""
    def setUp(self):
        d = tempfile.mkdtemp(); self.files = []
        for n, h in (("yt", "youtube.com"), ("ds", "discord.com")):
            f = os.path.join(d, n); open(f, "w").write(h); self.files.append(f)
        yt, ds = self.files
        self.args = ["-Ku", "-a2", "-t5", "-An", "-H", yt, "-s1", "-At,r,s", "-H", yt, "-s2",
                     "-An", "-H", ds, "-s3", "-At,r,s", "-H", ds, "-s4", "-An"]

    def go(self, host, drop=0, extra=(), mute=0, delay=0.2, **env):
        env.setdefault("SZG_RESPONSE_MS", "700")   # как в приложении
        srv = Server(drop, mute, delay)
        with Proxy(self.args + list(extra), **env) as p:
            c = p.tcp(srv.port); c.settimeout(5); c.sendall(client_hello(host))
            try: got = c.recv(100)
            except ConnectionError: got = b""
            c.close(); time.sleep(0.1)
            groups = [int(x) for x in re.findall(r"desync TCP: group=(\d+)", p.log())]
        srv.s.close()
        return got, groups

    def test_each_service_uses_its_group(self):
        self.assertEqual(self.go("www.youtube.com"), (HELLO, [1]))
        self.assertEqual(self.go("discord.com"), (HELLO, [3]))
        self.assertEqual(self.go("example.com"), (HELLO, [5]))

    def test_spare_is_tried_after_reset(self):
        self.assertEqual(self.go("www.youtube.com", drop=1), (HELLO, [1, 2]))
        self.assertEqual(self.go("discord.com", drop=1), (HELLO, [3, 4]))

    def test_silent_server_is_retried(self):
        t = time.time()
        self.assertEqual(self.go("www.youtube.com", mute=1, SZG_RESPONSE_MS="300"), (HELLO, [1, 2]))
        self.assertLess(time.time() - t, 2)

    def test_last_attempt_waits_for_slow_server(self):
        self.assertEqual(self.go("www.youtube.com", mute=1, delay=2, SZG_RESPONSE_MS="300"), (HELLO, [1, 2]))

    def test_failure_is_not_remembered(self):
        srv = Server(mute=1)
        with Proxy(self.args, SZG_RESPONSE_MS="300") as p:
            for _ in range(2):
                c = p.tcp(srv.port); c.settimeout(5); c.sendall(client_hello("www.youtube.com"))
                self.assertEqual(c.recv(100), HELLO); c.close()
            time.sleep(0.1)
            self.assertEqual([int(x) for x in re.findall(r"desync TCP: group=(\d+)", p.log())], [1, 2, 1])
        srv.s.close()

    def test_other_sites_get_bypass_only_after_failure(self):
        extra = ("-At,r,s", "-s1")
        self.assertEqual(self.go("example.com", extra=extra), (HELLO, [5]))
        self.assertEqual(self.go("example.com", drop=1, extra=extra), (HELLO, [5, 6]))


unittest.main(verbosity=2)
