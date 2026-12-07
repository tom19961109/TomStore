# TomStore

TomStore 集中提供各專案的 Android APK。請從下方的發行頁開啟所需版本，並在 Assets 選擇適合裝置架構的 APK。

## APK 下載

| App | 版本 | APK |
|---|---|---|
| TomLink | [1.0.0.0](https://github.com/tom19961109/TomStore/releases/tag/tomlink-android-v1.0.0.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomlink-android-v1.0.0.0/TomLink-Android-preview.apk) |
| TomLingo | [0.2.4.0](https://github.com/tom19961109/TomStore/releases/tag/tomlingo-android-v0.2.4.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomlingo-android-v0.2.4.0/TomLingo-0.2.4.0.apk) |
| TomRemote | [0.1.18.0](https://github.com/tom19961109/TomStore/releases/tag/tomremote-android-v0.1.18.0) | [下載 APK](https://github.com/tom19961109/TomStore/releases/download/tomremote-android-v0.1.18.0/TomRemote-Android-0.1.18.0.apk) |
| TomTranslate | [1.0.7.0](https://github.com/tom19961109/TomStore/releases/tag/tomtranslate-android-v1.0.7.0) | [arm64-v8a](https://github.com/tom19961109/TomStore/releases/download/tomtranslate-android-v1.0.7.0/TomTranslate-Android-v1.0.7.0-arm64-v8a.apk) · [x86_64](https://github.com/tom19961109/TomStore/releases/download/tomtranslate-android-v1.0.7.0/TomTranslate-Android-v1.0.7.0-x86_64.apk) |

[Android 更新登錄](android.json)。abis 為空陣列時，APK 沒有限定原生架構。

[瀏覽所有 APK 與舊版](https://github.com/tom19961109/TomStore/releases)

## 專案接入

每次發行使用 `<project>-android-v<versionName>` 標籤。各專案在 TomStore 登錄套件 ID、版號、versionCode、裝置架構、固定下載網址、APK SHA-256 與簽章憑證 SHA-256。發行說明列出版本與附件。

保持既有套件 ID 和發行簽章，新版遞增 versionCode。發行前驗證 SHA-256、APK 簽章與實際安裝。新版發布後，從公開附件重新下載核對，再更新下載目錄及 App 的更新清單。舊版下載網址繼續保留。

App 依自己的套件 ID 和裝置架構選擇更新，在下載後驗證 SHA-256、套件 ID、遞增版號與同一發行簽章，交給 Android 系統安裝器。仍使用原更新端點的版本保留相容的更新清單。

每次登錄新版時，同步更新 updates/ 下的個別 App 更新清單。TomTranslate 依 ABI 提供獨立清單。清單的 url 指向固定版本的 Release 附件，APK 安裝前仍依原 App 流程核對套件、版本、雜湊與簽章。
