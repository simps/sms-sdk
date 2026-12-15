# Simps SMS SDK · PHP

[简体中文](#简体中文) · [English](#english) · [MIT © Simps](https://github.com/simps/sms-sdk/blob/main/LICENSE)

## 简体中文

### 安装

`simps/sms-sdk` 正式发布后，在业务项目中执行以下命令。首次发布前请使用下方的本地安装方式。

```sh
composer require simps/sms-sdk
```

### 本地安装

需要 PHP 8.1+ 和 ext-curl。假设业务项目和 `sms-sdk` 在同一目录下，在业务项目中通过 Composer 本地路径仓库安装。

```sh
composer config repositories.simps-sms path ../sms-sdk
composer require 'simps/sms-sdk:@dev'
```

### 查询余额

可选参数 `baseUrl` 指定 API 根地址，省略时默认使用 `https://api.simps.io/v1`。示例从 `SMS_BASE_URL` 读取覆盖值。请使用服务方提供的 HTTPS 根地址，保留路径前缀，省略接口名。

下例只查询余额。从环境变量读取产品 ID 和原始产品密码。

```php
<?php

use Simps\Sms\Client;
use Simps\Sms\SmsException;

require __DIR__ . '/vendor/autoload.php';

try {
    $client = new Client(
        (string) getenv('SMS_SP_ID'),
        (string) getenv('SMS_PASSWORD'),
        baseUrl: getenv('SMS_BASE_URL') ?: Client::BASE_URL,
    );
    $result = $client->getBalance();
    echo $result['data']['balance'], PHP_EOL;
} catch (SmsException $e) {
    error_log(sprintf('kind=%s status=%d code=%d', $e->kind, $e->status, $e->getCode()));
}
```

### 发送短信、拉取状态报告和上行回复

以下是可单独放入 `try` 块的调用。手机号和扩展号使用字符串，`$mobiles` 为字符串列表。

```php
$one = $client->sendSingle($mobile, $content, ext: '001', uuid: $orderId, replyId: $replyId);
$many = $client->sendBatch($mobiles, $content, ext: '001');
$reports = $client->getReports()['records'];
$replies = $client->getReplies()['records'];
```

### 本地解析推送文本

传入推送正文或拉取结果中的 `data`，无需创建客户端。示例混合了四列推送和五列拉取，输出 `0.0075 退订 00018`。

```php
use Simps\Sms\Client;

$reports = Client::parseReports('001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075');
$replies = Client::parseReplies('%E9%80%80%E8%AE%A2,12025550147,001,20261215151907|TD,12025550148,00018,,20261215152227');
echo $reports[0]['price'], ' ', $replies[0]['content'], ' ', $replies[1]['msg_id'];
```

空文本返回空列表。四列上行的 `msg_id` 为空字符串，双向推送额外返回 `reply_id`。任一条格式错误，整批报 `protocol` 错误，消息中包含出错记录的序号。

### 错误处理和网关认证

当 `$e->kind === 'batch'` 时，通过 `$e->response['msg_id']` 和 `$e->response['failed_data']` 核对失败号码。请勿整批重发。报告和上行只能拉取一次，收到后请立即持久化。所有接口均不自动重试。

构造参数 `gatewayAuth` 接受回调 `function (string $method, string $target, string $body): array`，返回网关认证请求头的关联数组。详见[路由、认证与错误处理](../README.md)。

---

## English

### Installation

After `simps/sms-sdk` is published, run this command in your application. Until then, use the local installation instructions below.

```sh
composer require simps/sms-sdk
```

### Local installation

Requires PHP 8.1 or later with ext-curl. With your application and `sms-sdk` in sibling directories, run these commands in your application directory to install the SDK using a Composer path repository.

```sh
composer config repositories.simps-sms path ../sms-sdk
composer require 'simps/sms-sdk:@dev'
```

### Check the balance

The optional `baseUrl` parameter sets the API base URL. It defaults to `https://api.simps.io/v1`. The example reads an override from `SMS_BASE_URL`. Use your provider’s HTTPS base URL, including the path prefix and excluding the operation name.

Set `SMS_SP_ID` to your product ID and `SMS_PASSWORD` to the original product password. This example only checks the balance.

```php
<?php

use Simps\Sms\Client;
use Simps\Sms\SmsException;

require __DIR__ . '/vendor/autoload.php';

try {
    $client = new Client(
        (string) getenv('SMS_SP_ID'),
        (string) getenv('SMS_PASSWORD'),
        baseUrl: getenv('SMS_BASE_URL') ?: Client::BASE_URL,
    );
    $result = $client->getBalance();
    echo $result['data']['balance'], PHP_EOL;
} catch (SmsException $e) {
    error_log(sprintf('kind=%s status=%d code=%d', $e->kind, $e->status, $e->getCode()));
}
```

### Send messages and fetch delivery reports and replies

Use any of these calls inside the `try` block. Pass phone numbers and extensions as strings. The `$mobiles` argument is a list of strings.

```php
$one = $client->sendSingle($mobile, $content, ext: '001', uuid: $orderId, replyId: $replyId);
$many = $client->sendBatch($mobiles, $content, ext: '001');
$reports = $client->getReports()['records'];
$replies = $client->getReplies()['records'];
```

### Parse callback text locally

Pass the callback body or the `data` field from a pull response. No client is required. The example mixes a four-field callback and a five-field pulled reply and prints `0.0075 退订 00018`.

```php
use Simps\Sms\Client;

$reports = Client::parseReports('001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075');
$replies = Client::parseReplies('%E9%80%80%E8%AE%A2,12025550147,001,20261215151907|TD,12025550148,00018,,20261215152227');
echo $reports[0]['price'], ' ', $replies[0]['content'], ' ', $replies[1]['msg_id'];
```

Empty text returns an empty list. Four-field replies have an empty `msg_id`. Two-way callbacks include a separate `reply_id`. Any malformed record fails the entire batch with a `protocol` error that identifies the record number.

### Error handling and gateway authentication

When `$e->kind === 'batch'`, use `$e->response['msg_id']` and `$e->response['failed_data']` to identify failed recipients. Do not resend the entire batch. You can fetch each delivery report or inbound reply only once, so persist the records as soon as you receive them. The SDK never retries automatically.

The optional `gatewayAuth` constructor argument accepts a callback with the signature `function (string $method, string $target, string $body): array`. Return an associative array of gateway authentication headers. See [routing, authentication and error handling](../README.md#english).

[返回中文版](#简体中文)
