# rvx-a6 → ReVanced Patcher v22 (Giai đoạn 1)

Phạm vi: chỉ giữ patch **YouTube 17.34.36** + nhóm **`patches/all`** (+ `patches/shared` mà YouTube cần).
`patches/music`, `patches/reddit`, `generator/`, `resources/music` và Java extension của music/reddit đã được gỡ bỏ.

> Chưa biên dịch được trong môi trường làm việc (không có kotlinc/Gradle/mạng). Mọi kiểm tra là kiểm tra tĩnh:
> mọi `import app.revanced.patcher.*` / `com.android.tools.smali.*` đều trùng với import đã dùng trong
> `rv-NEW-patch22` hoặc `rvx-a5-NEW`; mọi import nội bộ đều trỏ tới khai báo có thật; ngoặc cân bằng.

## Build
- Gradle 9.3.1, plugin `app.revanced.patches` 1.0.0-dev.10, patcher 22.0.0, smali 3.0.8 (giống rvx-a5-NEW).
- `extensions/shared` → `extensions/rvxa6-shared` (file `.rve`: `extensions/rvxa6-shared.rve`)
- `extensions/spoof-wifi` → `extensions/rvxa6-spoof-wifi` (file `.rve`: `extensions/rvxa6-spoof-wifi.rve`)
- `desugarlib.rve` → `rvxa6-desugarlib.rve` (sinh từ `rvxa6-shared`, xem `patches/build.gradle.kts`).
- Lệnh build: `./gradlew clean :patches:buildAndroid` (xem `.github/workflows/release.yml`).

## Đổi tên patch
Tên hiển thị ở CLI/Manager có hậu tố ` (A6)`, ví dụ `Add missing resources (A6)`.
- 64 patch YouTube: thuộc tính mới `PatchList.patchName` (= `title + " (A6)"`).
  `PatchList.title` giữ nguyên vì dùng cho trang cài đặt/PatchStatus trong app.
- `GmsCore support (A6)`, `Change version code (A6)`, `Disable edge-to-edge display (A6)`, `Spoof Wi-Fi connection (A6)`.
- Patch không có tên (nội bộ/phụ thuộc) giữ nguyên không tên.

## Chuyển đổi API v21 → v22
| v21 | v22 |
|---|---|
| `execute {}` / `finalize {}` | `apply {}` / `afterDependents {}` |
| `InstructionExtensions.x`, `util.smali.ExternalLabel` | `patcher.extensions.x`, `patcher.extensions.ExternalLabel` |
| `proxy.mutableTypes.MutableMethod/MutableClass/MutableField` | `com.android.tools.smali.dexlib2.mutable.MutableMethod/MutableClassDef/MutableField` |
| `classes`, `proxy(c).mutableClass`, `classBy` | `classDefs`, `classDefs.getOrReplaceMutable(c)`, `classDefs[type]` |
| option `key = / title =` | `name =` (bỏ `key`) |
| `context(BytecodePatchContext)` | `context(context: BytecodePatchContext)` |
| `patch.options["key"]` | option hoist lên top-level (`appIconOption`, `changeSplashIconOption`) |
| `Fingerprint`/`Match` của patcher | `util/fingerprint/LegacyFingerprint.kt` (xem bên dưới) |

### `util/fingerprint/LegacyFingerprint.kt`
~620 fingerprint kiểu v21 được giữ nguyên chỗ gọi. File này cài lại ngữ nghĩa v21 trên `classDefs`:
accessFlags so khớp tuyệt đối, returnType/parameters so khớp tiền tố, `strings` khớp chuỗi con (thứ tự theo lệnh),
opcode có wildcard + fuzzy threshold, `endIndex` là chỉ số *bao gồm*, match đầu tiên theo thứ tự `classDefs` thắng.
Kết quả được cache theo `BytecodePatchContext` (chạy patch lần 2 trong cùng JVM không dùng lại match cũ).

## Sửa lỗi có sẵn trong a6
- `AddMissingResourcesPatch`: thiếu một dấu `)` ở `copyResources(...)` (lỗi cú pháp). Giai đoạn 2 sẽ cải thiện toàn bộ patch này.

## Cần chú ý khi test
1. `rvxa6-desugarlib.rve`: jar lấy `classes1000.dex` từ `extensions/rvxa6-shared/build/intermediates/desugar_lib_dex/release/`.
   Nếu thiếu file này lúc chạy trên Android 6–7 sẽ báo lỗi desugar → gửi mình log.
2. `Disable layout updates` (`LayoutUpdatesPatch.kt`) vẫn là patch không tên như bản gốc a6 (không chọn được). Giai đoạn 2 sẽ xử lý.
3. Nếu build báo lỗi biên dịch, gửi nguyên log: phần lớn sẽ là lỗi nhỏ ở chỗ gọi API v22 mà mình không có compiler để thử.

## Sửa sau lần build thử đầu tiên
- `LithoFilterPatch.kt`: thiếu `import app.revanced.util.fingerprint.methodOrNull`.
- `ShortcutPatch.kt`: option v22 không còn `key`; `key` cũ chính là id shortcut nên giờ ghi rõ theo cặp `"subscriptions" to subscriptions`, ...

## Sửa sau lần chạy CLI đầu tiên (fix2)
**1. Va chạm tên lớp khi nạp chung nhiều bundle** (`IncompatibleClassChangeError: ... cannot inherit from sealed class ...Hook`)
CLI nạp nhiều `-bp` qua cùng một class loader. a6 và bundle chính thức có 23 lớp trùng tên đầy đủ
(`app.revanced.util.BytecodeUtilsKt`, `...video.playerresponse.Hook`, ...), nên lớp của bundle nạp trước thắng.
- Toàn bộ package Kotlin của a6 chuyển sang vùng tên riêng:
  `app.revanced.patches` → `app.revanced.rvxa6.patches`, `app.revanced.util` → `app.revanced.rvxa6.util`.
- Tài nguyên đóng gói cũng nằm dưới gốc riêng: `resources/youtube/...` → `resources/rvxa6/youtube/...`
  (đọc qua `BUNDLED_RESOURCE_ROOT` trong `util/ResourceUtils.kt`). Các chuỗi `"youtube/..."` trong patch giữ nguyên.
- Extension Java (`app.revanced.extension.*`) không đổi: lớp của a6 nằm trong `rvxa6-*.rve`; xung đột chỉ xảy ra nếu bật
  patch chính thức dùng cùng tên lớp extension (các patch trong file bat không dùng `shared.rve`).

**2. `Extension "extensions/rvxa6-desugarlib.rve" not found`**
`jar` đang trỏ cứng tới `desugar_lib_dex/release/classes1000.dex` (đường dẫn của AGP cũ). Giờ `patches/build.gradle.kts`:
- tìm `**/desugar_lib_dex/**/*.dex` hoặc `**/classes1000.dex` trong `extensions/rvxa6-shared/build`;
- kích hoạt tác vụ `l8DexDesugarLib*` của module extension nếu có;
- nếu không tìm thấy thì **dừng build ngay** và in danh sách tệp `.dex` đang có, thay vì để lỗi lộ ra lúc chạy CLI;
- ghi đè thủ công: đặt `rvxa6-desugarlib.rve` (lấy từ `desugarlib.rve` của một bản a6 gốc) vào
  `patches/src/main/resources/extensions/` thì sẽ dùng tệp đó.
Các lỗi `lateinit property rvxSettingFile` / `has failed previously` trong log cũ đều chỉ là hệ quả của lỗi này.

## Sửa sau lần chạy CLI thứ hai (fix3)
Log chỉ còn 3 patch lỗi logic (`Spoof streaming data` lỗi vì `AudioTracksHook`, `Miniplayer`, `Remove background playback restrictions`).
- **Khớp chuỗi của fingerprint**: shim khớp theo *chuỗi con* nên `"raw"` và `"appName"` khớp nhầm phương thức khác
  (`Lcqv;->p()` thay vì `Lxvf;->O(...)`; `Lpdq;->toString` thay vì `Lwrv;->a`). Đã kiểm chứng trên smali 17.34.36
  bằng bộ mô phỏng fingerprint: khớp CHÍNH XÁC trước, chỉ khi không có kết quả chính xác mới khớp chuỗi con
  (chỉ `ConversionContext{container` và `playerControlsVisibilityModelFingerprint` cần nhánh dự phòng này).
- **`by navigate(...)`** (BackgroundPlaybackPatch): v22 dùng `navigate(method).to(index).stop()`.

## Launch guard (fix4)
Nhóm patch chống crash lúc khởi động lấy từ Nai64Patches (Morphe), gộp vào `Settings for YouTube (A6)`
(không tạo patch riêng). Mã nằm ở `youtube/utils/settings/LaunchGuard.kt`, mỗi mục là một option bật/tắt:

| Option | Gốc (Morphe) | Việc làm |
|---|---|---|
| Guard: clear split metadata | Clearing Split Metadata | bỏ thuộc tính/metadata split-install (thêm cả `isSplitRequired` ở `<application>`) |
| Guard: repair export flags | Repair Missing Component Export Flags | thêm `android:exported` còn thiếu. **Khác gốc**: ghi `true` (gốc ghi `false` cho mọi thành phần không phải launcher, sẽ làm hỏng deep link/share target) |
| Guard: relax required libraries | Relax Required Libraries | `<uses-library android:required="false">` |
| Guard: unmark test only | Unmark Test Only | bỏ `android:testOnly` |
| Guard: extract native libs | Force Extract Native Libs | `android:extractNativeLibs="true"` |
| Guard: disable heap pointer tagging | Disable Heap Pointer Tagging | `android:allowNativeHeapPointerTagging="false"` |
| Guard: VM safe mode | VM Safe Mode | `android:vmSafeMode="true"` (tắt tối ưu AOT/JIT, chậm hơn) |

Mặc định tất cả bật để thử nghiệm. Chưa chép các patch bytecode của Nai64 (Disable StrictMode, v.v.) vì chúng không liên quan
tới lỗi nạp lớp lúc khởi động.

## Launch guard mở rộng (fix5)
Thêm 3 option (vẫn nằm trong `Settings for YouTube (A6)`, không có patch mới) và mở rộng một option:
`Guard: relax hardware features` (`<uses-feature required=false>`), `Guard: remove ad services entries`
(quyền AdServices/AD_ID + metadata `android.adservices.*`), `Guard: allow clearing app data` (`allowClearUserData`),
và `Guard: relax required libraries` giờ bao cả `<uses-native-library>` (gộp luôn "Relax Shared Libraries" của Nai64,
vốn trùng chức năng với "Relax Required Libraries").
Không chép: 32 patch bytecode của Nai64 (hook kết quả của API hệ thống như isInstantApp/isPackageSuspended...),
Trust User CAs, Disable Battery Optimization Prompt, Disable Facebook SDK Auto-Init (không liên quan lỗi nạp lớp).

### Kiểm chứng trên APK đã vá (youtube-17.34.36-appliedPatches)
- `rf.iueuq...bwnxtpvhjwsnbpucpz` và `YouTubeTikTokRoot_Application` đều có trong dex và GIỐNG HỆT bản gốc.
- Manifest đã sạch: không còn split metadata, mọi `<uses-library>` là `required=false`, 0/15 thành phần thiếu `android:exported`.
- Tổng class = gốc + 2.478 class extension; không class nào của app bị mất.
=> Lỗi nạp lớp không xuất phát từ manifest hay từ logic patch; cần log ART để biết dex nào bị từ chối.

## Launch guard – nửa bytecode (fix6)
Các patch `Bypass ...` của Nai64 từng khớp thật trên YouTube (log Morphe: 4 / 1 / 1 / 1 vị trí) được gộp vào phần bytecode của
`Settings for YouTube (A6)` (`LaunchGuardBytecode.kt`), mỗi cái là một option:
`Guard: bypass instant app` (`PackageManager.isInstantApp` → false), `Guard: bypass keyguard secure`
(`KeyguardManager.isKeyguardSecure` → false), `Guard: bypass overlay detection` (`Settings.canDrawOverlays` → true),
`Guard: bypass package suspended` (`PackageManager.isPackageSuspended` → false).
Cách làm: `invoke-* ...()Z` + `move-result vX` → `const/16 vX, 0|1` + `nop` (dùng `const/16` thay `const/4` của Nai64
để thanh ghi > v15 không làm hỏng smali). Đã đối chiếu trên smali 17.34.36: đúng 4/1/1/1 điểm gọi, đều có `move-result`.
Lưu ý: bật `overlay detection` có thể làm YouTube thử mở cửa sổ nổi khi chưa có quyền; nếu lỗi thì tắt mục đó trước.
