# Aster 6 独立版回退记录

## 基线

本次从已发布的 [5.3.1](https://github.com/adongshaln/Aster/releases/tag/v5.3.1) 开始。基线提交为 `0dd85250435abbd587ec6c2e48bea755d0233f34`，包名为 `com.adong.adchat`，版本号为 96。所有研发记录在 `codex/aster-6-release`，不改既有标签。6.0.0 使用 97，内部应急包预留 98，后续正式包请从 99 起递增。

| 本地文件 | SHA-256 |
|---|---|
| v5.3.1.bundle | `315fba6ddac86e74a7a9e8da3aa8559d77147b95a3b50cf1b27bbaa6420fd15b` |
| Aster-v5.3.1.apk | `ef149f445d070351884f1b11a03e067d6dc3ee38d7cffccd48f8075035e9cc25` |
| aster-update.json | `6feffb22c1fc960161dc63b4caa9dcf0886b4822d3380a60c70da4b1af51fc2f` |

仓库根目录下的 `artifacts/aster-6.0.0/rollback/` 保存离线副本。bundle 包含标签及其可达的全部历史。它不含签名私钥、未跟踪的个人文件或手机数据，请单独保管签名材料。安装前核对证书 SHA-256 为 `3e4da1d062819d9f1065f85654de71ae5f0ad93aa10c52fc85faad0338a4e3b1`。

```sh
dir=artifacts/aster-6.0.0/rollback
git bundle verify "$dir/v5.3.1.bundle"
(cd "$dir" && shasum -a 256 -c baseline.sha256)
git log --reverse --format='%h %s' v5.3.1..HEAD
```

## 代码回退

先提交或另存自己的修改，确认工作区干净。需要一个改动之前的完整快照时，使用 `git switch -c codex/inspect-before-6 v5.3.1`。需要保留历史并撤回时，在目标分支上新建修复分支，按从新到旧的顺序 `git revert <提交>`。若需整段撤回，以下命令只适用于 6.0 这组线性提交，先核对范围，勿包含自己的后续工作。

```sh
git switch -c codex/revert-aster-6
git log --oneline v5.3.1..HEAD
git revert --no-commit v5.3.1..HEAD
git diff --cached --stat
git commit -m "Restore Aster 5.3.1 source after 6.0 evaluation"
```

如遇冲突，可执行 `git revert --abort` 退出。构建恢复版前核对 `git diff v5.3.1 -- app/src`。只需离线查看基线时，也可在空目录用 `git clone -b v5.3.1 /绝对路径/v5.3.1.bundle aster-531`。

## 已安装应用的回退

- 保存当前草稿和需要带走的资料，等待生成、下载、同步写入结束。勿卸载、清除数据或强制降级。
- 升级到 97 后，旧的 96 安装包只能用于对照。应急覆盖包由 [构建脚本](../tools/build_6_recovery.sh) 从固定基线在临时目录构建，只调整版本号和版本名，使用原签名。它不通过更新服务分发。已有应急包时先校验，避免重复构建。
- 内部包 `Aster-recovery-5.3.1-98.apk` 仅用于从 97 退回旧逻辑。安装它后，97 无法再直接覆盖。需要继续使用新版时，请安装同签名、版本号大于 98 的构建。
- 旧逻辑不会读取新增的独立数据。安装包回退不能撤销用户对文件的删除、外部服务请求或发送到其他应用的内容。
- 若已发生公开故障，保留标签与发布历史，从已验证的旧逻辑签发更高版本号的修复版，重新走[发布与更新验证](RELEASING.md)。

## 分阶段记录

按提交记录入口、存储影响、依赖关系和验证范围。交付时附带可离线核对的提交列表和各阶段补丁。
