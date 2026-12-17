# Simps SMS SDK · Java

[简体中文](#简体中文) · [English](#english) · [MIT © Simps](https://github.com/simps/sms-sdk/blob/main/LICENSE)

## 简体中文

### 安装

支持 Java 8 及以上。使用 Maven Central，在项目的 `pom.xml` 中添加依赖。

```xml
<dependency>
  <groupId>io.simps</groupId>
  <artifactId>sms-sdk</artifactId>
  <version>0.1.1</version>
</dependency>
```

Gradle (Kotlin DSL)

```kotlin
implementation("io.simps:sms-sdk:0.1.1")
```

本地构建时，在仓库根目录执行 `mvn -f java/pom.xml install`，将 SDK 安装到本机 Maven 仓库。

### 查询余额

从环境变量读取产品 ID 和原始产品密码。默认网关为 `https://api.simps.io/v1`。可用 `SMS_BASE_URL` 设置服务方提供的 HTTPS 根地址，保留路径前缀。客户端可复用，使用结束后请关闭。

```java
import io.simps.sms.Client;
import io.simps.sms.SmsException;
import com.google.gson.JsonObject;
import java.io.IOException;

public class Balance {
    public static void main(String[] args) throws IOException {
        String baseUrl = System.getenv().getOrDefault("SMS_BASE_URL", Client.DEFAULT_BASE_URL);
        try (Client client = new Client(System.getenv("SMS_SP_ID"), System.getenv("SMS_PASSWORD"), baseUrl)) {
            JsonObject result = client.getBalance();
            System.out.println(result.getAsJsonObject("data").get("balance").getAsString());
        } catch (SmsException error) {
            System.err.printf("%s HTTP=%d code=%s%n", error.getKind(), error.getStatus(), error.getCode());
        }
    }
}
```

### 发送和拉取

以下是可单独放入上方 `try` 块的调用。发送示例会实际提交短信。返回值为 Gson `JsonObject`。单发可选参数依次为 `ext`、`uuid` 和 `reply_id`，用 `null` 或空字符串省略。群发接受 1 至 10,000 个号码和可选的 `ext`。

```java
client.sendSingle("12025550147", "Hello");
client.sendSingle("12025550147", "Hello", "001", "order-42", "007");
client.sendBatch(java.util.Arrays.asList("12025550147", "12025550148"), "Hello", "001");
client.getReports().getAsJsonArray("records");
client.getReplies().getAsJsonArray("records");
```

部分号码失败时，`getKind()` 为 `batch`。从 `getResponse()` 读取 `msg_id` 和 `failed_data`，不要整批重发。报告与回复只能拉取一次，请先保存结果。以下静态方法解析回调正文并返回 Gson `JsonArray`，无需联网。

```java
Client.parseReports("001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075");
Client.parseReplies("%E9%80%80%E8%AE%A2,12025550147,001,20261215151907");
```

使用 `new Client(spId, password, baseUrl, timeoutMs, gatewayAuth)` 自定义超时和网关认证。默认超时为 10,000 毫秒。可选的 `Client.GatewayAuth` 回调接收 `(method, target, body)`，返回 `Map<String, String>` 请求头，未启用时传 `null`。详见[认证和错误处理](https://github.com/simps/sms-sdk#readme)。

---

## English

### Installation

Requires Java 8 or newer. Use Maven Central and add the following dependency to your Maven project.

```xml
<dependency>
  <groupId>io.simps</groupId>
  <artifactId>sms-sdk</artifactId>
  <version>0.1.1</version>
</dependency>
```

Gradle (Kotlin DSL)

```kotlin
implementation("io.simps:sms-sdk:0.1.1")
```

For a local checkout, run `mvn -f java/pom.xml install` from the repository root to install the SDK into the local Maven repository.

### Check the balance

Read the product ID and original password from environment variables. The gateway defaults to `https://api.simps.io/v1`. Set `SMS_BASE_URL` to the HTTPS base URL supplied by your provider, including the path prefix. Reuse the client and close it when finished.

```java
import io.simps.sms.Client;
import io.simps.sms.SmsException;
import com.google.gson.JsonObject;
import java.io.IOException;

public class Balance {
    public static void main(String[] args) throws IOException {
        String baseUrl = System.getenv().getOrDefault("SMS_BASE_URL", Client.DEFAULT_BASE_URL);
        try (Client client = new Client(System.getenv("SMS_SP_ID"), System.getenv("SMS_PASSWORD"), baseUrl)) {
            JsonObject result = client.getBalance();
            System.out.println(result.getAsJsonObject("data").get("balance").getAsString());
        } catch (SmsException error) {
            System.err.printf("%s HTTP=%d code=%s%n", error.getKind(), error.getStatus(), error.getCode());
        }
    }
}
```

### Send and fetch

Use individual calls inside the example’s `try` block. Sending submits real messages. Each call returns a Gson `JsonObject`. Optional single-send parameters are `ext`, `uuid` and `reply_id` in that order. Use null or empty strings to omit them. A batch accepts 1–10,000 recipients and an optional extension.

```java
client.sendSingle("12025550147", "Hello");
client.sendSingle("12025550147", "Hello", "001", "order-42", "007");
client.sendBatch(java.util.Arrays.asList("12025550147", "12025550148"), "Hello", "001");
client.getReports().getAsJsonArray("records");
client.getReplies().getAsJsonArray("records");
```

On partial failure, `getKind()` returns `batch`. Inspect `msg_id` and `failed_data` in `getResponse()` before retrying individual recipients. Save fetched reports and replies immediately because each record can only be fetched once. These static parsers return a Gson `JsonArray` without network access.

```java
Client.parseReports("001,00017,12025550147,DELIVRD,2026-12-15 15:19:07,0.0075");
Client.parseReplies("%E9%80%80%E8%AE%A2,12025550147,001,20261215151907");
```

Use `new Client(spId, password, baseUrl, timeoutMs, gatewayAuth)` to customize the default 10,000 ms timeout and gateway authentication. The optional `Client.GatewayAuth` callback receives `(method, target, body)` and returns a `Map<String, String>` of additional headers. Pass null to omit it. See [authentication and error handling](https://github.com/simps/sms-sdk#english).
