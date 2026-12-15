import base64
import hmac
import json
import math
import re
from collections.abc import Callable, Mapping, Sequence
from http.client import HTTPConnection, HTTPException, HTTPSConnection
from urllib.parse import quote, unquote_plus, urlencode, urlsplit

DEFAULT_BASE_URL = "https://api.simps.io/v1"
GatewayAuth = Callable[[str, str, str], Mapping[str, str]]
_REPORT = ("ext", "msg_id", "mobile", "status", "time", "price")
_REPLY = ("content", "mobile", "msg_id", "ext", "time")
_TIME = re.compile(r"(?:[0-9]{14}|[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2})")


class SmsError(Exception):
    def __init__(self, kind: str, message: str, *, status: int = 0,
                 response: dict | None = None, body: bytes = b""):
        super().__init__(message)
        self.kind = kind
        self.status = status
        self.response = response
        self.code = response.get("code") if response else None
        self.body = body


def _check(value: str, name: str) -> None:
    if not isinstance(value, str) or not value.strip():
        raise SmsError("validation", f"{name} must be a non-empty string")
    try:
        value.encode("utf-8")
    except UnicodeEncodeError:
        raise SmsError("validation", f"Invalid UTF-8 in {name}") from None


def _mobile(value: str) -> None:
    _check(value, "mobile")
    if "," in value:
        raise SmsError("validation", "Expected one mobile per entry")


def _rows(text: str):
    if not isinstance(text, str):
        raise SmsError("protocol", "Expected SMS text")
    text = text.strip("\r\n")
    if text:
        for index, row in enumerate(text.split("|"), 1):
            yield index, row.split(",")


def _bad_record(text: str, index: int) -> SmsError:
    return SmsError("protocol", f"Invalid SMS record {index}", body=text.encode(errors="replace"))


def parse_reports(text: str) -> list[dict[str, str]]:
    """Parse the first six fields of each delivery report, preserving string values."""
    records = []
    for index, values in _rows(text):
        if len(values) < 6 or not all(values[1:6]) or not _TIME.fullmatch(values[4]):
            raise _bad_record(text, index)
        records.append(dict(zip(_REPORT, values)))
    return records


def parse_replies(text: str) -> list[dict[str, str]]:
    """Parse callback and pulled replies, decoding content after splitting records."""
    records = []
    for index, values in _rows(text):
        if len(values) not in (4, 5) or not values[1]:
            raise _bad_record(text, index)
        reply_id = None
        # Two-way callbacks append reply_id after the timestamp.
        if len(values) == 5 and not _TIME.fullmatch(values[4]) and re.fullmatch(r"[0-9]+", values[4]):
            reply_id = values.pop()
        if len(values) == 4:
            values.insert(2, "")
        if not _TIME.fullmatch(values[4]) or re.search(r"%(?![0-9a-fA-F]{2})", values[0]):
            raise _bad_record(text, index)
        try:
            values[0] = unquote_plus(values[0], errors="strict")
        except UnicodeError:
            raise _bad_record(text, index) from None
        record = dict(zip(_REPLY, values))
        if reply_id is not None:
            record["reply_id"] = reply_id
        records.append(record)
    return records


def _parse(response: dict, endpoint: str) -> None:
    if endpoint in ("send-sms-single", "send-sms-batch"):
        msg_id = response.get("msg_id")
        if type(msg_id) not in (int, str) or msg_id == "":
            raise ValueError
        response["msg_id"] = str(msg_id)
        if endpoint == "send-sms-batch":
            if response.get("failed_data") == []:
                response["failed_data"] = {}
            if not isinstance(response.get("failed_data"), dict):
                raise ValueError
        return

    data = response.get("data")
    if endpoint == "balance":
        if not isinstance(data, dict) or not isinstance(data.get("balance"), str) or not data["balance"]:
            raise ValueError
        return

    response["records"] = parse_reports(data) if endpoint == "report" else parse_replies(data)


class Client:
    def __init__(self, sp_id: str, password: str, *, base_url: str = DEFAULT_BASE_URL,
                 timeout: float = 10, gateway_auth: GatewayAuth | None = None):
        _check(sp_id, "sp_id")
        _check(password, "password")
        _check(base_url, "base_url")
        try:
            url = urlsplit(base_url)
            if (url.scheme not in ("https", "http") or not url.hostname
                    or url.username is not None or url.query or url.fragment):
                raise ValueError
            self._port = url.port
        except ValueError:
            raise SmsError("validation", "Invalid base_url") from None
        if not isinstance(timeout, (float, int)) or not math.isfinite(timeout) or timeout <= 0:
            raise SmsError("validation", "Invalid timeout")
        self._sp_id = sp_id
        self._password = password.encode()
        self._url = url
        self._timeout = timeout
        self._gateway_auth = gateway_auth

    def send_single(self, mobile: str, content: str, *, ext: str = "",
                    uuid: str = "", reply_id: str = "") -> dict:
        _mobile(mobile)
        return self._send("send-sms-single", content, mobile=mobile, ext=ext, uuid=uuid, reply_id=reply_id)

    def send_batch(self, mobiles: Sequence[str], content: str, *, ext: str = "") -> dict:
        if not isinstance(mobiles, Sequence) or isinstance(mobiles, str) or not 1 <= len(mobiles) <= 10000:
            raise SmsError("validation", "Expected 1 to 10000 mobiles")
        for mobile in mobiles:
            _mobile(mobile)
        return self._send("send-sms-batch", content, mobiles=",".join(mobiles), ext=ext)

    def get_reports(self) -> dict:
        return self._request("report")

    def get_replies(self) -> dict:
        return self._request("get-reply")

    def get_balance(self) -> dict:
        return self._request("balance")

    def _send(self, endpoint: str, content: str, **fields: str) -> dict:
        _check(content, "content")
        fields["content"] = content.strip(" \t\n\r\0\v")  # Same trim as the upstream before signing.
        for key, value in fields.items():
            if value != "":
                _check(value, key)
        if not fields["content"]:
            raise SmsError("validation", "Empty content")
        return self._request(endpoint, {k: v for k, v in fields.items() if v != ""})

    def _request(self, endpoint: str, params: dict | None = None) -> dict:
        method = "GET" if params is None else "POST"
        params = {"sp_id": self._sp_id, **(params or {})}
        query = urlencode(sorted(params.items()), quote_via=quote)
        # The upstream applies Base64 to the hex digest, not the binary digest.
        digest = hmac.new(self._password, f"{method}&%2F&{query}".encode(), "sha1").hexdigest()
        params["signature"] = base64.b64encode(digest.encode()).decode()

        target = self._url.path.rstrip("/") + "/" + endpoint
        headers = {"Accept": "application/json"}
        body = ""
        if method == "POST":
            headers["Content-Type"] = "application/json"
            body = json.dumps(params, ensure_ascii=False, separators=(",", ":"))
        else:
            target += "?" + urlencode(params)
        if self._gateway_auth:
            try:
                headers.update(self._gateway_auth(method, target, body))
            except Exception:
                raise SmsError("auth", "Gateway authentication failed") from None

        # A fresh HTTP/1.1 connection avoids implicit retries of destructive GETs.
        connection = HTTPSConnection if self._url.scheme == "https" else HTTPConnection
        conn = connection(self._url.hostname, self._port, timeout=self._timeout)
        try:
            conn.request(method, target, body.encode() if body else None, headers)
            result = conn.getresponse()
            status, raw = result.status, result.read()
        except (OSError, HTTPException, ValueError, TypeError, OverflowError):
            raise SmsError("transport", "SMS request failed") from None
        finally:
            conn.close()

        try:
            response = json.loads(raw.decode("utf-8"))
        except (ValueError, RecursionError):
            response = None
        if not isinstance(response, dict):
            response = None
        error = dict(status=status, response=response, body=raw)
        if not 200 <= status < 300:
            raise SmsError("http", f"HTTP {status}", **error)
        code = response.get("code") if response else None
        if type(code) is not int and not (isinstance(code, str) and re.fullmatch(r"0|-?[1-9][0-9]*", code)):
            raise SmsError("protocol", "Invalid SMS response code", **error)
        if code not in (0, "0"):
            raise SmsError("business", response.get("msg") or f"SMS error {code}", **error)
        try:
            _parse(response, endpoint)
        except SmsError as exc:
            raise SmsError(exc.kind, str(exc), **error) from None
        except ValueError:
            raise SmsError("protocol", "Invalid SMS response data", **error) from None
        if endpoint == "send-sms-batch" and response["failed_data"]:
            raise SmsError("batch", "One or more recipients failed", **error)
        return response
