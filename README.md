# Simps SMS SDK

[简体中文](#简体中文) · [English](#english)

## 简体中文

五个独立的客户端共用同一份接口约定和本地测试。默认网关为 `https://api.simps.io/v1`。每次调用最多发起一次请求，不重试、不跟随重定向、不自动拆批。

| 客户端和安装示例 | 运行环境 | 包名 |
| --- | --- | --- |
| [Go](go/README.md) | Go 1.21+ | `github.com/simps/sms-sdk/go` |
| [Java](java/README.md) | Java 8+ | `io.simps:sms-sdk` |
| [PHP](php/README.md) | PHP 8.1+、ext-curl | `simps/sms-sdk` |
| [Node.js](nodejs/README.md) | Node.js 18+，附 TypeScript 声明 | `simps-sms-sdk` |
| [Python](python/README.md) | Python 3.10+ | `simps-sms` |

各包可独立安装。各语言文档包含发布后的安装命令和本地接入示例。示例可通过环境变量 `SMS_BASE_URL` 覆盖默认网关。请使用服务方提供的可用 HTTPS 根地址，包含路径前缀（例如 `/v1`），不要拼接接口名。

五个 SDK 均使用 [MIT 许可证](LICENSE)，版权归 Simps 所有。许可证适用于 SDK 源码，短信服务仍需单独开通。维护者请参阅[发布指南](RELEASING.md)。

### 接口和路由

| 业务 | 网关请求 | Go | Java / PHP / Node.js | Python |
| --- | --- | --- | --- | --- |
| 单条发送 | `POST /v1/send-sms-single` | `SendSingle` | `sendSingle` | `send_single` |
| 批量发送 | `POST /v1/send-sms-batch` | `SendBatch` | `sendBatch` | `send_batch` |
| 拉取状态报告 | `GET /v1/report` | `GetReports` | `getReports` | `get_reports` |
| 拉取用户上行 | `GET /v1/get-reply` | `GetReplies` | `getReplies` | `get_replies` |
| 查询余额 | `GET /v1/balance` | `GetBalance` | `getBalance` | `get_balance` |

SDK 发送短信时使用 UTF-8 JSON，三项查询使用 GET 查询参数。默认假设网关将 `/v1/*` 转发到上游 `/api/*`。如果网关保留 `/api`，可把客户端的根地址设为 `https://api.simps.io/v1/api`。SDK 不会回退到上游地址。

#### 发送和核对结果

- 手机号、产品 ID、扩展号和消息 ID 使用字符串。单条发送支持 `ext`、`uuid`、`reply_id`。批量发送接受 1 至 10,000 个号码和同一条内容，可传 `ext`。SDK 会将号码列表拼成逗号分隔的 `mobiles` 字符串。
- 发送成功返回 `msg_id`。`code=0` 表示已受理，可能仍在审核。实际送达状态以报告为准，批量发送用 `msg_id` 和手机号共同匹配。
- **批量发送中有号码失败，SDK 就会报错。** 若 `failed_data` 非空，错误类型为 `batch`，从错误的 `response` 读取 `msg_id` 和各号码的失败原因。其余号码可能已受理，请勿整批重发。
- **状态报告和上行回复每条只能拉取一次。** 收到后先持久化，再处理业务。`records` 为空列表表示当前没有记录。原始 `data` 和服务端提供的 `hash` 会保留，便于核对。SDK 不自动轮询。
- 余额 `data.balance`、单价 `price` 保留十进制字符串，时间使用服务端原值。上行内容已做一次 URL 解码。

| 记录 | `records` 的字段 |
| --- | --- |
| 状态报告 | `ext`、`msg_id`、`mobile`、`status`、`time`、`price` |
| 用户上行 | `content`、`mobile`、`msg_id`、`ext`、`time`，双向推送另有 `reply_id` |

### 解析状态报告和上行回复

直接传入推送的 UTF-8 请求正文，或拉取结果中的 `data` 字符串。解析在本地完成，无需凭据。拉取接口已用同一套方法生成 `records`，可以直接读取。

| SDK | 状态报告 | 用户上行 |
| --- | --- | --- |
| Go | `sms.ParseReports(text)` | `sms.ParseReplies(text)` |
| Java | `Client.parseReports(text)` | `Client.parseReplies(text)` |
| PHP | `Client::parseReports($text)` | `Client::parseReplies($text)` |
| Node.js | `parseReports(text)` | `parseReplies(text)` |
| Python | `parse_reports(text)` | `parse_replies(text)` |

多条记录用 `|` 分隔，字段用英文逗号分隔。状态报告读取前六列，忽略后续扩展列。上行回复逐条识别以下格式，拆分后只对内容做一次 URL 解码。

- 四列推送为 `content,mobile,ext,time`，返回的 `msg_id` 为空字符串。
- 五列拉取为 `content,mobile,msg_id,ext,time`。
- 双向推送为 `content,mobile,ext,time,reply_id`，返回的 `msg_id` 为空字符串。五列的最后一列符合时间格式时优先按拉取处理。

时间支持 `YYYYMMDDHHmmss` 和 `YYYY-MM-DD HH:mm:ss`，按原样返回。空文本返回空列表。任一条记录格式错误，整批返回 `protocol` 错误，错误消息标明从 1 开始的记录序号，不返回部分结果。

### 认证和配置

客户端接收产品 `sp_id` 和原始产品密码。密码仅用于本地计算上游 `signature`。发送前按服务端规则去掉内容首尾的空白，参数按键排序并按 RFC 3986 编码，再对 `HTTP方法&%2F&查询串` 计算 HMAC-SHA1，取小写十六进制摘要文本进行 Base64 编码。请从安全配置读取密码，避免记录完整查询串、短信内容或原始响应。

独立网关认证通过可选回调预留。回调接收 `(method, target, body)`，返回需要追加的请求头。`target` 是含查询串的实际请求路径，`body` 是最终 UTF-8 JSON 文本，GET 时为空字符串。请按网关约定使用这三个值生成签名，避免重新序列化请求体。默认不添加任何网关认证头，未假定 API Key 的头名或算法。

| 配置 | Go | Java / PHP | Node.js | Python |
| --- | --- | --- | --- | --- |
| 根地址 | `BaseURL` | `baseUrl` | `baseUrl` | `base_url` |
| 超时，默认 10 秒 | `Timeout`，`time.Duration` | `timeoutMs`，毫秒 | `timeoutMs`，毫秒 | `timeout`，秒，套接字超时 |
| 网关认证回调 | `GatewayAuth` | `gatewayAuth` | `gatewayAuth` | `gateway_auth` |

### 错误处理

Go 返回 `*sms.Error`，Java 和 PHP 抛出 `SmsException`，Node.js 的 Promise 以 `SmsError` 拒绝，Python 抛出 `SmsError`。按 `kind` 判断错误类别，`status` 是 HTTP 状态，`code` 是上游业务码，`response` 是可解析的响应，`body` 保存收到的原始响应体。Go 字段首字母大写，Java 通过 `getKind()` 等 getter 读取各字段，PHP 通过 `getCode()` 读取业务码。

| `kind` | 含义 |
| --- | --- |
| `validation` | 本地参数校验失败 |
| `auth` | 网关认证回调失败 |
| `transport` | 超时、断连等网络错误，业务处理结果可能未知 |
| `http` | HTTP 状态不在 2xx 范围内，包括重定向 |
| `protocol` | 响应格式异常，拉取接口应保留原文以便核对 |
| `business` | 上游 `code` 非零，可从 `response.data` 读取拦截原因 |
| `batch` | 批量请求中存在失败号码，即使上游 `code` 为零 |

### 本地验证

Java 测试需要 JDK 和 Maven，首次运行需下载依赖。执行 `python3 tests/contract.py --parsers` 可以离线验证五种语言的文本解析，无需启动本地服务器。

在仓库根目录执行 `python3 tests/contract.py`，也可指定语言，例如 `python3 tests/contract.py php nodejs`。只需安装 Python 和被测语言的运行环境。测试在 `127.0.0.1` 使用临时端口和虚构凭据，检查签名、请求内容、一次性拉取、部分失败、超时、断连及请求次数，不调用真实短信网关。

---

## English

The Go, Java, PHP, Node.js and Python clients share the same API and test suite. The default gateway is `https://api.simps.io/v1`. Each call makes at most one request. The SDK never retries, follows redirects or splits a batch automatically.

| Installation and examples | Requirements | Package |
| --- | --- | --- |
| [Go](go/README.md#english) | Go 1.21+ | `github.com/simps/sms-sdk/go` |
| [Java](java/README.md#english) | Java 8+ | `io.simps:sms-sdk` |
| [PHP](php/README.md#english) | PHP 8.1+ with ext-curl | `simps/sms-sdk` |
| [Node.js](nodejs/README.md#english) | Node.js 18+, TypeScript declarations included | `simps-sms-sdk` |
| [Python](python/README.md#english) | Python 3.10+ | `simps-sms` |

Each guide covers installation from a published package and from a local checkout. You only need the runtime for your chosen client. The examples read `SMS_BASE_URL` to override the default gateway. Use the working HTTPS base URL supplied by your provider. Include its path prefix (such as `/v1`) and omit the operation name.

All five SDKs are copyright Simps and distributed under the [MIT License](LICENSE). Access to the SMS service requires a separate account. Maintainers can follow the [release guide](RELEASING.md#english).

### Methods and routes

| Operation | Gateway request | Go | Java / PHP / Node.js | Python |
| --- | --- | --- | --- | --- |
| Send to one recipient | `POST /v1/send-sms-single` | `SendSingle` | `sendSingle` | `send_single` |
| Send a batch | `POST /v1/send-sms-batch` | `SendBatch` | `sendBatch` | `send_batch` |
| Fetch delivery reports | `GET /v1/report` | `GetReports` | `getReports` | `get_reports` |
| Fetch inbound replies | `GET /v1/get-reply` | `GetReplies` | `getReplies` | `get_replies` |
| Check the balance | `GET /v1/balance` | `GetBalance` | `getBalance` | `get_balance` |

The SDK sends UTF-8 JSON for both POST requests and uses query parameters for all three GET requests.

The default configuration assumes the gateway forwards `/v1/*` to `/api/*` upstream. If the gateway keeps the `/api` prefix, set the base URL to `https://api.simps.io/v1/api`. The SDK never falls back to a direct upstream connection.

#### Sending and tracking messages

- Use strings for phone numbers, product IDs, extensions and message IDs. Single sends accept optional `ext`, `uuid` and `reply_id` fields. A batch sends the same content to 1–10,000 recipients and accepts an optional `ext`. The SDK joins the numbers into a comma-separated `mobiles` string.
- A successful submission returns a `msg_id`. A response with `code=0` means the service accepted the submission. A message may still be under review. Check delivery reports for the final status. For batches, match each report by both `msg_id` and phone number.
- **A batch can fail for individual recipients.** When `failed_data` is nonempty, the SDK reports a `batch` error. Read `msg_id` and the per-recipient failure reasons from the error’s `response`. Other recipients may already have been accepted, so do not resend the entire batch.
- **You can fetch each delivery report or inbound reply only once.** Save the records before processing them. An empty `records` list means no records are available. The SDK preserves the original `data` and any server-provided `hash`. It does not poll automatically.
- The SDK keeps the balance (`data.balance`) and unit price (`price`) as decimal strings, preserves server timestamps and URL-decodes reply content once.

| Record type | Fields in each entry of `records` |
| --- | --- |
| Delivery report | `ext`, `msg_id`, `mobile`, `status`, `time`, `price` |
| Inbound reply | `content`, `mobile`, `msg_id`, `ext`, `time`, plus `reply_id` for two-way callbacks |

### Parse delivery reports and inbound replies

Pass the UTF-8 callback body or the `data` string from a pull response. Parsing runs locally without credentials. The fetch methods already use these parsers to populate `records`, so you can use those records directly.

| SDK | Delivery reports | Inbound replies |
| --- | --- | --- |
| Go | `sms.ParseReports(text)` | `sms.ParseReplies(text)` |
| Java | `Client.parseReports(text)` | `Client.parseReplies(text)` |
| PHP | `Client::parseReports($text)` | `Client::parseReplies($text)` |
| Node.js | `parseReports(text)` | `parseReplies(text)` |
| Python | `parse_reports(text)` | `parse_replies(text)` |

A pipe (`|`) separates records and a comma separates fields. Delivery reports use the first six columns and ignore trailing extensions. The reply parser detects the format of each record and URL-decodes the content once after splitting the fields.

- Four-field callbacks use `content,mobile,ext,time`. The returned `msg_id` is an empty string.
- Five-field pull responses use `content,mobile,msg_id,ext,time`.
- Two-way callbacks use `content,mobile,ext,time,reply_id`. The returned `msg_id` is an empty string. If the fifth field matches a timestamp, the pull format takes precedence.

The parsers accept `YYYYMMDDHHmmss` and `YYYY-MM-DD HH:mm:ss` and preserve the original timestamp. Empty text returns an empty list. A malformed record fails the whole batch with a `protocol` error that includes the one-based record number. No partial results are returned.

### Authentication and configuration

Supply the product ID (`sp_id`) and the original product password. The SDK uses the password locally to compute the upstream `signature`. Before signing, it trims whitespace from both ends of the message as the server does, sorts the parameters by key and encodes them according to RFC 3986. It computes HMAC-SHA1 over `HTTP_METHOD&%2F&QUERY_STRING` and Base64-encodes the lowercase hexadecimal digest. Load the password from secure configuration. Avoid logging full query strings, message content or raw responses.

An optional callback lets you add separate gateway authentication. It receives `(method, target, body)` and returns additional request headers. The `target` is the actual request path including the query string. The `body` is the final UTF-8 JSON text or an empty string for GET. Use these values directly when signing the request to avoid changing the serialized body. By default the SDK adds no gateway authentication headers. The API key header name and signing algorithm are left to the gateway.

| Setting | Go | Java / PHP | Node.js | Python |
| --- | --- | --- | --- | --- |
| Base URL | `BaseURL` | `baseUrl` | `baseUrl` | `base_url` |
| Timeout, 10 seconds by default | `Timeout` as `time.Duration` | `timeoutMs` in milliseconds | `timeoutMs` in milliseconds | `timeout` in seconds, per socket operation |
| Gateway authentication callback | `GatewayAuth` | `gatewayAuth` | `gatewayAuth` | `gateway_auth` |

### Error handling

Go returns `*sms.Error`, Java and PHP throw `SmsException`, Node.js rejects the promise with `SmsError`, and Python raises `SmsError`.

Use `kind` to identify the error category. The `status` field holds the HTTP status, `code` holds the upstream business code, `response` contains the parsed response when available, and `body` holds the raw response body. Go capitalizes field names. Java exposes getters such as `getKind()`. In PHP, use `getCode()` for the business code.

| `kind` | Meaning |
| --- | --- |
| `validation` | An input failed local validation. |
| `auth` | The gateway authentication callback failed. |
| `transport` | A timeout, disconnect or other network error occurred. The outcome may be unknown. |
| `http` | The HTTP status was outside the 2xx range, including redirects. |
| `protocol` | The response had an unexpected format. Save the raw body for reconciliation, especially for one-time fetches. |
| `business` | The upstream `code` was nonzero. Check `response.data` for a rejection reason. |
| `batch` | One or more recipients failed, even though the upstream `code` was zero. |

### Local tests

Java tests require a JDK and Maven. The first run downloads dependencies. Run `python3 tests/contract.py --parsers` to test all five parsers offline without starting a local server.

Run `python3 tests/contract.py` from the repository root to test all clients. To select clients, run a command such as `python3 tests/contract.py php nodejs`. You need Python and the runtimes for the selected clients. The tests use dummy credentials and a temporary port on `127.0.0.1`. They check signatures, request contents, one-time retrieval, partial failures, timeouts, disconnects and request counts without contacting the live gateway.

[返回中文版](#简体中文)
