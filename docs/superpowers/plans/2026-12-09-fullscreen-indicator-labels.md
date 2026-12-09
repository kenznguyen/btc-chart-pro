# Gọn nhãn chỉ báo và chọn 2 timeframe trong dialog Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Mỗi panel chỉ báo chỉ hiện một giá trị, và dialog PRICE cho phép chọn riêng timeframe cho cả hai chart.

**Architecture:** Thay đổi cấu hình một price line trong JS của chart. Phần chọn timeframe là state local trong `ChartScreen`, tái dùng `TimeframeSelector` có sẵn và một helper `produceState` nhỏ để subscribe `AppCandleStreams` theo từng khung. Không đụng ViewModel hay state chính.

**Tech Stack:** Kotlin/Jetpack Compose, Lightweight Charts trong WebView, JUnit JVM tests.

**Spec:** `docs/superpowers/specs/2026-12-09-fullscreen-indicator-labels-design.md`

## Global Constraints

- Không đổi file cấu hình build, manifest, dependency.
- Không lưu lựa chọn timeframe của dialog giữa các lần mở.
- Không đụng marker/strategy engine hay chart ở màn hình chính.
- Không commit: working tree đang có phần đổi package `com.example` → `com.kenznguyen` chưa commit; commit lúc này sẽ gộp cả công việc khác.
- Mọi lệnh Gradle chạy qua `proot-distro login ubuntu -- bash -lc '...'` với `ANDROID_HOME=/root/android-sdk`, đường dẫn dự án trong proot là `/data/data/ai.antigem/files/home/AndroidProjects/btc-chart-pro`.

## Review Focus

- ADX histogram vẫn hiện một giá trị; chỉ nhãn của đường ngưỡng biến mất — test source-level trong Task 1 khóa hai thuộc tính này.
- Mở dialog PRICE từ M15 cho cặp mặc định M15/H1; từ khung khác cho `<khung đó>/M15` — test `defaultDialogTimeframes` trong Task 2.
- Chọn khung mới ở chart trên/dưới phải cập nhật nến của chính chart đó, không làm đổi `selectedTimeframe` của màn hình chính — kiểm tra bằng đọc code + thử tay trên APK.
- Đóng rồi mở lại dialog phải về cặp mặc định — kiểm tra bằng thử tay.
- Hai chart DMI/MFIB trong dialog vẫn dùng `state.candles` như cũ — kiểm tra bằng đọc code.

---

### Task 1: Ẩn nhãn của đường ngưỡng ADX

**Files:**
- Modify: `app/src/main/assets/lwc/app.js` — khối tạo `lines.adx.createPriceLine({...})` trong `update()`.
- Test (one-off, không đưa vào repo): `$TMPDIR/adxlabeltest.js`

**Interfaces:**
- Consumes: cấu hình hiện tại của `adxPriceLine` (`axisLabelVisible: true`) và `lines.adx` (`lastValueVisible: true`).
- Produces: `adxPriceLine` có `axisLabelVisible: false`; `lines.adx` giữ `lastValueVisible: true`.

- [ ] **Step 1: Viết test one-off thất bại**

Tạo `$TMPDIR/adxlabeltest.js`: đọc `app.js`, tách khối `lines.adx.createPriceLine({ ... })` bằng regex, assert khối đó chứa `axisLabelVisible: false`, và assert riêng khối `dmiPane.addSeries(LightweightCharts.HistogramSeries, { ... })` vẫn chứa `lastValueVisible: true`. In `PASS`/`FAIL` và `process.exit(1)` khi fail.

- [ ] **Step 2: Chạy test, xác nhận RED**

Run: `node $TMPDIR/adxlabeltest.js`
Expected: FAIL với `expected axisLabelVisible: false`.

- [ ] **Step 3: Sửa cấu hình price line**

Trong khối `lines.adx.createPriceLine({...})`, đổi duy nhất `axisLabelVisible: true` thành `axisLabelVisible: false`. Giữ nguyên `price`, `color`, `lineWidth`, `lineStyle`, `title: 'ADX'`.

- [ ] **Step 4: Chạy lại test, xác nhận GREEN**

Run: `node $TMPDIR/adxlabeltest.js`
Expected: PASS cả hai assertion.

- [ ] **Step 5: Kiểm tra đóng gói asset**

Run lệnh Gradle `assembleDebug --offline`, sau đó `unzip -p app/build/outputs/apk/debug/app-debug.apk assets/lwc/app.js | grep -n 'axisLabelVisible: false'`.
Expected: build SUCCESSFUL và thấy dòng đã đổi trong APK.

### Task 2: Chọn timeframe cho cả hai chart trong dialog PRICE

**Files:**
- Modify: `app/src/main/java/com/kenznguyen/btcchart/ui/ChartScreen.kt` — phần state đầu `ChartScreen`, khối `LaunchedEffect(secondaryTimeframe)`, và nhánh `FullscreenMode.PRICE`.
- Modify: `app/src/test/java/com/kenznguyen/btcchart/ui/ChartScreenStateTest.kt` — thêm test cho helper thuần.

**Interfaces:**
- Consumes: `Timeframe` (`domain/Timeframe.kt`), `AppCandleStreams.observeCandles(symbol, interval, limit)`, `CandleStreamEvent.Candles`, `BtcUsdt.EXCHANGE_SYMBOL`, `BtcUsdt.historyLimit`; component `TimeframeSelector(selected, onSelect, modifier)`.
- Produces: `internal fun defaultDialogTimeframes(primary: Timeframe): Pair<Timeframe, Timeframe>`; `@Composable private fun rememberCandles(timeframe: Timeframe): State<List<Candle>>`; hai biến local `dialogTop`/`dialogBottom` trong `ChartScreen`.

- [ ] **Step 1: Viết test thất bại cho cặp mặc định**

Trong `ChartScreenStateTest.kt`, thêm test `defaultDialogTimeframesUsesM15H1Pair`: assert `defaultDialogTimeframes(Timeframe.M15) == Timeframe.M15 to Timeframe.H1`, `defaultDialogTimeframes(Timeframe.H1) == Timeframe.H1 to Timeframe.M15`, và `defaultDialogTimeframes(Timeframe.D1) == Timeframe.D1 to Timeframe.M15`.

- [ ] **Step 2: Chạy test, xác nhận RED**

Run: `./gradlew testDebugUnitTest --offline --tests "*ChartScreenStateTest"`
Expected: FAIL do `Unresolved reference: defaultDialogTimeframes`.

- [ ] **Step 3: Thêm helper thuần**

Trong `ChartScreen.kt`, ngay sau `statusLabel`, thêm `internal fun defaultDialogTimeframes(primary: Timeframe): Pair<Timeframe, Timeframe> = primary to (if (primary == Timeframe.M15) Timeframe.H1 else Timeframe.M15)`.

- [ ] **Step 4: Chạy lại test, xác nhận GREEN**

Run: lệnh ở Step 2.
Expected: PASS.

- [ ] **Step 5: Thay state secondary bằng helper subscribe riêng**

Bỏ `val secondaryTimeframe = ...`, `var secondaryCandles ...`, và `LaunchedEffect(secondaryTimeframe) { ... }`. Thêm `@Composable private fun rememberCandles(timeframe: Timeframe): State<List<Candle>> = produceState(emptyList(), timeframe) { AppCandleStreams.observeCandles(...).collect { if (it is CandleStreamEvent.Candles) value = it.candles.filter { c -> c.interval == timeframe } } }`. Thêm import `androidx.compose.runtime.produceState` và `androidx.compose.runtime.State`.

- [ ] **Step 6: Thêm 2 biến dialog và 2 bộ chọn**

Trong `ChartScreen`, thêm `var dialogTop by remember { mutableStateOf(state.selectedTimeframe) }` và `var dialogBottom by remember { mutableStateOf(defaultDialogTimeframes(state.selectedTimeframe).second) }`. Trong callback gán `fullscreen = FullscreenMode.PRICE`, gọi `defaultDialogTimeframes(state.selectedTimeframe)` để cập nhật cả hai. Trong nhánh PRICE của `Dialog`, trước mỗi `LwcChart` đặt `TimeframeSelector(selected = dialogTop/dialogBottom, onSelect = { dialogTop/dialogBottom = it })`, và truyền `candles = topCandles/bottomCandles` từ `rememberCandles(...)`. Hai nhánh DMI/MFIB giữ `state.candles`.

- [ ] **Step 7: Chạy toàn bộ test và build**

Run: `./gradlew testDebugUnitTest assembleDebug --offline --console=plain`
Expected: BUILD SUCCESSFUL, không test nào fail.

- [ ] **Step 8: Bàn giao để kiểm tra tay**

Đưa đường dẫn APK mới. Người dùng kiểm tra: mở dialog PRICE từ M15 → thấy M15/H1; đổi từng bộ chọn → nến đổi theo; đóng mở lại → về mặc định; chart màn hình chính không đổi.

## Tự review

- Spec coverage: đủ 2 mục tiêu; non-goal "không lưu lựa chọn" được giữ bằng state local và Step 8.
- Step scan: mỗi bước tạo/gửi đúng một thay đổi hoặc một lệnh kiểm tra; không có "TBD".
- Type consistency: `defaultDialogTimeframes` trả `Pair<Timeframe, Timeframe>` ở cả thiết kế, test và UI; `rememberCandles` trả `State<List<Candle>>`.
- Review Focus: 5 dòng đều có test hoặc bước kiểm tra tương ứng.
- Proportion: plan dài hơn spec khoảng 3 lần do chia thành từng bước kiểm tra, không chứa thân hàm ngoại lệ cần thiết.
