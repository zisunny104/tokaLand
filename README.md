# tokaLand

領地與設施插件：玩家圈地、分享、出租與拍賣，管理員建立道路、鐵路等公共設施範圍。

## 主要功能

- **領地**：用選區工具（預設木鋤）選兩點後 `/land set <名稱>` 購買；成員與訪客分享、轉讓、傳送點。
- **下級領地與租賃**：在自己的領地內切出一塊出租，細節見 [docs/LEASING.md](docs/LEASING.md)；成員見 [docs/MEMBERS.md](docs/MEMBERS.md)。
- **拍賣**：空置的下級領地可拍賣，得標價是第一期租金。
- **設施**：`/fac` 建立公共範圍，模式有 `open`、`protect`、`private`、`use`。`use` 模式下大家可使用與耕種，但不能改建築，管理員可從領地視窗進入設施管理，或輸入 `/fac admin` 開啟可搜尋、分頁的設施清單；`/fac admin <名稱或 ID>` 直接開啟該設施。「目前位置」會列出玩家腳部或腳下方塊命中的設施。各項使用開關僅在 `use` 模式生效。

## 常用指令

| 指令 | 說明 | 權限 |
| --- | --- | --- |
| `/land menu` | 開啟領地視窗 | `tokaland.use` |
| `/land info`、`/land show`、`/land list` | 查看領地與範圍 | `tokaland.use` |
| `/land sub`、`/land lease`、`/land auction` | 下級領地、租賃、拍賣 | `tokaland.use` |
| `/fac set <類型> [名稱]`、`/fac admin` | 在遊戲內建立與設定設施 | `tokaland.admin` |
| `/fac add`、`list`、`info`、`resize`、`rename`、`mode`、`del <名稱> confirm` | 管理設施，主控台可用 | `tokaland.admin` |
| `/land leave`、`tpaccess`、`lease info/cancel/release`、`auction info/cancel` | 不打領地名稱時，使用腳下的領地 | `tokaland.use` |
| `/land del [領地\|ID] [norefund]` | 刪除領地並退款；管理員刪除他人領地時備份並退款給擁有者，可用 `/land restore` 還原最近刪除的領地；退款不自動收回 | `tokaland.use` |
| `/land leave`、`lease release` | 需再輸入 `confirm` 才執行 | `tokaland.use` |

完整指令用 `/land help`、`/fac help` 查看。

另有兩個管理權限，預設 OP：`tokaland.inspect` 可在待命時檢視資料；`tokaland.lock-bypass` 可申請限時繞過 LOCK，仍須明確啟用及確認稽核紀錄。

## 領地飛行

| 指令 | 用途 | 權限 |
| --- | --- | --- |
| `/land fly [on\|off] [領地]` | 開關飛行，未指定領地時為腳下領地；也可在領地視窗該領地的管理頁切換 | `tokaland.fly.claim`（預設 OP） |

在開啟飛行的領地內，有 `tokaland.fly`（預設無人）的玩家可以飛行。管理員（`tokaland.admin`）可切換任何領地。

同時安裝 tokaProtect 時由 tokaProtect 判斷，可再加上世界與區域設定；它停用時由 tokaLand 接手。

## 設定 config.yml

- `ownership.active`：`false` 為待命，只能檢視；確認沒有其他領地管理者後才改為 `true`。
- `protection.*`：液體流動與硬化、生長、活塞、發射器與投擲器、火焰蔓延與燒毀、龍蛋瞬移、落下方塊、漏斗、生物、雷擊與爆炸的防護。
- `facility.types`：設施類型與上下延伸格數。
- `lease.*`：租期、寬限天數與拍賣。
- `pricing.*`：購地貨幣、立體與平面單價、刪除退款比例。
- `selection.*`：選區工具，以及新選區是否預設忽略高度。
- `display.player-land-topbar`：頂端是否顯示所在的玩家領地，需要 tokaDisplay。
- `legacy.batch-delay-ticks`：舊名稱換成帳號前的合併等待時間。

## 依賴

### 必要

| 項目 | 用途 |
| --- | --- |
| Nukkit | 伺服器核心 |

### 選用

| 項目 | 用途 |
| --- | --- |
| tokaDisplay | 頂端顯示所在領地 |
| tokaEconomy | 購地、出租、拍賣的付款 |
| tokaPortal | 從領地視窗傳送 |
| tokaProfiles | 舊名稱領地對應玩家 |
| tokaProtect | 飛行與 PvP 規則交由它判斷，可加上世界與區域設定 |
| BoundingBoxAPI | 顯示選取與領地外框 |

jar 內已包含，不需另外安裝：tokaStorage（GPL-3.0）、tokaI18n（GPL-3.0）、Gson（Apache-2.0）、SnakeYAML（Apache-2.0）、SQLite JDBC（Apache-2.0）、SLF4J（MIT）。

Java 版本見 `pom.xml`。建置：`build.ps1`。

## 授權

以 [GNU General Public License v3.0](LICENSE) 授權。

Copyright © zisunny104 與貢獻者。


## 指令入口

`/land` 顯示插件簡介與可用入口，`/land help` 查看完整指令說明。
`/land menu` 開啟一般視窗，依原有功能權限提供操作。
後台使用文字指令；視窗需在遊戲內開啟。

`/fac` 顯示設施簡介與入口，`/fac admin` 開啟設施管理視窗，需具備 `tokaland.admin`。原有 `/fac menu` 仍可使用。

## Plan 整合

在 Plan 網頁顯示領地各類型數量、出租與拍賣中數量、玩家持有領地數與前十名，不含座標。欄位：claims、lettings、holdings。管理指令（tokaland.admin）：`/land plan status`、`/land plan mode <auto|enable|disable>`、`/land plan fields <all|none|欄位...>`。
