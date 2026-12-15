# Simps SMS SDK · Python

[简体中文](#简体中文) · [English](#english) · [MIT © Simps](https://github.com/simps/sms-sdk/blob/main/LICENSE)

## 简体中文

### 安装

`simps-sms` 正式发布后，在业务项目中执行以下命令。首次发布前请使用下方的本地安装方式。

```sh
python -m pip install simps-sms
```

### 本地安装

需要 Python 3.10+。假设业务项目和 `sms-sdk` 在同一目录下，在业务项目的虚拟环境中执行以下命令。

```sh
python -m pip install ../sms-sdk/python
```

### 查询余额

可选参数 `base_url` 指定 API 根地址，省略时默认使用 `https://api.simps.io/v1`。示例从 `SMS_BASE_URL` 读取覆盖值。请使用服务方提供的 HTTPS 根地址，保留路径前缀，省略接口名。

下例只查询余额。从环境变量读取产品 ID 和原始产品密码。

```python
import os
from simps_sms import Client, SmsError

try:
    client = Client(
        os.environ["SMS_SP_ID"],
        os.environ["SMS_PASSWORD"],
        base_url=os.getenv("SMS_BASE_URL") or "https://api.simps.io/v1",
    )
    result = client.get_balance()
    print(result["data"]["balance"])
except SmsError as exc:
    print(exc.kind, exc.status, exc.code)
```

### 发送短信、拉取状态报告和上行回复

以下是可单独放入 `try` 块的调用。手机号和扩展号使用字符串，`mobiles` 为字符串列表。

```python
one = client.send_single(mobile, content, ext="001", uuid=order_id, reply_id=reply_id)
many = client.send_batch(mobiles, content, ext="001")
reports = client.get_reports()["records"]
replies = client.get_replies()["records"]
```

### 本地解析推送文本

传入推送正文或拉取结果中的 `data`，无需创建客户端。示例混合了四列推送和五列拉取，输出 `0.0075 退订 00018`。

```python
from simps_sms import parse_reports, parse_replies

reports = parse_reports("001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075")
replies = parse_replies("%E9%80%80%E8%AE%A2,12025550147,001,20261215151907|TD,12025550148,00018,,20261215152227")
print(reports[0]["price"], replies[0]["content"], replies[1]["msg_id"])
```

空文本返回空列表。四列上行的 `msg_id` 为空字符串，双向推送额外返回 `reply_id`。任一条格式错误，整批报 `protocol` 错误，消息中包含出错记录的序号。

### 错误处理和网关认证

当 `exc.kind == "batch"` 时，通过 `exc.response["msg_id"]` 和 `exc.response["failed_data"]` 核对失败号码。请勿整批重发。报告和上行只能拉取一次，收到后请立即持久化。所有接口均不自动重试。

可选的 `gateway_auth(method, target, body)` 回调返回网关认证请求头字典。详见[路由、认证与错误处理](https://github.com/simps/sms-sdk#readme)。

---

## English

### Installation

After `simps-sms` is published, run this command in your application. Until then, use the local installation instructions below.

```sh
python -m pip install simps-sms
```

### Local installation

Requires Python 3.10 or later. With your application and `sms-sdk` in sibling directories, activate your application’s virtual environment and run this command in the application directory.

```sh
python -m pip install ../sms-sdk/python
```

### Check the balance

The optional `base_url` parameter sets the API base URL. It defaults to `https://api.simps.io/v1`. The example reads an override from `SMS_BASE_URL`. Use your provider’s HTTPS base URL, including the path prefix and excluding the operation name.

Set `SMS_SP_ID` to your product ID and `SMS_PASSWORD` to the original product password. This example only checks the balance.

```python
import os
from simps_sms import Client, SmsError

try:
    client = Client(
        os.environ["SMS_SP_ID"],
        os.environ["SMS_PASSWORD"],
        base_url=os.getenv("SMS_BASE_URL") or "https://api.simps.io/v1",
    )
    result = client.get_balance()
    print(result["data"]["balance"])
except SmsError as exc:
    print(exc.kind, exc.status, exc.code)
```

### Send messages and fetch delivery reports and replies

Use any of these calls inside the `try` block. Pass phone numbers and extensions as strings. The `mobiles` argument is a list of strings.

```python
one = client.send_single(mobile, content, ext="001", uuid=order_id, reply_id=reply_id)
many = client.send_batch(mobiles, content, ext="001")
reports = client.get_reports()["records"]
replies = client.get_replies()["records"]
```

### Parse callback text locally

Pass the callback body or the `data` field from a pull response. No client is required. The example mixes a four-field callback and a five-field pulled reply and prints `0.0075 退订 00018`.

```python
from simps_sms import parse_reports, parse_replies

reports = parse_reports("001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075")
replies = parse_replies("%E9%80%80%E8%AE%A2,12025550147,001,20261215151907|TD,12025550148,00018,,20261215152227")
print(reports[0]["price"], replies[0]["content"], replies[1]["msg_id"])
```

Empty text returns an empty list. Four-field replies have an empty `msg_id`. Two-way callbacks include a separate `reply_id`. Any malformed record fails the entire batch with a `protocol` error that identifies the record number.

### Error handling and gateway authentication

When `exc.kind == "batch"`, use `exc.response["msg_id"]` and `exc.response["failed_data"]` to identify failed recipients. Do not resend the entire batch. You can fetch each delivery report or inbound reply only once, so persist the records as soon as you receive them. The SDK never retries automatically.

The optional `gateway_auth(method, target, body)` callback returns a dictionary of gateway authentication headers. See [routing, authentication and error handling](https://github.com/simps/sms-sdk/blob/main/README.md#english).

[返回中文版](#简体中文)
