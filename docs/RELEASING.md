# Aster 应用内更新发布

## 准备正式版本

1. 递增 `versionCode`，将 `versionName` 设为三个用点分隔的十进制数字段。例如 `5.2.0`。每段最多 9 位，除 0 本身外不含前导零。
2. 新建同名 UTF-8 纯文本文件，例如 [release-notes/5.2.0.txt](../release-notes/5.2.0.txt)。用中文写清用户能感知的改动，最多 4000 个 UTF-16 代码单元。应用与 GitHub Release 共用这份说明。
3. 确认标签指向包含代码、版本说明和发布工具的同一个提交。只有推送匹配 APK 的稳定版本标签（例如 `v5.2.0`）才触发签名发布。普通分支、预发布标签和手动运行只测试并构建未签名包。

## 本地生成与验证

使用 JDK 17 和 Android SDK Build Tools 36.0.0，在仓库根目录设置好 `ANDROID_HOME`。使用既有的 `keystore.properties` 及正式签名文件。请勿将它们、口令或构建输出提交到仓库。

准备好已签名的正式 APK 后执行以下命令。

```sh
java tools/SignUpdate.java app/build/outputs/apk/release/app-release.apk v5.2.0
```

第三个参数可指定说明文件，默认读取 `release-notes/5.2.0.txt`。第四个参数可指定输出目录，默认使用 `ci-output/`。已存在任一同名文件时工具会停止，重复验证请换用空目录。

工具通过 `apksigner` 验证单一签名和正式证书，通过 `aapt2` 读取包名、版本号和最低系统版本。仅接受 `com.adong.adchat` 正式独立安装包，大小上限为 200 MiB。证书 SHA-256 必须与[历史正式签名](../CHANGELOG.md)及应用更新校验代码一致。

工具复制 APK 为 `Aster-v5.2.0.apk`，同时生成 `aster-update.json`。清单的 `payload` 为 UTF-8 JSON 原始字节的标准 Base64，`signature` 为同一把私钥对这些字节签名后的标准 Base64。工具按密钥类型使用 SHA256withRSA 或 SHA256withECDSA，写出前会用证书公钥复核签名。重新序列化内层 JSON 会使签名失效。

## 持续集成

[Android build 工作流](../.github/workflows/android-build.yml) 在独立的签名任务中使用现有的 `ASTER_KEYSTORE_BASE64`、`ASTER_STORE_PASSWORD`、`ASTER_KEY_ALIAS`、`ASTER_KEY_PASSWORD`。缺少任一项时正式版发布失败。只有最后的发布任务使用 GitHub 自动提供的令牌和 `contents: write` 权限。

工作流检查现有发布记录，拒绝复用已发布或草稿中的同名标签，也拒绝将较旧版本标为最新。两份文件先上传到草稿，回下载并逐字节核对成功后才将其公开为最新正式版。

若上传或核对失败，先检查该标签是否已有草稿及其附件。保留已公开的历史版本。仅在确认草稿尚未对外发布且确实可丢弃后，处理该草稿并重新运行原标签的工作流。不要删除旧安装或另建签名来处理证书不匹配。

## 在隔离模拟器上验收

用 `./gradlew -PasterPreview=true assembleDebug assembleDebugAndroidTest` 构建并安装独立预览包和测试 APK。指定模拟器序列号，仅在预览包的私有目录 `files/update-fixture/` 放入以下三个文件。

- 使用 `apksigner verify --print-certs-pem` 从历史正式 APK 导出的公开证书 `previous.pem`。只保留 PEM 证书段，勿复制签名密钥。
- 当前正式版本的 `Aster-vX.Y.Z.apk` 和同次生成的 `aster-update.json`。

```sh
adb -s "$EMULATOR" shell am instrument -w -e asterRelease local \
  -e class com.adong.adchat.UpdateReleaseTest \
  com.adong.adchat.preview.test/androidx.test.runner.AndroidJUnitRunner
```

发布后将样本替换为从正式版下载的文件，改用 `-e asterRelease online`。测试会通过应用实际使用的网络客户端获取最新清单，从样本前 4096 字节续传，核对签名、版本、安装包与说明，确认同版本不能升级、临时文件不能对外分享、已校验文件只授予读取权限。测试不调用系统安装器。无参数时跳过此项，以免日常测试依赖正式发布或外网。
