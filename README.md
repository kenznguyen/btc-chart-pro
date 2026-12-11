# BTC Chart Pro

App Android xem chart **BTCUSDT.P** (Binance USDⓈ-M Futures) realtime kiểu TradingView,
đồng thời mô phỏng hai chiến lược RSI và MFI trên một tài khoản chung. App chỉ xem dữ liệu
và mô phỏng, không đặt lệnh thật và không cần API key.

## Tính năng

- 6 khung thời gian: `1m 5m 15m 1h 4h 1D`, lịch sử tối đa 3000 nến (REST phân trang
  1500 nến/request) + stream realtime (WebSocket), có cache nến trên đĩa dự phòng khi mất mạng.
- Chart Lightweight Charts chạy trong WebView với ba panel: giá kèm Bollinger Bands,
  ADX + MFI & %B gộp chung, và Volume kèm RSI.
- Chạm đôi vào từng panel để mở màn hình toàn màn hình: panel giá hiện hai chart theo
  khung thời gian chọn riêng, panel ADX/MFI phóng to theo vùng chọn.
- Các công tắc đóng/mở Bollinger Bands, ADX, MFI & %B, Volume và RSI áp dụng ngay khi gạt.
  Tham số BB period/độ lệch chuẩn và ngưỡng ADX vẫn áp dụng qua nút Áp dụng.
  Legend góc trái chỉ hiện indicator đang bật và có thêm giá trị RSI.
- Hai chiến lược song song trên một tài khoản mô phỏng dùng chung:
  RSI cắt 30/70, TP khi RSI đạt 76/24 và ROE ≥ 5%;
  MFI combined cắt 10/60 khi vào lệnh, TP khi combined vượt 0.9 với LONG hoặc xuống dưới 0.1 với SHORT,
  không xét ROE. Mỗi nhóm lệnh gắn nguồn (`RSI`/`MFI`) trên marker và thông báo.
- Marker sự kiện dạng nhãn có màu theo nguồn và loại lệnh, tự gom các nhãn trùng nến thành `x2`.
  Chạm vào marker để xem chi tiết vị thế.
- Báo cáo chiến lược gồm thống kê theo từng nguồn, tỉ lệ thắng, PnL ròng, phí và funding đã trả,
  đường equity, drawdown lớn nhất, walk-forward theo cửa sổ 30 ngày và nhật ký giao dịch.
  Dữ liệu báo cáo được lưu trong cache cùng event nên mở app lại xem được ngay.
- Cảnh báo chiến lược chạy bằng foreground service theo dõi M15 + H1: lọc theo
  `Off/Entry/Exit/All`, bật/tắt riêng LONG/SHORT và từng loại sự kiện, âm thanh/rung,
  lịch sử trong app, action `Tắt 1 giờ` và `Mở chart` trên notification.
- Dark mode theo hệ thống, nhớ mức zoom riêng cho từng khung thời gian.
- Không cần API key: chỉ dùng dữ liệu công khai của Binance, gồm cả funding rate thật khi tải được.

## Yêu cầu

- Android 7.0+ (`minSdk 24`).
- JDK 17+ và Android SDK 37 để build.

## Build và chạy

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Kiểm tra chất lượng:

```bash
./gradlew testDebugUnitTest lint
node --test tools/pane.test.mjs tools/app-update.test.mjs
```

## Ký bản release

Bản release dùng keystore riêng. Khai báo trong `local.properties` (đã git-ignore) hoặc biến môi trường:

```properties
RELEASE_STORE_FILE=/duong/dan/release.jks
RELEASE_STORE_PASSWORD=...
RELEASE_KEY_ALIAS=...
RELEASE_KEY_PASSWORD=...
```

Thiếu cấu hình thì `assembleRelease` báo lỗi; có thể build tạm bằng debug key với `-PallowDebugSigning`.

## CI / Release

Workflow `.github/workflows/android.yml`:

- push `main` / pull request: chạy test JS cho chart, unit test, lint và build debug ở job chỉ có quyền đọc.
- push tag `v*`: build APK release có ký, tải lên artifact ở job build, rồi job release riêng
  có quyền ghi mới tạo GitHub Release.

Repository secrets cần có: `RELEASE_STORE_BASE64`, `RELEASE_STORE_PASSWORD`,
`RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`.

## Kiến trúc

```
app/src/main/
  assets/lwc/                 chart JS (Lightweight Charts, pane.js, app.js)
  java/com/kenznguyen/btcchart/
    data/                     REST + WebSocket Binance, cache đĩa, merge, retry, shared streams, funding
    domain/                   Candle, Timeframe, merge
    chart/lwc/                chỉ báo, tín hiệu volume, WebView host
    chart/webview/            payload JSON gửi JS, bridge
    strategy/                 StrategyEngine mô phỏng Entry/DCA/TP/SL, backfill, state JSON, thống kê
    notification/             foreground service, alert settings, lịch sử, âm thanh
    ui/                       Compose UI, ViewModel, các sheet cài đặt/báo cáo/nhật ký
  res/                        strings, theme, icon
app/src/test/                 JVM unit tests
tools/                        Node test cho logic chọn panel và App.update của chart JS
```

## Chỉ báo và cách đọc

### Bollinger Bands & %B

- **Dải Bollinger**: SMA 20 của close ± 2 độ lệch chuẩn (dân số). Vẽ ở panel giá chính.
- **%B**: vị trí giá trong dải, `(close − lower) / (upper − lower)`; 1 = chạm dải trên, 0 = chạm dải dưới.
- **Cách đọc**: giá chạm/vượt dải trên là quá mua ngắn hạn, dưới dải dưới là quá bán; dải co hẹp
  là biến động thấp, dải mở rộng là biến động tăng.

### ADX trong panel DMI

- Chỉ vẽ histogram ADX (14). Hai đường +DI/−DI không vẽ riêng nhưng vẫn được dùng
  cho bộ lọc xu hướng, vùng màu ADX và điều kiện đảo chiều của Soft SL.
- **Cách đọc**: ADX > 20 và đang tăng → xu hướng đáng tin; `+DI > −DI` là xu hướng tăng,
  ngược lại là giảm. ADX thấp là thị trường đi ngang.

### MFI & %B

- **MFI(14)**: money flow index từ HLC3 và volume, chuẩn hoá `(MFI − 20) / 60`.
- **Price %B**: Bollinger %B (20, 2) trên HLC3.
- **Combined**: kết hợp MFI và Price %B; > 1 là quá mua, < 0 là quá bán.
- **Cách đọc**: Combined cắt lên/vượt ngưỡng cao cảnh báo quá mua; cắt xuống ngưỡng thấp cảnh báo quá bán.

### Volume & RSI

- Cột volume tô màu theo mức đột biến so với SMA 20: vượt 1.5 độ lệch chuẩn là mức nhẹ,
  vượt 2.5 là mức mạnh, và đậm nhất khi biên nến nhỏ so với ATR (dấu hiệu kiệt sức).
  Đường vàng là SMA 20 của volume.
- **RSI (14)** của chiến lược RSI được vẽ trong cùng panel bằng thang riêng bên trái,
  có hai mốc tham chiếu 30 và 70. RSI dùng để đọc tín hiệu cắt 30/70 và vùng chốt lời 76/24.

### StrategyEngine (mô phỏng)

Thứ tự xử lý trong mỗi nến M15 đã đóng:

1. Khớp các lệnh chờ còn tồn từ state cũ nếu có.
2. **Entry**: chỉ mở khi chưa có nhóm đang mở cùng nguồn, cùng chiều với mọi nhóm hiện có,
   chưa quá một entry trong cùng bucket 1 giờ và còn đủ margin theo guard equity.
3. **DCA**: xét từng nhóm chưa dùng DCA theo thứ tự vào lệnh tăng dần.
4. **TP**: đóng tại giá đóng nến tín hiệu đối với nhóm đạt điều kiện.
5. **Emergency SL**, rồi **Soft SL**, rồi thanh lý toàn bộ nếu equity không còn dương.

- Entry: M15 RSI cắt qua 30/70 (lọc H1: `+DI`/`−DI` đúng hướng, ADX > 20) hoặc MFI%B combined cắt lên 10/60
  với LONG / cắt xuống 50/60 với SHORT (lọc H1: `+DI`/`−DI` đúng hướng, ADX > 30).
- Entry, DCA và TP khớp tại **giá đóng của nến tín hiệu** (đã tính trượt giá 5 bps).
  Emergency SL và Soft SL khớp tại giá stop, hoặc tại giá mở nến nếu nến gap qua stop.
- TP theo nguồn của nhóm: nhóm RSI khi RSI đạt 76/24 và ROE ≥ 5%; nhóm MFI khi
  MFI%B combined vượt 0.9 với LONG hoặc xuống dưới 0.1 với SHORT, không xét ROE.
- DCA khi ROE ≤ −20%, ADX M15 > 45, RSI hồi đúng hướng (LONG: RSI > 20 và tăng;
  SHORT: RSI < 80 và giảm), đồng thời H1 không đảo chiều mạnh ngược vị thế.
  Mỗi nhóm chỉ DCA tối đa một lần, với margin đúng bằng margin của entry đầu.
- Soft SL khi giá chạm ngưỡng ROE −35%, H1 đảo chiều với ADX H1 > 35 và hai nến M15
  liên tiếp ngược hướng vị thế; Emergency SL ở −90% ROE.
- Đòn bẩy: RSI x13, MFI x13; phí taker 0,05%/chiều, trượt giá 5 bps, funding tính theo
  funding rate thật của Binance khi tải được và dùng lãi suất dự phòng cấu hình khi không có.
  Chỉ mô phỏng, không đặt lệnh.
- **Giới hạn vị thế**: tối đa 1 nhóm đang mở cho mỗi chiến lược (RSI/MFI), tối đa 10 nhóm dự phòng,
  chỉ mở cùng chiều. Mỗi entry mới dùng margin bằng 10% số dư đã chốt PnL và chịu guard equity tích lũy.
- **Đóng theo nhóm**: Emergency, Soft và TP chỉ đóng các nhóm tự đạt điều kiện theo `avgEntry` riêng,
  không đóng toàn bộ tài khoản. Nếu equity về 0 hoặc âm thì thanh lý mọi nhóm và số dư sàn ở 0.
- State JSON lưu danh sách `positions` và `pendingOrders`; mỗi event có `groupKey` để phân biệt
  nhiều nhóm trong cùng một nến và `source` (`RSI`/`MFI`) để phân loại chiến lược.
  State và khóa chống gửi trùng được ghi đồng bộ để không bị trùng thông báo sau khi tiến trình bị giết.

### Cảnh báo chiến lược

- `AlertMode`: `Off` không báo, `Entry` chỉ Entry/DCA, `Exit` chỉ TP/SL, `All` tất cả.
- Có thể tắt riêng LONG/SHORT và từng loại: Entry, DCA, Take Profit, Soft SL, Emergency SL.
- Chọn âm thanh/rung; notification có action tắt cảnh báo 1 giờ hoặc mở chart.
- Foreground service theo dõi M15 + H1, lưu state/vị thế và chống gửi trùng trong SharedPreferences.
- Android có thể giới hạn thời gian chạy nền cho foreground service loại data-sync;
  mở lại app để khởi động dịch vụ khi cần.

### Đọc nhanh

1. Xu hướng: ADX (ADX > 20, +DI so với −DI ở bộ lọc) và chiều của các vùng màu trong panel ADX/MFI.
2. Vị trí giá: Bollinger Bands và %B.
3. Động lượng dòng tiền: MFI & Combined.
4. Kiệt sức và tín hiệu vào lệnh: cột volume đột biến trong panel Volume và đường RSI cắt 30/70.

## Ghi chú

- App chỉ xem dữ liệu: không đặt lệnh, không order book, không lưu API key.
- Dữ liệu Binance có thể trễ hoặc gián đoạn; đây không phải lời khuyên đầu tư.
