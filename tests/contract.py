"""Exercise all five clients against one loopback gateway. Maven may fetch dependencies."""

import base64
import hashlib
import hmac
import json
import os
from pathlib import Path
import subprocess
import sys
import threading
import time
from collections import Counter
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qsl, quote, urlencode, urlsplit

ROOT = Path(__file__).resolve().parents[1]
COMMANDS = {
    "java": ["mvn", "-B", "-ntp", "-q", "-f", "java/pom.xml", "test"],
    "go": ["go", "test", "-count=1", "./..."],
    "php": ["php", "tests/php.php"],
    "nodejs": ["node", "tests/nodejs.mjs"],
    "python": [sys.executable, "tests/python_sdk.py"],
}

# Parameters here are the exact wire representation expected by the SMS service.
SINGLE = dict(mobile="15500000001", content="验证码 123 +&/?!'()*~%", ext="001", uuid="u-1", reply_id="007")
BATCH = dict(mobiles="15500000001,15500000002", content="hello", ext="0")
REPORTS = "001,17,15500000001,DELIVRD,2026-10-12 01:02:03,0.20|,18,15500000002,FAILED,2026-10-12 01:03:04,0.10,extra"
REPLIES = "%E9%80%80%E8%AE%A2+%2B%2C%7C,15500000001,001,20261012010203|TD,15500000002,18,,20261012010304"


def ok(**data):
    return {"code": 0, "msg": "success", **data}


# name -> endpoint, HTTP status, payload
CASES = {
    "single": ("send-sms-single", 200, ok(msg_id=17)),
    "batch": ("send-sms-batch", 200, ok(msg_id="018", failed_data={})),
    "batch-array": ("send-sms-batch", 200, ok(msg_id=19, failed_data=[])),
    "max-batch": ("send-sms-batch", 200, ok(msg_id="9007199254740993", failed_data={})),
    "reports": ("report", 200, ok(data=REPORTS, hash="abc")),
    "replies": ("get-reply", 200, ok(data=REPLIES, hash="def")),
    "empty": ("report", 200, ok(data="")),
    "balance": ("balance", 200, ok(code="0", data={"balance": "99999.80", "num": "42"})),
    "partial": ("send-sms-batch", 200, ok(msg_id=20, failed_data={"15500000002": "WL:CWHM"})),
    "blocked": ("send-sms-single", 200, {"code": -1, "msg": "blocked", "data": "WL:NMLJ"}),
    "redirect": ("send-sms-single", 307, b"redirect"),
    "http": ("balance", 503, {"code": 10000, "msg": "unavailable"}),
    "html": ("balance", 200, b"<html>not JSON</html>"),
    "no-code": ("balance", 200, {"data": {"balance": "1.00"}}),
    "bad-row": ("get-reply", 200, ok(data="partial,row")),
    "bad-encoding": ("get-reply", 200, ok(data="bad%2,15500000001,17,001,20261012010203")),
    "disconnect": ("report", 0, b""),
    "timeout": ("send-sms-single", 200, ok(msg_id=21)),
}


class Gateway(BaseHTTPRequestHandler):
    def log_message(self, *args):
        pass

    def check_request(self, name, endpoint):
        url = urlsplit(self.path)
        assert url.path == "/v1/" + endpoint, self.path
        post = endpoint in ("send-sms-single", "send-sms-batch")
        assert self.command == ("POST" if post else "GET")
        body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
        if name == "max-batch":
            # Verify the default client needs no gateway header or signing callback.
            assert not any(key.lower().startswith("x-") for key in self.headers)
            assert "Authorization" not in self.headers
        else:
            signed = (self.command + "\n" + self.path + "\n").encode() + body
            assert self.headers["X-Test-Signature"] == hashlib.sha256(signed).hexdigest()
        assert self.headers["Accept"] == "application/json"
        assert not self.headers.get("Expect")
        if post:
            assert self.headers.get_content_type() == "application/json"
            assert not url.query
            params = json.loads(body)
        else:
            assert not body
            params = dict(parse_qsl(url.query, strict_parsing=True))
        actual = params.pop("signature")
        expected = {"sp_id": "001234"}
        if name == "max-batch":
            expected.update(mobiles=",".join(["15500000001"] * 10000), content="hello")
        elif post:
            expected.update(SINGLE if endpoint == "send-sms-single" else BATCH)
        assert params == expected, str(params)[:300]
        query = urlencode(sorted(expected.items()), quote_via=quote)
        canonical = f"{self.command}&%2F&{query}".encode()
        digest = hmac.new(b"test-password", canonical, "sha1").hexdigest()
        assert actual == base64.b64encode(digest.encode()).decode(), actual

    def do_GET(self):
        name = self.headers.get("X-Test-Case", "max-batch")
        self.server.calls[name] += 1
        try:
            endpoint, status, payload = CASES[name]
            self.check_request(name, endpoint)
        except Exception as exc:
            self.server.errors.append((name, repr(exc)))
            self.send_error(400)
            return
        if name == "disconnect":
            self.close_connection = True
            return
        if name == "timeout":
            time.sleep(0.8)
        if not isinstance(payload, bytes):
            payload = json.dumps(payload).encode()
        self.send_response(status)
        if status == 307:
            self.send_header("Location", "/v1/send-sms-single")
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(payload)))
        try:
            self.end_headers()
            self.wfile.write(payload)
        except (BrokenPipeError, ConnectionResetError):
            pass

    do_POST = do_GET


def test(language):
    timeout = 300 if language == "java" else 120
    if "--parsers" in sys.argv:
        flags = {"go": ["-run", "^TestParseText$"], "java": ["-Dtest=ClientTest#parsers"]}
        command = COMMANDS[language] + flags.get(language, ["--parsers"])
        result = subprocess.run(command, cwd=ROOT / "go" if language == "go" else ROOT,
                                env=dict(os.environ, PYTHONPATH=str(ROOT / "python")), timeout=timeout)
        if not result.returncode:
            print(f"{language}: parser tests passed", flush=True)
        return result.returncode == 0
    with ThreadingHTTPServer(("127.0.0.1", 0), Gateway) as gateway:
        gateway.calls = Counter()
        gateway.errors = []
        threading.Thread(target=gateway.serve_forever, daemon=True).start()
        env = dict(os.environ, SMS_TEST_URL=f"http://127.0.0.1:{gateway.server_port}/v1/",
                   PYTHONPATH=str(ROOT / "python"), NO_PROXY="127.0.0.1")
        try:
            result = subprocess.run(COMMANDS[language], cwd=ROOT / "go" if language == "go" else ROOT,
                                    env=env, timeout=timeout)
        finally:
            gateway.shutdown()
        expected = Counter(CASES.keys())
        if result.returncode or gateway.errors or gateway.calls != expected:
            print(language, "failed:", gateway.errors, "missing:", expected - gateway.calls,
                  "extra:", gateway.calls - expected, flush=True)
            return False
        print(f"{language}: {len(CASES)} gateway cases passed, one request each", flush=True)
        return True


if __name__ == "__main__":
    languages = [arg for arg in sys.argv[1:] if arg != "--parsers"]
    results = [test(language) for language in languages or COMMANDS]
    sys.exit(0 if all(results) else 1)
