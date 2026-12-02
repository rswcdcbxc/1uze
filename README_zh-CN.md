# 1uze

[English](README.md) · 简体中文 · [繁體中文](README_zh-TW.md)

一个基于 Grasscutter 的《原神》**7.2.0** 私人服务器，附带面向玩家的网页管理面板：账号注册、快捷指令与命令生成器。

> 这是一个研究与保存性质的项目，与 HoYoverse / miHoYo 没有任何从属、背书或关联，亦不作商业用途。

> [!WARNING]
> 7.2 适配仍在进行中，目前还有很多 bug。部分在 7.1 上正常的功能暂时不可用，尚缺的协议消息和字段见 [docs/protocol-7.2-gaps.md](docs/protocol-7.2-gaps.md)。

如果你能修复问题，请帮帮我。

## 这个分支增加了什么

| | |
| --- | --- |
| **玩家后台管理系统** | 独立端口的网页面板：用游戏 UID 注册、执行快捷指令、发邮件、生成命令。见[网页面板](#网页面板)。 |
| **主题着陆页** | 调度根路径 `/` 改为带版本号、构建号与实时在线人数的页面，替换原来只有一行文字的兜底页。 |
| **登录崩溃修复** | `CityInfoData` 补上了 Morphia 需要的无参构造，有神像/城市进度的玩家可以正常登录。 |

## 需求

| | |
|---|---|
| Java | 编译需要 **JDK 21**，运行需要 **Java 21**。1uze 使用了虚拟线程等 Java 21 API。 |
| MongoDB | Community Server，必须在服务器启动前先跑起来。 |
| 游戏客户端 | 原神 7.2.0。官方客户端会校验 region 签名，要连私服需要另打客户端补丁，例如 [hk4e-patch-universal](https://github.com/MeChen618/patch)。1uze 本身不附带补丁。 |
| 资源文件 | 7.2.0 的资源包，解压到服务器目录下的 `resources/`。如果没有资源文件，可以通过[该链接](https://github.com/MeChen618/AstaPS-Resource)下载。 |

## 编译

编译前先确认两个 Java 命令都指向 21：

```
java -version
javac -version
```

然后执行：

```
./gradlew jar -PskipHandbook=1
```

`grasscutter-7.2.0.jar` 会生成在项目根目录。去掉 `-PskipHandbook=1` 可一并编译游戏内的手册；该步骤需要 NodeJS，没有就会失败。

Windows 上用 `.\gradlew.bat`。

## 运行

1. 启动 MongoDB。
2. 把 7.2.0 资源包放进 `resources/`。
3. 先运行一次 jar。它会生成 `config.json`，若缺少关键内容则退出。
4. 再启动一次。默认情况下，调度服务器监听 `8088`，游戏服务器监听 `22101`。
5. 把客户端指向调度服务器：[GrasscutterTools](https://github.com/jie65535/GrasscutterCommandGenerator) 自带代理，也可以用 Fiddler、mitmproxy 或客户端补丁。

新生成的配置默认开启任务。旧安装若任务列表为空，请检查 `config.json` 中的
`server.game.gameOptions.questing.enabled` 和 `server.game.enableScriptInBigWorld`，两项都应为 `true`。
Docker 对应文件为 `docker_volumes/astaps-run/config.json`。升级会保留已有配置中显式关闭的设置。
`questing.triggerAllOnLogin` 可继续保持 `false`；它控制登录时的批量接取，不是任务总开关。修改后重启服务端。

## 网页面板

面板是一个独立的 HTTP 监听，可以单独用防火墙隔离，与游戏客户端使用的端口互不影响。默认关闭。

```json
"gm": {
  "enabled": true,
  "bindAddress": "0.0.0.0",
  "bindPort": 8090,
  "sessionHours": 12,
  "ownerUid": 0,
  "ownerUsername": "1uze",
  "ownerPassword": "换成一串足够长的密码"
}
```

把上面这段加进 `server.http`，重启服务端，然后打开 `http://<地址>:8090/gm`。

### 账号

- **注册是自助的，一律是玩家权限。** 玩家填写用户名、密码和游戏内 UID，面板会往该 UID 的游戏邮箱寄一个 6 位验证码（10 分钟有效，最多 5 次尝试，同 IP 每小时 3 次）。验证通过后账号与该 UID 永久绑定。
- **内置账号拥有全部权限。** 设置 `ownerUsername` 与 `ownerPassword` 即可启用；它不写入数据库、不打印到控制台，只有拿到 config 才能知道，请务必保护好该文件。
- **`ownerUid`** 可以让某个游戏 UID 注册的账号自动成为服主，这样 config 里就完全不用放密码。填 `0` 表示关闭。
- 密码以 PBKDF2-HMAC-SHA256（150,000 轮 + 随机盐）存储。登录会话保存在内存里，进程结束即失效。

### 权限

| 角色 | 默认可用 |
| --- | --- |
| 服主（`OWNER`） | 全部 |
| 运营（`ADMIN`） | 除用户管理外的全部 |
| 玩家（`PLAYER`） | 仅快捷指令 |

服主还可以在角色之上给单个账号额外授权：`quick`、`players`、`mail`、`command`、`quick.manage`、`users`。

玩家的操作永远被限制在自己绑定的 UID 上：快捷指令以自己的 UID 执行，保存的命令里出现目标选择器（`@`）会被直接拒绝。

### 页面

概览 · 快捷指令 · 玩家 · 邮件 · 命令台 · 命令生成器 · 快捷指令管理 · 用户管理。

命令生成器内置 16 个模板，分物品、角色、世界、管理四组，物品/角色/怪物支持按名称搜索（读服务端自身的游戏数据）。命令由服务端统一生成，浏览器不会直接提交原始命令串。

### 界面截图

| 登录 / 注册 | 概览 |
| --- | --- |
| ![登录](docs/images/gm-login.png) | ![概览](docs/images/gm-overview.png) |

| 命令生成器 | 用户管理 |
| --- | --- |
| ![命令生成器](docs/images/gm-builder.png) | ![用户管理](docs/images/gm-users.png) |

## 命令

游戏内命令以 `/` 开头，服务器控制台不需要。输入 `help` 查看命令列表，`help <命令> [子命令...]` 查看语法和别名。控制台支持 Tab 补全，参数错误时会显示对应语法。

玩家选择器支持 `@UID`、`username@` 和 `username@UID`。账号管理仅限服务器控制台。

```text
help teleport pos
give 202 --amount 3 @10001
```

详细说明见 [CLI 迁移文档](docs/cli-picocli-migration.md)；插件开发参阅 [命令 API v5](docs/plugin-command-api-v5.md)。

## 许可

以 **GNU General Public License v3.0** 发布。见 [`LICENSE`](LICENSE)。

`LICENSE-ClassGraph.txt` 不是本项目的许可。ClassGraph 是一个 MIT 许可的依赖，其编译后的类随 `grasscutter-7.2.0.jar` 一同分发，MIT 只要求其声明随附其中。

## 致谢

本服务器基于 **Grasscutter**；本分支延续 **MeChen618** 的 **AstaPS**。参考项目：**LunaGC**、**HunkyMeow**。

需求中链接的客户端补丁 [hk4e-patch-universal](https://github.com/MeChen618/patch) 是 [capyb2222/animegamepatch](https://github.com/capyb2222/animegamepatch) 的副本，由 **capyb2222** 维护，基于 [xeondev](https://git.xeondev.com/reversedrooms/hk4e-patch) 最初的 hk4e-patch 以及 [oureveryday](https://github.com/oureveryday/) 最初的 hk4e-patch-universal。它是独立项目，遵循其自身的 GPL-3.0 许可。

本仓库根目录的导入提交，按姓名列出了其承载作品的作者。

## 协议来源

协议定义来源于 **Shizuki♡**。NT 来自 **Shizuki♡**。
