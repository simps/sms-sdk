import hashlib
import json
import os
from pathlib import Path
import sys
from simps_sms import Client, SmsError, parse_reports, parse_replies


def client(case):
    def auth(method, target, body):
        if case == "auth":
            raise RuntimeError("secret")
        digest = hashlib.sha256(f"{method}\n{target}\n{body}".encode()).hexdigest()
        return {"X-Test-Case": case, "X-Test-Signature": digest}

    return Client("001234", "test-password", base_url=BASE_URL,
                  timeout=0.2 if case == "timeout" else 5, gateway_auth=auth)


def single(case):
    return client(case).send_single("15500000001", " 验证码 123 +&/?!'()*~% ", ext="001", uuid="u-1", reply_id="007")


def batch(case):
    return client(case).send_batch(["15500000001", "15500000002"], "hello", ext="0")


def fails(kind, action):
    try:
        action()
    except SmsError as exc:
        assert exc.kind == kind and "secret" not in str(exc), exc
        return exc
    raise AssertionError(f"Expected {kind}")


fixtures = Path(__file__).resolve().parents[1] / "go/testdata/parsers.json"
for case in json.loads(fixtures.read_text(encoding="utf-8")):
    parse = parse_reports if case["type"] == "reports" else parse_replies
    if "error" in case:
        exc = fails("protocol", lambda: parse(case["text"]))
        assert exc.body == case["text"].encode() and str(exc).endswith(str(case["error"]))
    else:
        assert parse(case["text"]) == case["records"]
if "--parsers" in sys.argv:
    sys.exit(0)

BASE_URL = os.environ["SMS_TEST_URL"]
assert BASE_URL.startswith("http://127.0.0.1:")
assert single("single")["msg_id"] == "17"
assert batch("batch")["msg_id"] == "018"
assert batch("batch-array")["failed_data"] == {}
plain = Client("001234", "test-password", base_url=BASE_URL)
assert plain.send_batch(["15500000001"] * 10000, "hello")["msg_id"] == "9007199254740993"
reports = client("reports").get_reports()
assert reports["hash"] == "abc" and reports["data"].endswith(",extra")
assert reports["records"][0]["price"] == "0.20" and reports["records"][1]["status"] == "FAILED"
replies = client("replies").get_replies()["records"]
assert replies[0]["content"] == "退订 +,|" and replies[1]["msg_id"] == "18"
assert client("empty").get_reports()["records"] == []
assert client("balance").get_balance()["data"]["balance"] == "99999.80"

partial = fails("batch", lambda: batch("partial"))
assert partial.response["msg_id"] == "20" and partial.response["failed_data"]["15500000002"] == "WL:CWHM"
blocked = fails("business", lambda: single("blocked"))
assert blocked.code == -1 and blocked.response["data"] == "WL:NMLJ"
assert fails("http", lambda: single("redirect")).status == 307
assert fails("http", client("http").get_balance).status == 503
fails("protocol", client("html").get_balance)
fails("protocol", client("no-code").get_balance)
assert fails("protocol", client("bad-row").get_replies).response["data"] == "partial,row"
fails("protocol", client("bad-encoding").get_replies)
fails("transport", client("disconnect").get_reports)
fails("transport", lambda: single("timeout"))
fails("auth", client("auth").get_balance)
for mobiles in ([], ["1,2"], ["1"] * 10001, [""]):
    fails("validation", lambda: client("invalid").send_batch(mobiles, "hello"))
