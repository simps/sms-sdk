# Simps SMS SDK · Node.js

[简体中文](#简体中文) · [English](#english) · [MIT © Simps](https://github.com/simps/sms-sdk/blob/main/LICENSE)

## 简体中文

### 安装

`@simps/sms-sdk` 正式发布后，在业务项目中执行以下命令。首次发布前请使用下方的本地安装方式。

```sh
npm install @simps/sms-sdk
```

### 本地安装

需要 Node.js 18+，支持 CommonJS、ES Modules 和 TypeScript。假设业务项目和 `sms-sdk` 在同一目录下，在业务项目中执行以下命令。

```sh
npm install ../sms-sdk/nodejs
```

### 查询余额

可选参数 `baseUrl` 指定 API 根地址，省略时默认使用 `https://api.simps.io/v1`。示例从 `SMS_BASE_URL` 读取覆盖值。请使用服务方提供的 HTTPS 根地址，保留路径前缀，省略接口名。

下例使用 ES Modules，只查询余额。从环境变量读取产品 ID 和原始产品密码。

```js
import { Client, SmsError } from '@simps/sms-sdk';

try {
  const client = new Client({
    spId: process.env.SMS_SP_ID,
    password: process.env.SMS_PASSWORD,
    baseUrl: process.env.SMS_BASE_URL || undefined,
  });
  const result = await client.getBalance();
  console.log(result.data.balance);
} catch (err) {
  if (!(err instanceof SmsError)) throw err;
  console.error(err.kind, err.status, err.code);
}
```

### 发送短信、拉取状态报告和上行回复

CommonJS 项目可用 `const { Client, SmsError } = require('@simps/sms-sdk')`。以下是可单独放入 `try` 块的调用。手机号和扩展号使用字符串，`mobiles` 为字符串数组。

```js
const one = await client.sendSingle(mobile, content, { ext: '001', uuid: orderId, replyId });
const many = await client.sendBatch(mobiles, content, { ext: '001' });
const reports = (await client.getReports()).records;
const replies = (await client.getReplies()).records;
```

### 本地解析推送文本

传入推送正文或拉取结果中的 `data`，无需创建客户端。示例混合了四列推送和五列拉取，输出 `0.0075 退订 00018`。

```js
import { parseReports, parseReplies } from '@simps/sms-sdk';

const reports = parseReports('001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075');
const replies = parseReplies('%E9%80%80%E8%AE%A2,12025550147,001,20261215151907|TD,12025550148,00018,,20261215152227');
console.log(reports[0].price, replies[0].content, replies[1].msg_id);
```

空文本返回空列表。四列上行的 `msg_id` 为空字符串，双向推送额外返回 `reply_id`。任一条格式错误，整批报 `protocol` 错误，消息中包含出错记录的序号。

### 错误处理和网关认证

当 `err.kind === 'batch'` 时，通过 `err.response.msg_id` 和 `err.response.failed_data` 核对失败号码。请勿整批重发。报告和上行只能拉取一次，收到后请立即持久化。所有接口均不自动重试。

可选的 `gatewayAuth(method, target, body)` 回调返回网关认证请求头对象，支持异步函数。详见[路由、认证与错误处理](https://github.com/simps/sms-sdk#readme)。

---

## English

### Installation

After `@simps/sms-sdk` is published, run this command in your application. Until then, use the local installation instructions below.

```sh
npm install @simps/sms-sdk
```

### Local installation

Requires Node.js 18 or later. The package supports CommonJS and ES modules and includes TypeScript declarations. With your application and `sms-sdk` in sibling directories, run this command in your application directory.

```sh
npm install ../sms-sdk/nodejs
```

### Check the balance

The optional `baseUrl` parameter sets the API base URL. It defaults to `https://api.simps.io/v1`. The example reads an override from `SMS_BASE_URL`. Use your provider’s HTTPS base URL, including the path prefix and excluding the operation name.

Set `SMS_SP_ID` to your product ID and `SMS_PASSWORD` to the original product password. This ES module example only checks the balance.

```js
import { Client, SmsError } from '@simps/sms-sdk';

try {
  const client = new Client({
    spId: process.env.SMS_SP_ID,
    password: process.env.SMS_PASSWORD,
    baseUrl: process.env.SMS_BASE_URL || undefined,
  });
  const result = await client.getBalance();
  console.log(result.data.balance);
} catch (err) {
  if (!(err instanceof SmsError)) throw err;
  console.error(err.kind, err.status, err.code);
}
```

### Send messages and fetch delivery reports and replies

For CommonJS, use `const { Client, SmsError } = require('@simps/sms-sdk')`. Use any of the following calls inside the `try` block. Pass phone numbers and extensions as strings. The `mobiles` argument is an array of strings.

```js
const one = await client.sendSingle(mobile, content, { ext: '001', uuid: orderId, replyId });
const many = await client.sendBatch(mobiles, content, { ext: '001' });
const reports = (await client.getReports()).records;
const replies = (await client.getReplies()).records;
```

### Parse callback text locally

Pass the callback body or the `data` field from a pull response. No client is required. The example mixes a four-field callback and a five-field pulled reply and prints `0.0075 退订 00018`.

```js
import { parseReports, parseReplies } from '@simps/sms-sdk';

const reports = parseReports('001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075');
const replies = parseReplies('%E9%80%80%E8%AE%A2,12025550147,001,20261215151907|TD,12025550148,00018,,20261215152227');
console.log(reports[0].price, replies[0].content, replies[1].msg_id);
```

Empty text returns an empty list. Four-field replies have an empty `msg_id`. Two-way callbacks include a separate `reply_id`. Any malformed record fails the entire batch with a `protocol` error that identifies the record number.

### Error handling and gateway authentication

When `err.kind === 'batch'`, use `err.response.msg_id` and `err.response.failed_data` to identify failed recipients. Do not resend the entire batch. You can fetch each delivery report or inbound reply only once, so persist the records as soon as you receive them. The SDK never retries automatically.

The optional `gatewayAuth(method, target, body)` callback returns an object containing the gateway authentication headers. It can be asynchronous. See [routing, authentication and error handling](https://github.com/simps/sms-sdk/blob/main/README.md#english).

[返回中文版](#简体中文)
