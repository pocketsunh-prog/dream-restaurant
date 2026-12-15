# 夢幻西餐廳 — 復刻版

一款以原生 HTML / CSS / ES Modules 實作、**零外部依賴**的餐廳經營模擬遊戲，
復刻 1998 年由華藝國際代理的台灣經典《夢幻西餐廳》系列（藍本為《夢幻西餐廳：決戰全台灣》）。

從中壢新明夜市的一星小店開始，擺桌椅、編菜單、叫貨、請員工，
一路經營到澎湖馬公與墾丁大街，挑戰七星與年度大獎 **The Greatest Restaurant of the Year**。

> 🍜 **另有一個獨立的 3D 版本**：`dream-restaurant-3d/`（three.js 實作．日本編．28 個日本地點．
> 日式風格高畫質 3D 餐廳．32 名員工招聘與任務驅動的服務流程（帶位／調理／配膳／お会計／清掃）．
> 34 種隨機事件．程序化日本風 BGM 與 14 種音效．環境設定與 6 槽位存讀檔）。
> 啟動方式見該資料夾的 `README.md`，或用本專案的伺服器開
> <http://127.0.0.1:8080/dream-restaurant-3d/>。兩個版本完全分離，互不影響。

## 畫面

**2D 版（本專案）** — 營業中的店內與夜間街景：

| 營業中 | 夜間 |
|---|---|
| ![營業中的店內](shots-2d/after_2d_art_live.png) | ![夜間](shots-2d/after_2d_art_night.png) |

近距離的桌椅、餐具與人物細節：

![美術近景](shots-2d/after_2d_art_zoom.png)

<details>
<summary>2D 美術升級前後比較（點開）</summary>

| 升級前 | 升級後 |
|---|---|
| ![升級前](shots-2d/before_2d_art.png) | ![升級後](shots-2d/after_2d_art.png) |

全品項美術一覽（桌椅套組、裝潢、設備與人物）：![全品項美術一覽](shots-2d/art-preview.png)

</details>

---

## 快速開始

```powershell
cd D:\dev\dream-restaurant
node tools/serve.mjs        # 或 pnpm start
# 瀏覽器開啟 http://127.0.0.1:8080/
```

需要 Node 18+（只用來跑本機靜態伺服器與測試）。遊戲本身是純前端，沒有任何 build step。

**模擬煙霧測試**（無 DOM，驗證 7～60 天的營運不變式）：

```powershell
node tests/smoke.mjs 30     # 跑 30 個遊戲日
```

**除錯用網址參數**（自動化測試／截圖用）：

| 參數 | 效果 |
|---|---|
| `?autostart=1` | 跳過開場畫面與教學 |
| `?open=1` | 直接開始營業 |
| `?ff=250` | 載入後快轉 250 遊戲分鐘 |
| `?days=11` | 直接跑完 11 個完整營業日（含週結算） |
| `?panel=menu` | 開啟指定面板（menu/staff/build/report/settings/system） |
| `?show=settle` | 直接顯示事件畫面（settle/starup/award/gameover） |
| `?loc=keelung_miaokou` | 搬到指定地點（跳過星級限制） |

`tools/zoom.html?src=/路徑.png&x=..&y=..&w=..&h=..&s=3` 可以把任何遊戲截圖局部放大檢視（美術檢查用）。

---

## Android 版 `dream-restaurant-android/`

Kotlin ＋ Jetpack Compose 的移植版（`applicationId com.dreamrestaurant`、minSdk 26／targetSdk 35）。
操作介面是原生 App，但**模擬核心以 JS 版為唯一真相**：同樣的種子必須跑出逐位元一致的亂數序列、
逐日報表、評價與週排名（包含原作的怪癖）。

### 畫面（最小可玩 UI）

`app/src/main/java/com/dreamrestaurant/ui/`：

- `Iso.kt` — 與 `src/render/iso.js` 同一組等角常數（`TILE_W=64`、`TILE_H=32`、`ORIGIN_X=656`、`ORIGIN_Y=240`），整間店算出外框後縮放置中。
- `GameRunner.kt` — 持有 `GameStore`；每 50ms 把 `dtReal × speed × MINUTES_PER_SECOND × demoMul` 交給 `stepSimulation`。
  `demoMul`（×1/×5/×20）是**純畫面**的快轉倍率，不寫進 `state.speed`，模擬語意與 JS 版完全相同。
- `GameScreen.kt` — 頂部 HUD（日期／時間／狀態／現金／評價／來客・服務・生氣／座位／候位）、
  Canvas 等角繪製（地板 → 依深度排序的牆・傢俱・人物）、底部控制列（▶開始營業／提前打烊／⏭隔日、
  速度 暫停・1x・2x・4x、快轉倍率）。

單日流程：`build`（按 ▶開始營業）→ `open`（到 `closeMinute` 自動打烊，或按「提前打烊」）→ `closing` → `closed`（按 ⏭隔日）→ `build`。

> ⚠️ `GameState` 的欄位是可變物件、**不是** Compose snapshot state，
> 所以子畫面必須自己讀 `runner.frame`（`mutableLongStateOf`）才會每 tick 重繪；
> 只把 `state` 傳進去的話，Compose 會因參數沒變而快取成過期畫面（HUD 會停在舊值）。
> 同理，Canvas 畫超出邊界時要 `clipToBounds()`，否則會蓋到上方的 HUD。

### 相容性驗證（逐行比對）

兩邊各有一組煙霧測試，會印出可以直接 diff 的除錯線：

| 範圍 | JS 參考 | Kotlin |
|---|---|---|
| 14 天營運（`D day=`／`M d=` ＋ 逐日・總計・週結算報表） | `node tests/smoke.mjs` | `.\gradlew.bat testDebugUnitTest --tests '*SmokeTest*'` |
| 第 1 天逐 tick 傾印（`T` 線） | `node tools\_debug-day.mjs` | `.\gradlew.bat testDebugUnitTest --tests '*DebugDayTest*'` |

> ⚠️ 抓 JS 輸出一定要用 `cmd /c "node ... > 檔名 2>&1"`。
> PowerShell 的 `>` 會把 Node 的 UTF-8 重新編碼，中文字會損毀、甚至吞掉換行，
> 造成根本不存在的假性 diff。

Kotlin 側的輸出在 `app\build\test-results\testDebugUnitTest\TEST-com.dreamrestaurant.SmokeTest.xml`
的 `<system-out>`（UTF-8 CDATA）。取出後用 Node 逐行比對最穩（避開任何編碼層）：

```powershell
cmd /c "node tests\smoke.mjs > `"%TEMP%\js-smoke.txt`" 2>&1"
# 從 XML 取出 <system-out> 存成 %TEMP%\k-smoke.txt，再用 node 逐行比對
```

目前狀態：**煙霧測試 435 行全數一致**、**逐 tick 11 行全數一致**、`testDebugUnitTest` 4 個測試全過。

### 建置

```powershell
cd dream-restaurant-android
node tools/gen-data.mjs                          # 由 ../src/data/*.js 重新產生 Kotlin 資料表
.\gradlew.bat testDebugUnitTest                 # 全部單元測試
.\gradlew.bat assembleRelease bundleRelease     # 簽章過的 release
```

資料表是**產生出來的**，改了 2D 版的 `src/data/`（料理／員工／地點／傢具／事件）之後一定要先跑
`node tools/gen-data.mjs`，它會覆寫 `app/src/main/java/com/dreamrestaurant/data/*.kt`。
目前產出：**68 道料理、32 名員工、14 個地點、37 種傢具、51 個事件**。

產物（最近一次 `assembleRelease` 實測）：

- `app\build\outputs\apk\release\app-release.apk`（**已簽章**，直接安裝，**6.47 MB**）
- `app\build\outputs\bundle\release\app-release.aab`（上架用，需 `bundleRelease`）

APK 實際內容（`aapt2 dump badging`）：
`package com.dreamrestaurant`、`versionCode 1` / `versionName 1.0`、`minSdk 26`、`targetSdk 35`（compileSdk 35）、App 名稱 **夢幻西餐廳**。

### Release 簽章

簽章設定放在 `dream-restaurant-android/keystore.properties`，**已 gitignore，不進版控**：

```properties
storeFile=keystore/dream-restaurant.jks
storePassword=<自己保管>
keyAlias=dream-restaurant
keyPassword=<自己保管>
```

金鑰檔 `keystore/dream-restaurant.jks` 同樣被 ignore。**兩者務必另行備份**：
遺失就無法再用同一把鑰匙更新已安裝的版本。缺少 `keystore.properties` 時
build 仍然會過，但 release 產物會是 `app-release-unsigned.apk`（裝不上）。

驗簽（最近一次實測輸出）：

```powershell
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --print-certs `
    app\build\outputs\apk\release\app-release.apk
# Signer #1 certificate DN: CN=Dream Restaurant, OU=Dream Restaurant, O=Dream Restaurant, L=Taipei, ST=Taiwan, C=TW
# Signer #1 certificate SHA-256 digest: d5f1d68451006f4a39aa2189466ac0368d1346f7b39eb80fbe561facb2c8876a
```

安裝到裝置（已開 USB 偵錯）：

```powershell
adb install -r app\build\outputs\apk\release\app-release.apk
```

> 金鑰是用 `keytool -genkeypair -keystore keystore/dream-restaurant.jks -alias dream-restaurant -keyalg RSA -keysize 2048 -validity 10000` 產生的；
> `kotlinOptions.jvmTarget` 與 `compileOptions` 都是 **Java 17**，建置需要 **JDK 17 或 21**（本機用 Microsoft JDK 21）。


---

## 文件

| 文件 | 內容 |
|---|---|
| `docs/GAME_PROMPT.md` | **遊戲提示詞**：完整規格書，可直接交給 AI 生成同款遊戲（考據來源、系統規格、數值公式、美術風格、驗收清單） |
| `docs/GAME_DESIGN.md` | 設計對照：提示詞 → 實作模組的對應關係與調校後的實際數值 |
| `docs/ARCHITECTURE.md` | 架構與介面契約（狀態形狀、action 一覽、UI/Render 契約） |

---

## 怎麼玩

### 一、開店前（準備階段）

1. **裝潢**：買桌椅、留走道。動線是這款遊戲的核心 ——
   座位離廚房出餐口越遠，一個服務生能負責的桌數越少，客人也等越久。
2. **菜單**：上架料理並調整 **售價 / 材料等級 / 味道濃淡 / 份量 / 調理時間**。
   - 調理時間太短 → 客人覺得是微波食品，評價重扣（原作設定）。
   - 售價高於顧客心中的合理價太多 → 覺得被坑。
3. **進貨**：叫貨後 30 分鐘到貨。賣完 = 客人點不到餐 = 生氣走人。
4. **員工**：雇用廚師與服務生，指派職務（帶位／點餐／送餐／收桌／**清掃廁所**／櫃檯結帳），排班要涵蓋營業時間。
5. 按 **▶ 開始營業**。

### 二、營業中

- 即時模擬：客人上門 → 候位 → 帶位 → 點餐 → 廚房料理 → 送餐 → 用餐 → 結帳 → 收桌。
- 可以即時調售價、叫貨、調空調溫度、換音樂、指派清掃。
- **點畫面下方走動的路人**可以拉客（人氣加成，上限 +30%，半衰期 20 分鐘）。
- 左下角「餐廳小提示」會即時告警（太冷太熱、有人在等、廁所髒、庫存不足、設備故障…）。

### 三、打烊後

- 當日營業報告（自動存檔）。
- **每週日 22:00**：雜誌五榜結算（口味／服務／裝潢／價格／人氣）＋ 星級評定。
- **每週一**：社區獎金 NT$ 200,000 入帳。

### 四、評價與升星

評價分成 **社區** 與 **區外** 兩桶（0–500，起始 350），兩桶都要達標才能升星（星級上限 **★7**）：

| 星級 | 社區 | 區外 | 額外條件 |
|---|---|---|---|
| ★1 | 350 | 350 | 開業 |
| ★2 | 380 | 360 | 營業滿 7 天 |
| ★3 | 410 | 385 | 週排名前 8 |
| ★4 | 435 | 410 | 週排名前 3 且曾拿第一 |
| ★5 | 460 | 435 | 連兩週雜誌總排名第一 |
| ★6 | 485 | 460 | 滿 50 天、連兩週第一，且本週仍在前 2 |
| ★7 | 495 | 490 | 連三週雜誌總排名第一 |
| 年度大獎 | — | — | 五星後再撐 120 天且年度排名第一 |

- 連續 3 週低於門檻會掉星。
- **搬遷地點會讓區外評價大幅下滑**（原作實測現象），而且裝潢全部清空要重排。
- ★6／★7 的門檻刻意設在評價上限（500）附近：這是「穩定度」的考驗，靠的是把租金、動線、材料等級與人事一次顧好。

### 五、十四個地點（依星級解鎖）

| 星級 | 地點 |
|---|---|
| ★1 | 中壢新明夜市（桃園） |
| ★2 | 基隆廟口（基隆）、宜蘭羅東夜市（宜蘭） |
| ★3 | 台北南陽街（台北）、嘉義文化路夜市（嘉義） |
| ★4 | 台中中華路夜市（台中）、台南東帝士廣場（台南） |
| ★5 | 彰化八卦山腳（彰化）、台南安平老街（台南）、花蓮東大門夜市（花蓮） |
| ★6 | 高雄新堀江（高雄）、新竹科學園區（新竹） |
| ★7 | 屏東墾丁大街（屏東）、澎湖馬公中央街（澎湖） |

每個地點的租金、基礎客流、顧客組成、口味偏好、天氣分布、格局（大門位置／廚房大小／隔間／廁所方位）與窗外街景都不同。

---

## 攻略要點

- **前期**：漢堡牛肉餅是無敵招牌（原作設定），先靠它與蛋包飯、紅茶把現金流做起來。
- **動線**：出餐口旁的桌子留給翻桌率最高的客人；服務生走不到的位置等於沒有座位。
- **廚房**：一位廚師同時只能顧 3 個鍋子，客人一多就要加廚師，否則「等餐」直接吃掉評價。
- **清潔**：務必指派至少一位服務生「清掃廁所」與「清掃店內」，髒污會持續扣心情。
- **設備**：監視器、紅外線、滅火器、消防設備、保全主機對應不同的突發事件，買了損失大幅下降。
- **廚房設備**：在「系統 → 廚房設備」升級爐具（加速煮菜）、冰箱（減少折損）、流理台（增加廚師鍋數）。
- **拆桌會連椅子一起拆**：每張椅子都記著母桌（`tableUid`／`chairFor`），所以「拆除」一次就把整組桌椅收乾淨並釋放所有格位；退回金額以桌子半價計算（椅子是附贈的，不另退）。只刪單張椅子也可以用同一顆按鈕。
- **桌子配椅子**：買桌子會自動配滿對應數量的椅子（2/4/6/8 人桌分別配 2/4/6/8 張，依桌子四周可通行的地板格），不用再單獨買椅子。八人宴會長桌（`table_8b`）腳印是 2×3，開局平面圖與宜蘭／嘉義／彰化／花蓮／台南安平／新竹／屏東／澎湖都各有一張。
- **天氣只影響店外**：雨、豪雨、寒流、熱浪、陰天的覆蓋層只作用在天空與店外鋪面，**店內保持清晰**（寒流時店內人物吐白煙是刻意的局部效果）。黃昏與夜晚的氛圍網點只壓房間邊緣，中央桌椅區不被模糊化。想驗證可開 `tools/weather-clip-test.html` 與 `tools/night-crisp-test.html`。
- **自動排班**：在「員工 → 排班」按「⚡ 自動排班」把全部員工排成 8 小時一班、錯開覆蓋全日。
- **自動重建**：在「系統」按「🏗 自動重建頂級餐廳（NT$ 1）」一鍵重置為頂級配置。
- **配色**：在「環境 → 配色」自訂牆面與地板顏色（8 組預設 + 自訂 color picker），改用扎實純色繪製。
- **材料等級**：提升材料等級是「口味」分數的主要來源，也是避免食物中毒的關鍵（平均等級 < 42 才會出事）。
- **價格**：售價 ≈ 材料成本的 7～10 倍是甜蜜點；低於成本 1.2 倍會賠錢。

---

## 專案結構

```
index.html              遊戲外殼
styles/                 90 年代米黃色視窗設計系統
src/
  main.js               主迴圈、HUD、工具列、畫布互動
  core/                 亂數、狀態、store/reducer、存檔、音效、數值平衡
  data/                 料理 68、員工 28、地點 14、傢俱 37、事件 32
  sim/                  模擬：顧客 AI、員工 AI、動線 A*、經濟、評價、雜誌、事件
  render/               程序化像素繪圖（等角平面、人物、傢俱、街景、天氣）
                         ＋ 和柄素材 materials.js（把 assets/wagara-atlas.png 貼到地板／牆面）
  ui/                   共用元件、視窗管理員、六個管理面板、結算畫面
tests/smoke.mjs         無 DOM 模擬煙霧測試
tools/serve.mjs         零依賴靜態伺服器（預設 http://127.0.0.1:8080/）
tools/ui-test.html      傢俱操作端到端 UI 測試（瀏覽器開 /tools/ui-test.html）
tools/material-test.html  和柄素材驗證（切格、等角投影、貼圖後畫面真的改變）
tools/actor-test.html   Cherish スプライトシート驗證（6 格切圖、去背、店內實際繪製）
tools/zoom.html         截圖局部放大檢視（美術檢查）
tools/weather-clip-test.html  天氣覆蓋層裁切驗證（店內不得被天氣蓋到；瀏覽器開）
tools/night-crisp-test.html   時段清晰度驗證（黃昏／夜晚店內不被網點模糊化；瀏覽器開）
tools/_layout-check.mjs       開局平面圖自我檢查（重疊／越界／座位數／動線；node 直接跑）
tools/_browsertest.mjs        用 headless Chrome 批次跑上面幾個 *.html 測試並印出結果
tools/_fit-check.mjs          畫布自動縮放檢查（各種視窗大小下都不會被裁掉；跑 tools/_fit-probe.html）
dream-restaurant-android/     Android 移植版（Kotlin ＋ Jetpack Compose）
  app/src/main/java/          模擬核心的 Kotlin 對照實作（core/ sim/ data/）＋ Compose UI
  app/src/test/java/          SmokeTest（與 tests/smoke.mjs 對齊）、DebugDayTest、存讀檔往返
  keystore/                   release 金鑰（gitignore）
```

### 解析度與店面大小（單一來源）

| 常數 | 值 | 說明 |
|---|---|---|
| `TILE_W` / `TILE_H` | **64 / 32** | `src/render/iso.js`（`src/core/balance.js` 鏡射一份，`main.js` 啟動時用它覆寫 canvas） |
| `GRID_W` / `GRID_H` | **26 / 17** | 餐廳格數（原 20×13，房間面積約 1.7 倍） |
| `LOGICAL_W` / `LOGICAL_H` | **1600 / 1000** | 邏輯畫布；畫面縮放由 `main.js` 的 `VIEW` 依視窗大小取整數倍（`+`／`-`／`0`） |
| `ORIGIN_X` / `ORIGIN_Y` | **656 / 240** | 由上面三個常數推導（置中＋垂直取景） |

改解析度只要改 `iso.js` 這幾個數字：`sprites.js` 的 `WALL_H`／`ART_SCALE`／傢俱高度、
`materials.js` 的等角基底、`tools/*.html` 的測試畫布都由此推導（`tools/*.html` 會讀 `LOGICAL_W/LOGICAL_H`）。
開局平面圖（17 張桌子／68 個座位）在 `src/core/state.js` 的 `premiumStarterItems`，排版約束見 `tools/_layout-check.mjs`。

---

## 和柄素材（床材・壁紙）
`assets/wagara-atlas.png` 是一張和柄（ちよがみ）見本帳，遊戲在啟動時自動讀入並**切成 60 種柄**
（自動偵測格子線，切格時會把每格外圍的黑框修掉，接圖才不會出現黑格線）。

- **哪裡選**：`環境設定 → 配色` 最下面的「**和柄（床材・壁紙）**」；
  牆面、地板各一排 swatch（第一格是「無地」＝回到原本的純色）。
- **怎麼貼**：用 `CanvasPattern` 的 `setTransform()` 把柄**投影到等角平面上**
  （地板：世界 x → (32,16)、y → (−32,16)；牆面：橫向 (32,±16)、縱向 (0,−1)；
  基底由 `iso.js` 的 `TILE_W/TILE_H` 推導，所以改解析度時「一個柄佔幾格」不會變），
  所以柄是**一整面連續流過去**的，不是每一格各自貼一張圖（不會有格與格的接縫）。
- 貼了柄之後，那一格只補上**接縫、髒污、明暗與邊界**（`noBase`），
  廚房與洗手間的磁磚、牆上的窗戶／壁燈／踢腳板都維持原本的樣子。
- 選擇會存在存檔的 `state.settings.floorMat / wallMat`，讀檔後自動還原。
- 測試網址：`?floorMat=waga-1-1&wallMat=waga-4-2`（直接貼指定柄，方便截圖與分享）。

---

## 常連客 Cherish（スプライトシート式の客）

`assets/cherish-walk.png`（6 コマの歩行スプライト）を使った新しい客層「**Cherish**」を追加した。

- **客層**：`balance.js` の `CUSTOMER_TYPES.cherish`（名前 Cherish、party `[1,1]`＝いつも一人、
  好み `sweet / dessert / caffeine / premium`、舌が肥えている `taste: 72`、気長 `PATIENCE.cherish`）。
  出現は基礎權重 1.8 のレア客（一般抽選に混ざる）。
- **描き方**：`sim/customer.js` が `appearance.sheet = 'cherish'` を付けると、
  `render/actors.js` がシートから描く（`render/floor.js` の人物パスが自動で切り替わる）。
  - 読み込み時に**背景のベタ色（rgb 110,116,134）をクロマキーで透明化**（縁はアルファを段階的に落として、
    輪郭に灰色のフチが殘らないようにしている）
  - 列の「中身がある範囲」を自動検出して **6 コマに切り出し**、足元基準・32×48（既存の人物スプライト）に
    合わせた倍率 0.75 で描く
  - **歩行は 6 コマ循環**（位置＋模擬フレームから位相を決めるので、同じ場所では同じコマにならない）、
    立ち止まれば 1 コマ目、`W` 方向は左右反転、座っているときは少し下げて椅子に座って見えるようにする
- **効果**：満足して帰ると口コミで評價 +0.25（`sim/rating.js`）。來店時はログに
  「常連の Cherish が來店（今日もおひとり様）」と出る。
- **測試網址**：`?cherish=1`（次の 1 組を Cherish にする／デモ・截圖用。`?cherish=3` で 3 組）
- 驗證：`tools/actor-test.html`（6 コマ切圖・去背・店內繪製をチェック、4 倍の拡大表示つき）
  と `tests/smoke.mjs`（客層の生成・外觀標記・通常抽選での出現）でカバー。

---

## 操作

| 操作 | 說明 |
|---|---|
| `~` | 密技控制台（money／star／unlock／weather／open／close／clear／help） |
| 底部工具列 | 開啟 菜單 / 員工 / 裝潢 / 報表 / 環境 / 系統 面板 |
| **點畫面上的傢俱** | 選取它，並在上方跳出工具列：**移動 / 旋轉 / 更換 / 拆除** |
| **直接拖曳傢俱** | 按住拖到新位置放開就能搬家（位置不合法會擋下來並說明原因） |
| `R` | 旋轉選取的傢俱（椅子會自動面向相鄰的桌子） |
| `M` | 移動選取的傢俱（再點一下平面圖決定位置） |
| `Delete` | 拆除選取的傢俱（退回 50%） |
| `Esc` | 取消選取／取消待擺放 |
| 點畫面上的路人 | 拉客（人氣加成） |
| 點客人 | 顯示他的狀態、心情、等待時間與點的菜 |
| `1x / 2x / 4x / ❚❚` | 遊戲速度（暫停／正常／兩倍／四倍） |
| 面板標題列 | 可拖曳移動視窗 |
| `環境設定 → 配色` | 牆面／地板顏色與**和柄素材**（60 種和柄可貼在床或壁） |

> 買錯傢俱不用整間拆掉重來：點它 → **更換**，就能用同類傢俱就地換掉（舊品退 50%、只收差額），
> 位置與朝向都保留，同桌的客人也不會受到影響。

---

## 已知限制

- 存檔放在瀏覽器 `localStorage`（5 個手動槽 + 每日自動存檔），換瀏覽器不會帶著走。
- 音效與 BGM 由 WebAudio 程序化合成，需要先有一次使用者互動（瀏覽器自動播放政策）。
- 沒有分店系統 —— 與原作相同，只能舉家搬遷。
- **邏輯解析度固定 1600×1000**：自動模式會挑「放得下的最大倍率」——放得下時取整數倍（點對點最銳利），
  視窗比 1600×1000 小的時候允許小於 1 倍（畫布不會被 `#stage` 裁掉，代價是平滑縮放、稍微軟一點）；
  `+`／`-` 可以手動指定倍率，`0` 回到自動。回歸檢查：`node tools/_fit-check.mjs`。
- **十四個地點的網格都是 26×17**：地點差異在大門位置、廚房大小、廁所方位、隔間牆與色調（改 `GRID_W/GRID_H`
  時要一起改 `src/data/locations.js` 的 `gridW/gridH` 與 `src/sim/build.js` 的 `LAYOUT_VARIANTS` 座標）。
- **星級上限是 7**：`src/core/balance.js#MAX_STARS` 是單一來源，`STAR_REQS`、`MENU_LIMIT`、
  顧客組團上限、UI 的星等顯示與 `src/data/events.js` 的 `maxStars` 都跟著它。
