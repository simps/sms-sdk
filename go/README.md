# Simps SMS SDK · Go

[简体中文](#简体中文) · [English](#english) · [MIT © Simps](https://github.com/simps/sms-sdk/blob/main/LICENSE)

## 简体中文

### 安装

`github.com/simps/sms-sdk/go` 正式发布后，在业务项目中执行以下命令。首次发布前请使用下方的本地安装方式。

```sh
go get github.com/simps/sms-sdk/go@latest
```

### 本地安装

需要 Go 1.21+。假设业务项目和 `sms-sdk` 在同一目录下，在业务项目的 Go 模块内执行以下命令。

```sh
go mod edit -replace github.com/simps/sms-sdk/go=../sms-sdk/go
go mod edit -require github.com/simps/sms-sdk/go@v0.0.0
```

### 查询余额

可选参数 `BaseURL` 指定 API 根地址，省略时默认使用 `https://api.simps.io/v1`。示例从 `SMS_BASE_URL` 读取覆盖值。请使用服务方提供的 HTTPS 根地址，保留路径前缀，省略接口名。

下例只查询余额。`SMS_SP_ID` 和 `SMS_PASSWORD` 分别是产品 ID 和原始产品密码。

```go
package main

import (
    "context"
    "errors"
    "fmt"
    "log"
    "os"

    sms "github.com/simps/sms-sdk/go"
)

func main() {
    client, err := sms.New(sms.Config{
        SpID:     os.Getenv("SMS_SP_ID"),
        Password: os.Getenv("SMS_PASSWORD"),
        BaseURL:  os.Getenv("SMS_BASE_URL"),
    })
    if err != nil {
        log.Fatal(err)
    }
    result, err := client.GetBalance(context.Background())
    if err != nil {
        var failure *sms.Error
        if errors.As(err, &failure) {
            log.Printf("kind=%s status=%d code=%d", failure.Kind, failure.Status, failure.Code)
        }
        return
    }
    fmt.Println(result.Data.Balance)
}
```

### 发送短信、拉取状态报告和上行回复

选择所需的调用，逐次检查 `err`。报告和上行是一次性拉取，务必及时保存 `Records`。

```go
one, err := client.SendSingle(ctx, sms.SingleRequest{
    Mobile: mobile, Content: content, Ext: "001", UUID: orderID, ReplyID: replyID,
})
many, err := client.SendBatch(ctx, sms.BatchRequest{Mobiles: mobiles, Content: content})
reports, err := client.GetReports(ctx)
replies, err := client.GetReplies(ctx)
```

### 本地解析推送文本

传入推送正文或拉取结果中的 `data`，无需创建客户端。示例混合了四列推送和五列拉取，输出 `0.0075 退订 00018`。下面的片段用于返回 `error` 的函数。

```go
reports, err := sms.ParseReports("001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075")
if err != nil {
    return err
}
replies, err := sms.ParseReplies("%E9%80%80%E8%AE%A2,12025550147,001,20261215151907|TD,12025550148,00018,,20261215152227")
if err != nil {
    return err
}
fmt.Println(reports[0].Price, replies[0].Content, replies[1].MsgID)
```

空文本返回空列表。四列上行的 `msg_id` 为空字符串，双向推送额外返回 `reply_id`。任一条格式错误，整批报 `protocol` 错误，消息中包含出错记录的序号。

### 错误处理和网关认证

`failure.Kind == "batch"` 时，`SendBatch` 同时返回结果和错误。可从 `many.MsgID` 和 `many.FailedData` 核对失败号码。请勿整批重发。所有接口均不自动重试。

网关认证可通过 `Config.GatewayAuth` 追加请求头，函数类型为 `func(method, target, body string) (map[string]string, error)`。详见[路由、认证与错误处理](https://github.com/simps/sms-sdk#readme)。

---

## English

### Installation

After `github.com/simps/sms-sdk/go` is published, run this command in your application. Until then, use the local installation instructions below.

```sh
go get github.com/simps/sms-sdk/go@latest
```

### Local installation

Requires Go 1.21 or later. With your application and `sms-sdk` in sibling directories, run these commands from your application’s Go module.

```sh
go mod edit -replace github.com/simps/sms-sdk/go=../sms-sdk/go
go mod edit -require github.com/simps/sms-sdk/go@v0.0.0
```

### Check the balance

The optional `BaseURL` parameter sets the API base URL. It defaults to `https://api.simps.io/v1`. The example reads an override from `SMS_BASE_URL`. Use your provider’s HTTPS base URL, including the path prefix and excluding the operation name.

Set `SMS_SP_ID` to your product ID and `SMS_PASSWORD` to the original product password. This example only checks the balance.

```go
package main

import (
    "context"
    "errors"
    "fmt"
    "log"
    "os"

    sms "github.com/simps/sms-sdk/go"
)

func main() {
    client, err := sms.New(sms.Config{
        SpID:     os.Getenv("SMS_SP_ID"),
        Password: os.Getenv("SMS_PASSWORD"),
        BaseURL:  os.Getenv("SMS_BASE_URL"),
    })
    if err != nil {
        log.Fatal(err)
    }
    result, err := client.GetBalance(context.Background())
    if err != nil {
        var failure *sms.Error
        if errors.As(err, &failure) {
            log.Printf("kind=%s status=%d code=%d", failure.Kind, failure.Status, failure.Code)
        }
        return
    }
    fmt.Println(result.Data.Balance)
}
```

### Send messages and fetch delivery reports and replies

Choose the call you need and check `err` after each call. Each delivery report or reply is available only once. Save `Records` immediately.

```go
one, err := client.SendSingle(ctx, sms.SingleRequest{
    Mobile: mobile, Content: content, Ext: "001", UUID: orderID, ReplyID: replyID,
})
many, err := client.SendBatch(ctx, sms.BatchRequest{Mobiles: mobiles, Content: content})
reports, err := client.GetReports(ctx)
replies, err := client.GetReplies(ctx)
```

### Parse callback text locally

Pass the callback body or the `data` field from a pull response. No client is required. The example mixes a four-field callback and a five-field pulled reply and prints `0.0075 退订 00018`. Use this snippet inside a function that returns an `error`.

```go
reports, err := sms.ParseReports("001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075")
if err != nil {
    return err
}
replies, err := sms.ParseReplies("%E9%80%80%E8%AE%A2,12025550147,001,20261215151907|TD,12025550148,00018,,20261215152227")
if err != nil {
    return err
}
fmt.Println(reports[0].Price, replies[0].Content, replies[1].MsgID)
```

Empty text returns an empty list. Four-field replies have an empty `msg_id`. Two-way callbacks include a separate `reply_id`. Any malformed record fails the entire batch with a `protocol` error that identifies the record number.

### Error handling and gateway authentication

When `failure.Kind == "batch"`, `SendBatch` returns both a result and an error. Use `many.MsgID` and `many.FailedData` to identify failed recipients. Do not resend the entire batch. The SDK never retries automatically.

To add gateway authentication headers, set `Config.GatewayAuth` to a function of type `func(method, target, body string) (map[string]string, error)`. See [routing, authentication and error handling](https://github.com/simps/sms-sdk/blob/main/README.md#english).

[返回中文版](#简体中文)
