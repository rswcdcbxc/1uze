# 1uze

[English](README.md) · [简体中文](README_zh-CN.md) · 繁體中文

一個基於 Grasscutter 的《原神》**7.2.0** 私人伺服器，附帶面向玩家的網頁管理面板：帳號註冊、快捷指令與指令產生器。

> 這是一個研究與保存性質的專案，與 HoYoverse / miHoYo 沒有任何從屬、背書或關聯，亦不作商業用途。

> [!WARNING]
> 7.2 適配仍在進行中，目前還有很多 bug。部分在 7.1 上正常的功能暫時無法使用，尚缺的協議訊息與欄位見 [docs/protocol-7.2-gaps.md](docs/protocol-7.2-gaps.md)。

如果你可以修復錯誤，請幫助我。

## 這個分支增加了什麼

| | |
| --- | --- |
| **玩家後台管理系統** | 獨立連接埠的網頁面板：用遊戲 UID 註冊、執行快捷指令、寄信、產生指令。見[網頁面板](#網頁面板)。 |
| **主題著陸頁** | Dispatch 根路徑 `/` 改為帶版本號、建置號與即時線上人數的頁面，取代原本只有一行文字的備援頁。 |
| **登入崩潰修正** | `CityInfoData` 補上了 Morphia 需要的無參數建構子，有神像／城市進度的玩家可以正常登入。 |

## 需求

| | |
|---|---|
| Java | **JDK 21** 用於編譯，**Java 21** 用於執行。1uze 會使用虛擬執行緒等 Java 21 API。 |
| MongoDB | Community Server，啟動伺服器前必須先跑起來。 |
| 遊戲客戶端 | 原神 7.2.0。官方客戶端會校驗 region 的簽名，要連私服需要另外打客戶端補丁，例如 [hk4e-patch-universal](https://github.com/MeChen618/patch)。1uze 本身不附帶補丁。 |
| 資源檔 | 7.2.0 的資源包，解壓到伺服器目錄下的 `resources/`。如果你沒有資源檔，可以透過[該連結](https://github.com/MeChen618/AstaPS-Resource)下載。 |

## 編譯

編譯前先確認兩個 Java 指令都指向 21：

```
java -version
javac -version
```

接著執行：

```
./gradlew jar -PskipHandbook=1
```

`grasscutter-7.2.0.jar` 會產生在專案根目錄。拿掉 `-PskipHandbook=1` 會一併編譯遊戲內手冊，那一步需要 NodeJS，沒有就會失敗。

Windows 用 `.\gradlew.bat`。

## 執行

1. 啟動 MongoDB。
2. 把 7.2.0 資源包放進 `resources/`。
3. 先跑一次 jar。它會寫出 `config.json`，缺少必要東西時會停下來。
4. 再跑一次。Dispatch 預設監聽 `8088`，遊戲伺服器 `22101`。
5. 把客戶端指向 dispatch：[GrasscutterTools](https://github.com/jie65535/GrasscutterCommandGenerator) 內建代理，也可以用 Fiddler、mitmproxy 或客戶端補丁。

新產生的設定預設開啟任務。舊安裝若任務清單為空，請檢查 `config.json` 中的
`server.game.gameOptions.questing.enabled` 和 `server.game.enableScriptInBigWorld`，兩項都應為 `true`。
Docker 對應檔案為 `docker_volumes/astaps-run/config.json`。升級會保留既有設定中明確關閉的選項。
`questing.triggerAllOnLogin` 可繼續保持 `false`；它控制登入時的批次接取，不是任務總開關。修改後重新啟動伺服器。

## 網頁面板

面板是一個獨立的 HTTP 監聽，可以單獨用防火牆隔離，與遊戲客戶端使用的連接埠互不影響。預設關閉。

```json
"gm": {
  "enabled": true,
  "bindAddress": "0.0.0.0",
  "bindPort": 8090,
  "sessionHours": 12,
  "ownerUid": 0,
  "ownerUsername": "1uze",
  "ownerPassword": "換成一串夠長的密碼"
}
```

把上面這段加進 `server.http`，重新啟動伺服器，然後開啟 `http://<位址>:8090/gm`。

### 帳號

- **註冊是自助的，一律是玩家權限。** 玩家填寫使用者名稱、密碼和遊戲內 UID，面板會往該 UID 的遊戲信箱寄一個 6 位驗證碼（10 分鐘有效，最多 5 次嘗試，同 IP 每小時 3 次）。驗證通過後帳號與該 UID 永久綁定。
- **內建帳號擁有全部權限。** 設定 `ownerUsername` 與 `ownerPassword` 即可啟用；它不寫入資料庫、不列印到主控台，只有拿到 config 才知道，請務必保護好該檔案。
- **`ownerUid`** 可以讓某個遊戲 UID 註冊的帳號自動成為服主，這樣 config 裡就完全不用放密碼。填 `0` 表示關閉。
- 密碼以 PBKDF2-HMAC-SHA256（150,000 輪 + 隨機鹽）儲存。登入工作階段保存在記憶體，行程結束即失效。

### 權限

| 角色 | 預設可用 |
| --- | --- |
| 服主（`OWNER`） | 全部 |
| 營運（`ADMIN`） | 除使用者管理外的全部 |
| 玩家（`PLAYER`） | 僅快捷指令 |

服主還可以在角色之上給單一帳號額外授權：`quick`、`players`、`mail`、`command`、`quick.manage`、`users`。

玩家的操作永遠被限制在自己綁定的 UID 上：快捷指令以自己的 UID 執行，儲存的指令中出現目標選擇器（`@`）會被直接拒絕。

### 頁面

概覽 · 快捷指令 · 玩家 · 信件 · 指令台 · 指令產生器 · 快捷指令管理 · 使用者管理。

指令產生器內建 16 個範本，分物品、角色、世界、管理四組，物品／角色／怪物支援依名稱搜尋（讀伺服器自身的遊戲資料）。指令由伺服器統一產生，瀏覽器不會直接提交原始指令字串。

### 介面截圖

| 登入 / 註冊 | 概覽 |
| --- | --- |
| ![登入](docs/images/gm-login.png) | ![概覽](docs/images/gm-overview.png) |

| 指令產生器 | 使用者管理 |
| --- | --- |
| ![指令產生器](docs/images/gm-builder.png) | ![使用者管理](docs/images/gm-users.png) |

## 指令

遊戲內指令以 `/` 開頭，伺服器主控台不需要。輸入 `help` 查看指令列表，`help <指令> [子指令...]` 查看語法及別名。主控台支援 Tab 補齊，參數錯誤時會顯示對應語法。

玩家選擇器支援 `@UID`、`username@` 和 `username@UID`。帳號管理僅限伺服器主控台。

```text
help teleport pos
give 202 --amount 3 @10001
```

詳細說明請見 [CLI 遷移文件](docs/cli-picocli-migration.md)；外掛開發者請參閱 [指令 API v5 文件](docs/plugin-command-api-v5.md)。

## 授權

本專案採用 **GNU General Public License v3.0**，見 [`LICENSE`](LICENSE)。

`LICENSE-ClassGraph.txt` 不是本專案的授權條款。ClassGraph 是一個 MIT 授權的相依套件，它的 class 會被打包進 `grasscutter-7.2.0.jar`，而 MIT 只要求該聲明隨之一起帶著。

## 致謝

本伺服器基於 **Grasscutter**；本分支延續 **MeChen618** 的 **AstaPS**。參考專案：**LunaGC**、**HunkyMeow**。

「需求」中提到的客戶端補丁 [hk4e-patch-universal](https://github.com/MeChen618/patch) 是 [capyb2222/animegamepatch](https://github.com/capyb2222/animegamepatch) 的副本，由 **capyb2222** 維護，基於 [xeondev](https://git.xeondev.com/reversedrooms/hk4e-patch) 的原始 hk4e-patch 與 [oureveryday](https://github.com/oureveryday/) 的原始 hk4e-patch-universal。它是獨立專案，以自己的 GPL-3.0 授權發布。

本倉庫根部的匯入提交中，以姓名列出了它所承載的各位作者。

## Proto 來源

協議定義來自 **Shizuki♡**。NT 來自 **Shizuki♡**。
