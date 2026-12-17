# Simps SMS SDK 发布指南 · Release guide

[简体中文](#简体中文) · [English](#english)

## 简体中文

五个客户端共用一个版本号，示例为 `0.1.1`。推送根标签 `v0.1.1` 会触发正式发布。[发布工作流](.github/workflows/release.yml) 仅在公开的 `simps/sms-sdk` 仓库中运行发布任务。

| 渠道 | 包名 | 发布方式 |
| --- | --- | --- |
| Go | `github.com/simps/sms-sdk/go` | 工作流在同一个提交上创建子模块标签 `go/v0.1.1` |
| Packagist | `simps/sms-sdk` | 通过 GitHub 集成读取根目录的 `composer.json` 和标签 `v0.1.1` |
| npm | `simps-sms-sdk` | 发布 CI 构建的 `.tgz`，首版见下文 |
| Maven Central | `io.simps:sms-sdk` | 使用 Central Portal 令牌和 PGP 签名自动发布 |
| PyPI | `simps-sms` | 发布 CI 检查过的 wheel 和源码包 |

### 首次配置

1. 检查待公开的文件和 Git 历史，清除真实凭据、客户数据和内部地址。将代码推送至 `main`，公开仓库并启用 GitHub Actions。确认拥有各渠道对应的包名或命名空间权限。
2. 在 GitHub 的 Settings → Environments 创建 `release`，只允许 `v*` 标签部署。建议限制 `v*` 和 `go/v*` 的创建和修改权限，允许 Go 发布任务用 `GITHUB_TOKEN` 创建 `go/v*`。npm 和 PyPI 使用 OIDC，无需保存长期令牌。
3. 在 [Packagist](https://packagist.org/packages/submit) 提交 `https://github.com/simps/sms-sdk`，启用 GitHub 自动更新。**Packagist 可能在标签推送后立即收录 PHP 版本**，不受 GitHub 环境审批控制。
4. 在 [PyPI](https://pypi.org/manage/account/publishing/) 为新项目 `simps-sms` 添加待生效的发布者。已有项目在项目设置中添加发布者。
5. npm 和 PyPI 的可信发布者都选 GitHub Actions。所有者填 `simps`，仓库填 `sms-sdk`，工作流文件名填 `release.yml`，环境填 `release`。npm 需要允许直接执行 `npm publish`。

### Maven Central

1. 在 [Central Portal](https://central.sonatype.com/publishing/namespaces) 申请 `io.simps`，在 `simps.io` 根域名添加指定的 TXT 记录，待 DNS 生效后验证。
2. [生成发布令牌](https://central.sonatype.com/usertoken)，把令牌的用户名、密码分别保存到 GitHub 的 `release` 环境密钥 `CENTRAL_USERNAME` 和 `CENTRAL_PASSWORD`。
3. 准备[签名密钥](https://central.sonatype.org/publish/requirements/gpg/)，将公钥上传到 `keyserver.ubuntu.com`。在同一环境中用 `MAVEN_GPG_KEY` 保存带密码保护的 ASCII 装甲私钥，用 `MAVEN_GPG_PASSPHRASE` 保存密码。请勿提交密钥文件。
4. 标签推送后，`maven` 任务用 JDK 21 和 `central` 配置签名并发布，等待 Central 确认。如任务超时，重试前先查看 [Deployments](https://central.sonatype.com/publishing/deployments)，避免重复上传。

### 首次创建 npm 包

如果 `simps-sms-sdk` 尚未创建，先完成下方的版本检查。确认准备好公开首版后，从待打标签的同一提交上下载已通过的 `main` 分支 **SDK checks** 的 `npm-package` 构件。解开下载的 ZIP，保留里面的 `.tgz` 原样。在该文件所在目录执行以下命令，**这会立即公开发布该版本**。

```sh
npm login --registry=https://registry.npmjs.org/
npm publish ./simps-sms-sdk-0.1.1.tgz --access public --registry=https://registry.npmjs.org/
```

打标签时，工作流会核对已发布包的 SHA-512，内容一致才跳过发布。手动发布不会激活 OIDC。请在下一次自动发布前配置 [npm 可信发布者](https://docs.npmjs.com/trusted-publishers/)，新配置须在两天内成功发布一次，否则需重新创建。

### 每次发布

1. 同步修改 `nodejs/package.json`、`python/pyproject.toml` 和 `java/pom.xml` 的版本，格式为 `主版本.次版本.补丁版本`。Composer 从标签推断版本。若更新版权声明，同步根目录、Go、Java、Node.js 和 Python 下的许可证及校验脚本。
2. 在仓库根目录执行以下检查。需要 Python 3.11+、Go、JDK 21、Maven 3.9、PHP 和 ext-curl、Composer 2、Node.js。测试只使用本地模拟网关。对外提供服务前，另行确认默认网关可用，或告知客户如何传入可用的 [API 根地址](README.md#认证和配置)。

```sh
python3 tests/check_release.py --tag v0.1.1
composer validate --strict
python3 tests/contract.py
mvn -B -f java/pom.xml verify
```

3. 确认上述改动已合入 `main`，该提交的 [SDK checks](.github/workflows/ci.yml) 全部通过，并完成首次配置。将示例中的 `TESTED_COMMIT_SHA` 换成该提交的完整 SHA，再执行以下命令。

```sh
git tag -a v0.1.1 -m "Simps SMS SDK v0.1.1" TESTED_COMMIT_SHA
git push origin refs/tags/v0.1.1
```

4. 在 Actions 查看 **Release SDKs**，按环境设置完成审批。若某个渠道失败，先核对已发布的版本和文件，再修复配置并仅重跑失败任务。若同一版本内容不同，请递增版本重新发布。不要移动已发布的标签。
5. 等待各渠道完成索引，在干净的测试项目中分别验证安装。

```sh
go get github.com/simps/sms-sdk/go@v0.1.1
mvn dependency:get -Dartifact=io.simps:sms-sdk:0.1.1
composer require simps/sms-sdk:0.1.1
npm install simps-sms-sdk@0.1.1
python -m pip install simps-sms==0.1.1
```

---

## English

All five clients share one version. This guide uses `0.1.1` as an example. Pushing the root tag `v0.1.1` starts a public release. The [release workflow](.github/workflows/release.yml) runs its publishing jobs only when `simps/sms-sdk` is public.

| Registry | Package | How it ships |
| --- | --- | --- |
| Go | `github.com/simps/sms-sdk/go` | The workflow creates the module tag `go/v0.1.1` at the same commit. |
| Packagist | `simps/sms-sdk` | The GitHub integration reads the root `composer.json` and tag `v0.1.1`. |
| npm | `simps-sms-sdk` | CI publishes its built `.tgz`. See the first release instructions below. |
| Maven Central | `io.simps:sms-sdk` | CI signs the JAR, sources, Javadoc and POM and publishes via Central Portal. |
| PyPI | `simps-sms` | CI publishes the checked wheel and source distribution. |

### One-time setup

1. Review the files and Git history for real credentials, customer data and internal addresses. Remove any sensitive data before going public. Push to `main`, make the repository public and enable GitHub Actions. Confirm publishing rights to the package names and namespaces.
2. In GitHub Settings → Environments, create `release` and limit deployments to tags matching `v*`. Restrict who can create or change `v*` and `go/v*` tags. Allow the Go job to create `go/v*` using `GITHUB_TOKEN`. The npm and PyPI jobs use OIDC and need no long-lived tokens.
3. Submit `https://github.com/simps/sms-sdk` to [Packagist](https://packagist.org/packages/submit) and enable GitHub auto-updates. **Packagist can index PHP as soon as you push the tag**, independently of GitHub environment approvals.
4. Add a pending publisher on [PyPI](https://pypi.org/manage/account/publishing/) for a new `simps-sms` project. For an existing project, add it in the project settings.
5. For both npm and PyPI, select GitHub Actions as the trusted publisher. Use owner `simps`, repository `sms-sdk`, workflow filename `release.yml` and environment `release`. On npm, allow direct publishing with `npm publish`.

### Maven Central

1. Request `io.simps` in the [Central Portal](https://central.sonatype.com/publishing/namespaces). Add the assigned TXT record at the root of `simps.io` and verify after DNS propagation.
2. [Generate a user token](https://central.sonatype.com/usertoken). Save its username and password as GitHub `release` environment secrets `CENTRAL_USERNAME` and `CENTRAL_PASSWORD`.
3. Publish your [PGP public key](https://central.sonatype.org/publish/requirements/gpg/) to `keyserver.ubuntu.com`. Store the password-protected ASCII-armored secret key in `MAVEN_GPG_KEY` and its passphrase in `MAVEN_GPG_PASSPHRASE` in the same environment. Keep keys out of the repository.
4. The tag triggers the `maven` job on JDK 21. The `central` profile signs and publishes the artifacts and waits for confirmation. If it times out, check [Deployments](https://central.sonatype.com/publishing/deployments) before retrying.

### Creating the npm package

If `simps-sms-sdk` does not exist yet, run the version checks below first. When ready to publish, download the `npm-package` artifact from the successful **SDK checks** run on `main` for the exact commit you will tag. Extract the ZIP and keep the `.tgz` intact. Run these commands in its directory. **This publishes the version publicly right away.**

```sh
npm login --registry=https://registry.npmjs.org/
npm publish ./simps-sms-sdk-0.1.1.tgz --access public --registry=https://registry.npmjs.org/
```

When you push the tag, the workflow checks the published SHA-512 digest and skips the upload only for an identical tarball. A manual publish does not activate OIDC. Configure [npm trusted publishing](https://docs.npmjs.com/trusted-publishers/) shortly before your next automated release. A new configuration expires unless you successfully publish through it within two days.

### Releasing a version

1. Set the same `MAJOR.MINOR.PATCH` version in `nodejs/package.json`, `python/pyproject.toml` and `java/pom.xml`. Composer infers its version from the tag. When changing the copyright notice, update the root, Go, Java, Node.js and Python license files and the release check together.
2. Run these checks at the repository root with Python 3.11+, Go, JDK 21, Maven 3.9, PHP with ext-curl, Composer 2 and Node.js installed. Tests use a loopback gateway. Before onboarding customers, separately confirm the default gateway works or provide a working [API base URL](README.md#authentication-and-configuration).

```sh
python3 tests/check_release.py --tag v0.1.1
composer validate --strict
python3 tests/contract.py
mvn -B -f java/pom.xml verify
```

3. Confirm the changes are on `main`, [SDK checks](.github/workflows/ci.yml) passed for that commit and the one-time setup is complete. Replace `TESTED_COMMIT_SHA` with its full commit SHA.

```sh
git tag -a v0.1.1 -m "Simps SMS SDK v0.1.1" TESTED_COMMIT_SHA
git push origin refs/tags/v0.1.1
```

4. Monitor **Release SDKs** in Actions and approve deployments if required. If a job fails, check what each registry already received, correct the configuration and rerun only the failed jobs. If the contents differ for the same version, publish a new version. Never move a published tag.
5. After indexing, verify each install in a clean consumer project.

```sh
go get github.com/simps/sms-sdk/go@v0.1.1
mvn dependency:get -Dartifact=io.simps:sms-sdk:0.1.1
composer require simps/sms-sdk:0.1.1
npm install simps-sms-sdk@0.1.1
python -m pip install simps-sms==0.1.1
```

[返回中文版](#简体中文)
