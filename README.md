# TomStore

TomStore 是 Android 下載 App。第一次安裝後，可在 App 內瀏覽 Android APK、桌面軟體、瀏覽器擴充套件及 PWA 四個分類。每天依裝置本機日期，在第一次開啟時自動讀取 GitHub 清單。當天再次開啟會載入上次儲存的清單，按「檢查更新」可手動刷新。刷新失敗時會保留上次的清單。Android 分類用卡片顯示每個軟體。有新版時，名稱旁會出現「可更新」。下載時，原按鈕切換成「停止」，左邊的圓圈持續轉動，並在中央顯示百分比。停止後可重新下載，失敗也可在同一張卡片重試。驗證通過後，APK 保存到「檔案」App 的「下載」資料夾，完成提示會顯示實際檔名，也可按「立即安裝」開啟 Android 系統安裝器。若系統無法寫入「下載」，仍可從已驗證的暫存 APK 立即安裝。

[下載 TomStore Android APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.1.1.0/TomStore-1.1.1.0.apk) · [TomForge 作品頁](https://tomforge.com/projects/tomstore)

第一次安裝 TomStore 時，Android 可能要求允許目前瀏覽器安裝 App。之後由 TomStore 安裝或更新其他 APK 時，由 Android 檢查 TomStore 的安裝權限，並逐個交由 Android 安裝器確認。手機版可瀏覽桌面與擴充套件清單；請用 Windows 版 TomStore 下載及安裝這兩類項目。

作品以卡片顯示。Android 卡片列出發行與安裝狀態，桌面與擴充套件卡片列出支援平台和版號，下載操作置於卡片底部。

Android 版 1.1.2.0 新增「穩定版本／開發版本」篩選，開啟 App 時預設顯示穩定版本。各通道可保留自己的最新版。TomStore 同步 GitHub 發行時依 prerelease 狀態分類。缺少 channel 欄位的舊目錄項目視為穩定版。

Android 版 1.1.1.1 讓上方分類標籤自動換行，三個按鈕保持等高並將文字置中，適用於窄螢幕及放大的系統字體。

## Android App 詳情頁

Android APK 卡片的「查看詳情」會顯示 App 介紹、發行通道、版本、安裝狀態、實機畫面和下載操作。可橫向滑動瀏覽畫面，點按圖片放大，再返回原清單位置。

`MainActivity.java` 使用已驗證的發行清單選取裝置相容版本，並依套件 ID 讀取 `android/app/src/main/assets/listings/` 下的 `about.txt` 與依檔名排序的 WebP 實機截圖。介紹和截圖隨 TomStore 安裝，沒有可用素材時仍可查看版本與下載。新增目錄項目時，請補上套件的公開簡介及 USB 實機畫面。確認畫面無私人資料，並在 `preview-version.txt` 填入取圖版號。

系列圖示取自 `design/app-icons/` 的各 App SVG 母稿，閃電規格由 `design/forge-spark.svg` 定義。各作品以同一母稿匯出 Android 啟動器圖示和 TomStore 的 `listings/<套件 ID>/icon.webp`。TomStore 在卡片與詳情優先顯示同一張圖示。新增目錄項目時一併登錄圖示。驗收以實體機並排核對尺寸、色差及遮罩。

驗證時在穩定與開發通道各開啟一個詳情頁，確認版本、安裝狀態、圖片橫滑、放大、返回原清單及下載入口。

從 1.3.4.1 起，TomStore 改為逐一下載與安裝。每份 APK 驗證雜湊、套件、版號和簽章後，使用者按「立即安裝」，由 Android 檢查安裝來源權限及確認。首次從系統設定開啟來源權限後，回到 TomStore 再按一次「立即安裝」。

## Android PWA 與版本篩選

從 1.3.5.0 起，Android App 使用與網頁相同的四個分類。搜尋可比對目前目錄的 App、版本或平台。版本選單可切換穩定版本、開發版本或全部通道，預設顯示穩定版本。從 1.3.6.0 起，可搭配「最新／全部」選單，只顯示所選通道中的各作品最新版，或檢視目錄已登錄的相容歷史版本。PWA 分類提供 TomForge、TomExplore 和 TomStore，可搜尋名稱與介紹。按「開啟」會交給 Android 瀏覽器，瀏覽器選單可視支援情況安裝或加入主畫面。

## 如何更新已安裝的軟體

- **Android App**。開啟 TomStore 的「Android APK」分類，按「檢查更新」。找到已安裝的 App，按卡片上的「可更新」或詳情頁的「下載更新」。下載並驗證完成後，按「立即安裝」，依 Android 提示確認。若首次需要允許 TomStore 安裝 App，從系統設定返回後再按一次「立即安裝」。
- **Windows 桌面軟體與瀏覽器擴充套件**。在 Windows 版 TomStore 按「檢查更新」，到「桌面應用程式」或「擴充套件」找到作品並按「下載」。從檔案總管開啟已驗證的下載檔，依作品的安裝說明更新。透過 Microsoft Store 或瀏覽器擴充功能商店安裝的版本，請在原商店更新。
- **找不到新版時**。若發行說明標示新版為開發版，將「發行通道」切到「開發版本」或「全部通道」。若目錄尚未登錄該版本，請依作品的正式發行說明確認下載及更新入口。

## 功能索引

| 功能 | 入口、主要檔案與權限 | 驗證 |
| --- | --- | --- |
| PWA、搜尋與版本篩選 | Android 首頁的分類列、搜尋欄和發行通道選單由 `MainActivity.java` 維護。APK 與桌面目錄沿用現有來源和快取。PWA 使用 TomForge 網頁目錄的官方網址，由系統瀏覽器開啟。 | 切換穩定、開發和全部通道，依名稱與版本搜尋。驗證 PWA 清單、搜尋、開啟三個官方網址及窄螢幕排版。 |
| 發行通道與顯示版本 | Android 由 `MainActivity.java` 篩選相容 APK 和桌面清單。Windows 由 `catalog.cjs` 和 `renderer.js` 處理分類、通道及版本。資料來源為 `android.json` 及 `software.json`。 | 選「全部通道＋最新」確認各作品的最新版，切換「全部」核對已登錄的歷史版本和詳細資料。 |
| Android APK 排序 | Android 首頁的「Android APK」清單由 `MainActivity.java` 比對所顯示的目錄版本與系統回報的已安裝版本，依序顯示已安裝有更新、已安裝無更新、待下載。同組依 App 名稱升冪排序，忽略大小寫。 | 同時顯示三種狀態並核對組別及組內名稱順序。切換發行通道、搜尋及「最新／全部」，安裝更新後返回清單，確認卡片依當前狀態重新排序。 |
| 每日目錄刷新 | Android 的 `MainActivity.java` 和 Windows 的 `main.cjs` 依本機日期記錄首次自動刷新，並提供「檢查更新」。Android 工作階段偏好設定與 Windows 使用者資料夾保存原始清單。 | 驗證同日重開、跨日首次開啟、離線保留清單及手動重試。 |
| APK 個別安裝 | Android APK 的卡片與詳情頁由 `MainActivity.java` 下載與驗證，再由「立即安裝」交給 Android 系統安裝器。 | 驗證舊版覆蓋、停止下載、檔案驗證、安裝確認及 Play Protect。 |

## Windows 版

Windows x64 目前版本為 1.0.1.0。安裝前可使用 SHA-256 校驗檔和 TomForge 公開簽章憑證核對安裝程式。

[下載 TomStore Windows x64 1.0.1.0](https://tomstore-downloads.pages.dev/TomStore-1.0.1.0-setup-x64.exe) · [SHA-256 校驗檔](https://tomstore-downloads.pages.dev/TomStore-1.0.1.0-setup-x64.exe.sha256) · [TomForge 發行憑證](https://tomstore-downloads.pages.dev/TomForge-Software-Signing.cer)

[舊版 1.0.0.0](https://tomstore-downloads.pages.dev/TomStore-1.0.0.0-setup-x64.exe) · [舊版 SHA-256 校驗檔](https://tomstore-downloads.pages.dev/TomStore-1.0.0.0-setup-x64.exe.sha256)

Windows 版可查看 Android APK、桌面應用程式和擴充套件。1.0.1.0 可選所有分類，搭配發行通道和「最新／全部」篩選。每天首次開啟自動刷新，另可按「檢查更新」手動刷新。Android 卡片只顯示版本資訊；桌面與擴充套件可下載。檔案經 SHA-256 驗證後儲存，再開啟檔案總管。

將 Windows 版縮至最小視窗尺寸時，「Android APK」分頁在出現垂直捲軸後仍會以雙欄顯示卡片。

在 desktop 執行 npm ci、npm test 和 npm start。執行 npm run package:win 產生簽章安裝包至 desktop/release。簽章腳本預設取自相鄰的 TomTrade 儲存庫，也可用 TOMFORGE_SIGNING_SCRIPT 指定。Windows 套件 ID 為 com.tomforge.tomstore.desktop，顯示版號讀取 desktop/VERSION。

### Windows 發行

用既有的 TomForge 簽章流程執行 `npm run package:win`。驗收安裝後的啟動、版號和 Android APK 分頁，再執行 `node desktop/prepare-download-site.mjs <安裝檔> <新輸出目錄>`，把安裝包與校驗檔準備為 Cloudflare Pages 下載資產。後續發行另傳入上一版的固定正式部署網址，以保留舊版安裝包與校驗檔的入口。

用既有 Wrangler 授權部署至 `tomstore-downloads` 的預覽分支。重下載完整安裝包並核對 SHA-256 後，才部署至 `main`。再次由正式網址核對檔案，再更新 `software.json` 和 TomForge 作品頁。首發走全新安裝，後續發行從前一正式版實際操作「檢查更新」與安裝。

## 桌面軟體與擴充套件

[桌面軟體及擴充套件發行清單](software.json)。Windows 安裝檔保留既有 Authenticode 簽章及公開校驗資料。

### TomCode Windows 發布

完成 TomCode 建置、簽章及安裝驗收後，在最新的 TomStore `main` 執行以下命令。發行說明檔提供 Markdown 條列。發布使用既有 GitHub 登入及 TomForge 公開簽章憑證。

```powershell
powershell -File scripts/Publish-TomCodeRelease.ps1 -Installer <安裝包路徑> -Notes <版本說明路徑> -Apply
```

命令從安裝包讀取四段版號，建立 GitHub Release 與 tag，上傳安裝包、SHA-256 和憑證。公開 Release 會觸發後續的安裝包驗證及同步。新版本列為「開發中」。執行時省略 `-Apply` 可先檢查本機安裝包及說明。

若 Release 已發布，使用下列命令接續同步。重複執行時，已相符的版本不會再寫入。

```powershell
powershell -File scripts/Sync-TomCodeRelease.ps1 -Tag tomcode-windows-v1.1.2.0 -Apply
```

## 建置與驗證

Android 的 TomTower 卡片按套件 ID 使用內建的正式塔樓 Logo，圖檔位於 `android/app/src/main/res/drawable-nodpi/tomtower_logo.png`。在「開發版本」的軟體清單確認 TomTower 標題左側出現塔樓 Logo。未安裝 TomTower 或裝有舊版時皆使用同一張圖。其他 App 圖示沿用現有顯示方式。

Android 11／12 使用串流讀取版本清單及儲存已驗證的 APK。遇到下載失敗時，可在 adb logcat 的 TomStore 標籤查到失敗階段。

使用 JDK 21、Android SDK 36，加入打包排程後從根目錄執行 `scripts/package-apk.ps1` 進行 Release Lint、建置、簽章及 APK 校驗。使用 TomStore 既有的發行金鑰簽署 APK，私鑰和密碼存於 Git 工作樹外。套件 ID 為 `com.tomforge.tomstore`，支援 Android 11 以上。發行時以 `apksigner verify --print-certs` 和 `Get-FileHash` 驗證 APK，再確認至少一台 Android 裝置可開啟目錄及完成系統安裝流程。

## TomStore 版本

| 版本 | 狀態 | 安裝檔 | 功能變更 |
|---|---|---|---|
| 1.3.7.0 | 開發中 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.3.7.0/TomStore-1.3.7.0.apk) | Android APK 依安裝與更新狀態排序，同組依 App 名稱排序 |
| 1.3.6.0 | 開發中 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.3.6.0/TomStore-1.3.6.0.apk) | 最新／全部版本篩選、每日首次開啟刷新 |
| 1.3.5.0 | 開發中 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.3.5.0/TomStore-1.3.5.0.apk) | PWA 分類、目錄搜尋及網頁式版本篩選 |
| 1.3.1.0 | ??? | [?? APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.3.1.0/TomStore-1.3.1.0.apk) | ??????????????? 32 ????? |
| 1.3.0.2 | 開發中 | — | TomTower 主符號置中，閃電維持系列規格 |
| 1.3.0.1 | 開發中 | — | 統一 10 款 App 的商店圖示與系列閃電，詳情頁顯示 App 圖示 |
| 1.3.0.0 | 開發中 | — | Android APK 詳情頁、基本介紹及可放大的 App 截圖 |
| 1.2.1.1 | 開發中 | — | TomTower 卡片使用正式塔樓 Logo |
| 1.1.2.0 | 開發中 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.1.2.0/TomStore-1.1.2.0.apk) | 穩定版本／開發版本篩選，預設顯示穩定版 |
| 1.1.1.1 | 開發中 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.1.1.1/TomStore-1.1.1.1.apk) | Android APK、桌面軟體及擴充套件按鈕等高對齊，標籤置中換行 |
| 1.1.1.0 | 穩定版本 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.1.1.0/TomStore-1.1.1.0.apk) | Android 11／12 串流相容性、已驗證 APK 的安裝備援、桌面與擴充套件由 Windows 版下載 |
| 1.1.0.0 | 歷史版本 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.1.0.0/TomStore-1.1.0.0.apk) | 作品卡片、分類導覽、Tom 系列圖示 |
| 1.0.1.0 | 開發中 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.0.1.0/TomStore-1.0.1.0.apk) | APK 下載進度、檔案安裝提示、新圖示 |
| 1.0.0.0 | 穩定版本 | [APK](https://github.com/tom19961109/TomStore/releases/download/tomstore-android-v1.0.0.0/TomStore.apk) | 首次發行 |

## APK 下載

| App | 版本 | APK |
|---|---|---|
| TomLink | [1.0.0.0](https://github.com/tom19961109/TomStore/releases/tag/tomlink-android-v1.0.0.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomlink-android-v1.0.0.0/TomLink-Android-preview.apk) |
| TomLingo | [0.2.8.0](https://github.com/tom19961109/TomStore/releases/tag/tomlingo-android-v0.2.8.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomlingo-android-v0.2.8.0/TomLingo-0.2.8.0.apk) |
| TomNote | [0.7.0.0（穩定版本）](https://github.com/tom19961109/TomStore/releases/tag/tomnote-android-v0.7.0.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomnote-android-v0.7.0.0/TomNote-0.7.0.0.apk) |
| TomNote | [0.6.2.0（歷史版本）](https://github.com/tom19961109/TomStore/releases/tag/tomnote-android-v0.6.2.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomnote-android-v0.6.2.0/TomNote-0.6.2.0.apk) |
| TomNote | [0.6.1.1（穩定版本）](https://github.com/tom19961109/TomStore/releases/tag/tomnote-android-v0.6.1.1) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomnote-android-v0.6.1.1/TomNote-0.6.1.1.apk) |
| TomNote | [0.6.1.0???? TomRemote ???????????????????????????????? TomRemote 0.2.1.0 APK????](https://github.com/tom19961109/TomStore/releases/tag/tomnote-android-v0.6.1.0) | [?? APK](https://github.com/tom19961109/TomStore/releases/download/tomnote-android-v0.6.1.0/TomNote-0.6.1.0.apk) |
| TomNote | [0.6.0.0](https://github.com/tom19961109/TomStore/releases/tag/tomnote-android-v0.6.0.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomnote-android-v0.6.0.0/TomNote-0.6.0.0.apk) |
| TomRemote | [0.1.19.0](https://github.com/tom19961109/TomStore/releases/tag/tomremote-android-v0.1.19.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomremote-android-v0.1.19.0/TomRemote-Android-0.1.19.0.apk) |
| TomTranslate | [1.2.3.1](https://github.com/tom19961109/TomStore/releases/tag/tomtranslate-android-v1.2.3.1) | [arm64-v8a](https://github.com/tom19961109/TomStore/releases/download/tomtranslate-android-v1.2.3.1/TomTranslate-Android-v1.2.3.1-arm64-v8a.apk) · [x86_64](https://github.com/tom19961109/TomStore/releases/download/tomtranslate-android-v1.2.3.1/TomTranslate-Android-v1.2.3.1-x86_64.apk) |

[Android 更新登錄](android.json)。abis 為空陣列時，APK 沒有限定原生架構。

TomNote 的「檢查更新」讀取 [TomForge 更新清單](https://tomforge.com/downloads/tomnote/update.json)。TomStore 與官網提供相同的已簽章 APK。

TomNote 的「檢查更新」讀取 [TomForge 更新清單](https://tomforge.com/downloads/tomnote/update.json)。TomStore 與官網提供相同的已簽章 APK。

[瀏覽所有 APK 與舊版](https://github.com/tom19961109/TomStore/releases)

## Release 自動同步

各作品完成建置、簽章及安裝驗收後，將已驗證的安裝包放入 TomStore 的 GitHub Release 草稿，再公開該 Release。公開事件會觸發 [Sync published release](.github/workflows/release-sync.yml)，核對資產 SHA-256 和適用的套件檢查，先更新 TomStore 清單，再更新 TomForge 作品頁。新版登錄為「開發中」。Release 說明中的 Markdown 條列會帶入作品頁。

目前接收以下公開發布標籤。

- Android。TomStore、TomLink、TomRemote、TomLingo、TomNote、TomTranslate 使用 `<project>-android-v<四段版號>`。簽章、套件 ID 和架構組合沿用目前清單，多 ABI 同版一起登錄。
- Windows。TomStore、TomCode、TomTrade、TomRPA 使用 `<project>-windows-v<四段版號>`。EXE 核對版號及 TomForge Authenticode。TomRPA ZIP 另核對內含的已簽章 EXE。
- 擴充功能。TomBridge 使用 `tombridge-extension-v<四段版號>`，並核對 ZIP 裡的 manifest 版號。

Actions 的 `Run workflow` 可對已公開的同一個 tag 重新驗證。勾選 `apply` 可補做同步，已相符的版本不會再次寫入。用 Actions 的預設 `GITHUB_TOKEN` 建立 Release 時，在同一個發布工作裡呼叫 `workflow_dispatch` 接續同步。專案來源 repo 的 tag 可照常保留。公開下載交付使用上述 TomStore Release，因此同步清單只需要一個發行來源。

TomForge 以 GitHub OIDC 驗證工作流程的身分。新清單若與已登錄的簽章、架構、版號或公開附件不符，作業會回報錯誤。各 App 穩定更新端點依各自的穩定版驗收流程切換。

### 發行後驗收

1. 確認 Actions 的 `Sync published release` 已完成。從公開入口讀回 `android.json` 或 `software.json`，核對登錄的版號、發行通道與下載網址，並確認 TomForge 作品頁顯示同一版本。
2. 在適用平台的 TomStore 按「檢查更新」，切到該版本的發行通道，確認清單顯示正確版號且能下載。從清單所列的公開網址下載完整檔案並核對 SHA-256，再依平台完成安裝或更新並確認實際安裝的版號。若同一份 APK 已完成覆蓋驗收且公開下載的 SHA-256 相同，可沿用該次安裝和版號結果。若這次也切換了 App 自己的更新端點，另核對該端點和 App 內的更新結果。
3. 若同步或驗收未完成，在發行紀錄寫明受影響的版本與平台、卡住的步驟、錯誤訊息，以及目前可用的正式更新入口。需要補做同步時，從 Actions 的 `Run workflow` 選 `main`，填入同一個已公開的 tag 並勾選 `apply`，再核對受影響的公開入口。

## 專案接入

每次發行使用 `<project>-android-v<versionName>` 標籤。各專案在 TomStore 登錄套件 ID、版號、versionCode、裝置架構、固定下載網址、APK SHA-256 與簽章憑證 SHA-256。發行說明列出版本與附件。

保持既有套件 ID 和發行簽章，新版遞增 versionCode。發行前驗證 SHA-256、APK 簽章與實際安裝。新版發布後，從公開附件重新下載核對，再更新下載目錄及 App 的更新清單。舊版下載網址繼續保留。

App 依自己的套件 ID 和裝置架構選擇更新，在下載後驗證 SHA-256、套件 ID、遞增版號與同一發行簽章，保存到「下載」資料夾後由使用者確認安裝。仍使用原更新端點的版本保留相容的更新清單。

每次登錄新版時，同步更新 updates/ 下的個別 App 更新清單。TomTranslate 依 ABI 提供獨立清單。清單的 url 指向固定版本的 Release 附件，APK 安裝前仍依原 App 流程核對套件、版本、雜湊與簽章。
