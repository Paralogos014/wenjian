# 文件 · Wenjian 0.4.0

用一本原版普通书装订值班表、地图册或规章手册。读者可以传阅实体书，也能在游戏里的收件箱接收管理员发来的文稿。PDF 由世界主机处理，玩家无需另装阅读器。

**Minecraft Java 版 1.21.1 · NeoForge 21.1.247 · Java 21**

## 安装与升级

从 [0.4.0 发布页](https://github.com/Paralogos014/wenjian/releases/tag/v0.4.0) 选对应的 JAR 放入实例的 `mods/`。每个实例只保留一份「文件」。多人游戏要同步更新服务端和所有客户端。

| 运行位置 | 安装文件 |
| --- | --- |
| 单机、局域网房主、加入服务器的玩家 | `wenjian-neoforge-1.21.1-0.4.0-client.jar` |
| 独立专用服务器 | `wenjian-neoforge-1.21.1-0.4.0-server.jar` |

**升级旧世界前请停服并完整备份世界和旧模组。** 先在副本上试用。若旧档有文件簿、平放书、竹简、袖珍手记等旧物品或方块，首次加载前就要给专服和每个客户端的 JVM 参数都加上 `-Dwenjian.legacy=true`。单机只需设置客户端。移出 0.3.0 或旧通用包，保留原文稿和旧档数据，确认书册、内容和手记都正常后再迁移。

| 模式 | 通信协议 | 用法 |
| --- | --- | --- |
| 标准，默认开启 | `4` | 新世界用原版普通书装订 PDF。支持收件箱、按需阅读和定时分发。 |
| 旧版兼容 | `4-activity` | 保留标准功能，另启用旧书册、TXT、平放阅读和袖珍手记。 |

两端模式必须一致。0.3.0 的协议 3 不能混用。已有旧物品的世界请保持兼容模式。

## 第一次装订

1. 准备一份自己有权分发的单页 PDF，命名为 `notice.pdf`。放进测试世界的 `wenjian/`，单机通常为 `saves/<世界名>/wenjian/`，专服通常为 `world/wenjian/`。
2. 用单机房主或权限等级至少为 2 的玩家拿**单独一本原版普通书**，对空气右键，选「单据」。多页稿优先选「档案簿」。
3. 在铁砧上将书改名为 `notice` 或 `notice.pdf`，手持它对空气右键装订。已经命名、还没装订的书可以潜行右键换型。装订失败时核对文件名、权限、书型与页数，等 30 秒后再试。
4. 再次打开成书，或交给另一位有权阅读的玩家。多页稿可按左右方向键、Page Up、Page Down 翻页，也可在页码框内输入数字后回车。

没有同名 JSON 时只能由房主或管理员装订，文稿不参与推送。默认按保密稿处理，标题显示为「保密文件」。书名隐藏不限制读者范围，指定读者需配置 `audience`。

## 向收件箱推送

另取一份可公开的单页 PDF，命名为 `schedule.pdf`。在同一目录创建 UTF-8 文本 `schedule.json`，写入以下内容。

```json
{
  "id": "shift",
  "confidential": false,
  "audience": "all",
  "allowBinding": true,
  "carriers": ["slip", "form"],
  "savePdf": false
}
```

这份样稿允许所有玩家用「单据」或「表单」装订，只分发页图。**铁砧填文件名 `schedule`，命令填配置 ID `shift`。** 管理员依次执行以下命令，每步等到收到反馈再继续。

| 命令 | 用途 |
| --- | --- |
| `/wenjian reload` | 重新读取文库，先处理配置错误 |
| `/wenjian preview shift` | 估算待发份数、在线未签收人次和无缓存传输量 |
| `/wenjian push shift` | 推送给符合条件的玩家，离线玩家可在有效期内登录补收 |
| `/wenjian status` | 查看文库、传输会话和后台队列 |
| `/wenjian withdraw shift` | 演练结束时撤下文稿，停止在线提供 |

玩家用 `/wenjianbox` 打开收件箱。已保存的公开页图、原件副本和截图不随撤下消失。保密稿也无法阻止截图或抄录。

需要按队伍发送时，可将 `audience` 设为 `team:blue`。需要定时分发时设置 `dailyAt` 和 `zone`，例如 `"20:00"` 和 `"Asia/Shanghai"`。默认不定时，未指定时区时采用 UTC。启用 `followLatest` 后，旧实体书可跟随同一策略系列的新版本，仍要检查权限和时限。完整字段及组合约束见 [DocumentPolicy.java](src/shared/java/wenjian/gru/DocumentPolicy.java)。

## 旧书册与联动

- 在兼容模式下，可用 `/give @s wenjian:binder` 取得文件簿，铁砧命名为 `值班表.txt` 后打开同名 UTF-8 文稿。潜行右键坚实方块顶面平放，右键阅读，有建造权限时可潜行空手右键取回。带同名 JSON 的受管 PDF 走原版普通书流程。
- 兼容模式下的空白袖珍手记可书写、转交续写，确认签名后整册只读。
- [思绪](https://github.com/Paralogos014/thoughts) 是可选联动。客户端实际显示正文后，`wenjian.api.ReadingTitles` 仅向本地监听方提供标题与去重标识。笔记由读者自己写。若旧记录保留了翻译键，可在思绪里手动重命名，避免丢失原笔记。
- 「证件」是单页书型。可出示、核验的证件需其他模组接入 `wenjian.api.CardViews`，独立安装没有发证命令。

## 原稿、缓存与备份

仅导入可信且获授权的文稿。PDF 须未加密，最多 32 MiB、512 页。兼容模式的 TXT 须为 UTF-8，最多 512 KiB。可用 Java 21 在本机预检，最后一项替换为文稿目录。

```sh
java -cp wenjian-neoforge-1.21.1-0.4.0-client.jar wenjian.reader.Preflight ./sample-documents
```

预检会输出文稿名和页数。在专服上执行时，请将示例里的客户端包名改为专服包名。

- 一起备份世界中的 `wenjian/`、`wenjian-gru/`、适用的 `wenjian-event/` 和旧档 `data/wenjian_library.dat`。这些目录可能包含原稿、授权索引和签收记录。不要将它们或客户端 `wenjian-cache/` 放入公开整合包。
- `deleteSource` 默认关闭。显式开启并设置到期停读后会删除匹配版本的服务器原件，启用前请备份。发布公开文稿时也请先确认是否确实需要允许下载 PDF 原件。

## 构建与检查

使用 JDK 21，在仓库根目录执行 `./gradlew clean build`，Windows 运行 `gradlew.bat clean build`。首次构建需要下载依赖。构建会校验四个 PDF 相关库的 SHA-256，执行单元测试、阅读器检查和两种模式下的客户端与专服入口检查。两份分端 JAR 输出到 `build/libs/`，对应的 ZIP 位于 `build/distributions/`。可另用 `python art/models.py --check` 核对模型和贴图。

## 署名与许可

© 2026 极夜科工（Polar-Night Industry）。原创代码及说明采用 [MIT 许可](LICENSE)。美术资源与第三方组件的使用范围见 [THIRD_PARTY.md](THIRD_PARTY.md)。

本项目为非官方 Minecraft 模组，未经 Mojang 或 Microsoft 批准，亦与其无隶属关系。
