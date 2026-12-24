# Что вытащено из штатного APK

Разбор 2026-12-24 через REA `jadx-headless-mcp` 0.7.1, JAR SHA-256 `6e5eacf500b64292bfb73c49797c1958f6ee44646e43e868039ae7feb573ff75`, исходный коммит движка `5844800a486d2248fa949b74c9896285f5b54de2`, Java 21.0.13.1. Пакет `light.co.lightcamera`, 1555 классов.

Штатный APK не содержит `classes.dex`. Образ лежит в `light_camera.odex` со смещения 20644, длина 4699120. Заголовок хранит Adler `0x5fcb06ec`, фактическая сумма байт `0x386ea6da`: ART уже переписал код. REA с исходными байтами загрузил только `light.co.lightcamera.R`. Рабочая копия для декомпилятора — тот же dex с пересчитанными SHA-1 и Adler, упакованный несжатым `classes.dex` в `/tmp/l16-stock-camera/light_camera-dexfixed.apk` (SHA-256 `52a9c30141d982d5d3cc4ef47cfe2e5cc9ea80ff994e31be23c2411863e73743`). В git остаётся исходный dex. Статические инициализаторы падают на опкоде ART `return-void-no-barrier`; REA тогда отдаёт smali.

Живые фокусные с этой же камеры, `media.camera.txt`: `android.lens.info.availableFocalLengths` и `co.light.light_raw.focal_length` равны `2.8`, `7.0`, `15.0` мм. Множитель `ZoomManager.LENS_TO_FOCAL_LENGTH_FACTOR` равен 10, поэтому это 28, 70 и 150 мм экв. Коэффициент зума: `zoom_value / (2.8 × 10)`.

## Превью телевика приложение не выбирает

`calculateFocalLength` (Evidence `ev_558c369716c9dbac84ca872aece43bc41bd7bc14d27140d821154eba417a7b62`) оставляет фокус только при `zoom >= focal[i] / focal[0]` и `i < numberOfLenses - 1`. Последний объектив отбрасывается. На этом ряду:

- до 2,5× запрос `2.8` мм;
- с 2,5× запрос `7.0` мм;
- `15.0` мм не уходит в запрос ни на каком зуме, включая 5,36×.

Демонский порог телегруппы — фокус от 15 мм. Приложение его не передаёт. На 5,36× меняются `co.light.zoom_factor` (полный коэффициент 5,36) и цифровой кроп от 7 мм.

`calculateDigitalLevelBasedOnZoomLevel` (`ev_881d9edf45adfad591558f1329fe642ba079f6470bfe5319215bd486d3f77f49`) идёт циклом `i < numberOfLenses - 1` и каждый раз перезаписывает множитель. Последнее значение считается от 7 мм: при 5,36× это `5.36 / 2.5 ≈ 2.14`. Кроп — активная область, делённая на этот множитель, не кадр 1× с 15 мм.

Среди 1555 классов нет имени с `mask`. Единственное совпадение `Module` — `com.bumptech.glide.module.GlideModule` (`ev_f37df3623e7c7318e007aa147fe64070190011d7abd2bd946788bb6d04d1df20`). Единственный `Sensor` — `light.co.camera.view.proximity.ProximitySensorNotification`. Это поиск по именам классов, не по всем строкам методов.

## Что `performZoom` пишет в превью

Evidence `ev_8265f3ad98d471dfa01cb77834565936b008533d64a548d23c6fb901cb4e2527`. Если `mPrevZoomLevel != mZoomLevel` и колесо не null:

1. `mFocalLength = calculateFocalLength()`. Смена фокуса вызывает `triggerFocusPostZoom()`.
2. `calculateDigitalLevelBasedOnZoomLevel()`, затем `zoomWheel.setZoomLevel()`.
3. `mZoomCroppedView = getZoomRect(mRelativeToPrimeZoomLevel)`.
4. В билдер превью:
   - `CaptureRequest.LENS_FOCAL_LENGTH` = `mFocalLength`;
   - `CaptureRequest.SCALER_CROP_REGION` = этот прямоугольник;
   - `light.co.lightsdk.camera2.CaptureRequest.Builder.setZoomFactor(mZoomLevel)`.
5. `storeZoomValue`, затем `startRepeatingRequestInPreview`.

`setZoomFactor` (`ev_df2c06b25857aba8b7062e22056a5658f19da2e390aa8da14b45540abe77fdd9`) на устройстве Light пишет `Key.CONTROL_ZOOM_FACTOR`. На остальных бросает `UnsupportedOperationException`. Статический инициализатор ключей (`ev_3fe87a5d410fa99b50acfed55e8ae38073b780fb203fcb646a3db22f1e021d60`, smali из-за опкода ART) задаёт ровно эти имена:

| Поле | Имя ключа | Тип |
|---|---|---|
| `CONTROL_ZOOM_FACTOR` | `co.light.zoom_factor` | float |
| `CONTROL_ISO_PRIORITY_MIN_KEY` | `co.light.iso_range_min` | int |
| `CONTROL_ISO_PRIORITY_MAX_KEY` | `co.light.iso_range_max` | int |
| `CONTROL_SHUTTER_PRIORITY_MIN_KEY` | `co.light.shutter_range_min` | long |
| `CONTROL_SHUTTER_PRIORITY_MAX_KEY` | `co.light.shutter_range_max` | long |
| `CONTROL_FOCUS_TYPE` | `co.light.focus_type` | int |
| `CONTROL_STACKED_CAPTURE_STATE` | `co.light.stacked_capture_state` | byte |
| `CONTROL_BURST_FPS` | `co.light.burst_fps` | int |

Ключа выбора модуля или маски потока в этом списке нет.

Прямые вызовы `performZoom` (`ev_71804a9f424300815aa142a2d519de6d1558c32033be85929a32f1fcbf4e8534`), покрытие using-node полное, пять мест:

- `BasePreviewFragment.PreviewGestureListener.onScroll(float, float, boolean)`
- `BasePreviewFragment.PreviewGestureListener.onTouch(MotionEvent, float, boolean)`
- `ImagePreviewFragment.ftuResetZoomOnComplete()`
- `ImagePreviewFragment$1.updateUiAfterTest()`
- `ZoomManager.zoomToNextPrime(float, ZoomWheel)`

## Полоска

`TouchStrip.processEvent` (`ev_04e6ac8e152d8b24d9f032271344f3b4e20db7b5bba393b1be2f7b9257fef049`) возвращает false, если `mIsTouchStripDisabled` или `MotionEvent.getSource() != 1048584` (`SOURCE_TOUCHPAD`). Иначе ставит source `2` и отдаёт событие детектору жестов. Значение настройки по умолчанию — `off`. Полоска сама `performZoom` не вызывает.
