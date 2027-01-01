# 许可与依赖

《文件》由极夜科工（Polar-Night Industry）开发和发布，联系邮箱 pn_industry@163.com。本模组为非官方 Minecraft 作品，未经 Mojang 或 Microsoft 批准，与两者无关联。

## 项目内容与资源

原创程序代码和说明沿用 [MIT](LICENSE)。版权通知为 `Copyright (c) 2026 极夜科工（Polar-Night Industry）`。运行包在 `META-INF/LICENSE` 中保留全文，本说明在 `META-INF/THIRD_PARTY.md` 中。

五种旧书册的模型、图集、四张封面图标及观察笔记本和村庄证言的模型由极夜科工制作，可随本模组使用与分发。两份新增配方和对应进度使用原版物品标识。两款新模型引用游戏自带的方块纹理，模型和物品定义不包含这些纹理的副本。玩家提供的文稿、其他项目及组织标识不在本模组的许可范围内。

## PDF 渲染

构建时从 Maven Central 取得以下组件。JAR 保持上游原始内容，以 `.bin` 后缀存放在 `wenjian/embedded/`，由世界主机的独立类加载器使用。其原始许可与通知同时保存在模组 JAR 的 `third-party/<组件文件名>/META-INF/` 中。校验值见 [SHA-256 清单](gradle/pdf-sha256.json)。

| 组件 | 版本 | 许可 |
| --- | --- | --- |
| [Apache PDFBox、FontBox、PDFBox IO](https://pdfbox.apache.org/) | 3.0.8 | [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0)，含各包随附的第三方声明 |
| [Apache Commons Logging](https://commons.apache.org/proper/commons-logging/) | 1.4.0 | [Apache-2.0](https://www.apache.org/licenses/LICENSE-2.0) |

`renderer.bin` 由本项目的 `src/renderer` 生成。Gradle 9.2.1 Wrapper 只在源码仓库中提供，保留原脚本头和 [Apache 2.0 许可全文](LICENSES/Apache-2.0.txt)。Minecraft、NeoForge 和开发依赖由各自的权利人提供，不随本项目改用 MIT。
