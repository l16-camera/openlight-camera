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

`calculateDigitalLevelBasedOnZoomLevel` (`ev_881d9edf45adfad591558f1329fe642ba079f6470bfe5319215bd486d3f77f49`) идёт циклом `i < numberOfLenses - 1` и каждый раз перезаписывает множитель. Последнее значение считается от 7 мм: при 5,36× это `5.36 / 2.5 ≈ 2.14`. Кроп — активная область, делённая на этот множитель, не кадр 1× с 15 мм. Поле зрения при этом около 150 мм экв., потому что `70 × 2.14 ≈ 150`, но источник кадра — группа 70 мм.

Отметка «150» на колесе — коэффициент `15.0 / 2.8 ≈ 5.36`, не заявка на объектив 15 мм. Демон по запрошенным миллиметрам выбирает превью: меньше 7 мм — широкая группа, от 7 до 15 — группа 70 мм, от 15 мм — группа 150 мм. Запрос 7,0 мм остаётся во второй ветке, маска телегруппы не ставится.

## Openlight запрашивает 15 мм

`light_camera/smali/openlight/co/camera/managers/zoom/ZoomManager.smali` больше не отбрасывает последний объектив. Оба цикла изменены вместе.

`calculateFocalLength` записывает `lenses[i]`, когда `zoom >= focal[i] / focal[0]`, включая индекс 15,0 мм. До 2,5× уходит 2,8 мм, от 2,5× до 5,36× уходит 7,0 мм, на 5,36× уходит 15,0 мм.

`calculateDigitalLevelBasedOnZoomLevel` тоже доходит до последнего объектива. Множитель обновляется только когда зум уже достиг этого фокусного. Иначе более короткий зум затирался бы полным коэффициентом: при 4× последняя итерация записала бы 4 вместо `4 / 2.5`. На 5,36× множитель `5.36 / (15 / 2.8) = 1`. Между 2,5× и 5,36× кроп по-прежнему считается от 7 мм.

`performZoom` по-прежнему кладёт этот фокус в `CaptureRequest.LENS_FOCAL_LENGTH`, прямоугольник `getZoomRect` в `SCALER_CROP_REGION` и полный коэффициент в `co.light.zoom_factor`. На верхней отметке коэффициент остаётся 5,36 рядом с фокусным 15 мм.

## Риски включения превью 150 мм

Правка только в APK: два цикла в `ZoomManager.smali`. Демон и ASIC не меняются. До 5,36× запрос остаётся прежним. Откат — предыдущая сборка. На камеру запрос фокусного от 15 мм и маска превью `00 80 00` не отправлялись.

- Снимок на отметке 150 мм перестанет быть склейкой B+C. Сейчас уходит 7 мм, и демон берёт маску фотозахвата `C0 FF 01`: 11 кадров, группы 70 и 150 мм. Запрос 15 мм переключает фотозахват на `00 F8 01`: 6 кадров, только группа C. Штатный телефото при положении колеса «150» — это как раз B+C при запросе 7 мм.
- Превью телегруппы — один бит `00 80 00`, не вся группа. Какой это модуль, цветной или чёрно-белый C6, по статике не видно. Возможны чёрный экран, зависший поток или монохром.
- `co.light.zoom_factor` останется полным коэффициентом 5,36 рядом с новым фокусным 15 мм. Если демон читает 5,36 как 150 мм экв. от широкого объектива, поле сойдётся. Если применит 5,36 как ещё один кроп уже выбранного телевика, поле уйдёт примерно к 800 мм экв. Сочетание множителя со сменой фокусного на устройстве не проверялось.
- Частичная правка только `calculateFocalLength` оставит старый множитель кропа около 2,14 поверх 15 мм, то есть поле около 320 мм экв.
- Смена фокусного вызывает `triggerFocusPostZoom`. Переход 7 мм на 15 мм может дать паузу превью или промах автофокуса. Длительность этого перехода не измерялась.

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

## Полоска — рабочий код, не заглушка

`light.co.touchstrip.TouchStrip` в 1.3.5.1 сам классифицирует жест и шлёт событие слушателям. Это не пустой класс. Внешнее тело сохранено в `src/TouchStrip.java` (jadx 1.5.7, checksum выключен). Внутренние классы там не декодировались: пустой `<clinit>` падает на опкоде ART `0x73`. Тело runnable флинга снято REA 0.7.1. Полоска сама `performZoom` не вызывает: пять прямых вызовов перечислены выше, `TouchStrip` среди них нет.

Вход — `processEvent` (`ev_04e6ac8e152d8b24d9f032271344f3b4e20db7b5bba393b1be2f7b9257fef049`). Возвращает false, если `mIsTouchStripDisabled` или `MotionEvent.getSource() != 1048584` (`SOURCE_TOUCHPAD`). Иначе ставит source `2` и вызывает `detectLongPressOrProcessEvent`. Конструктор ставит `mIsTouchStripDisabled = true`. `updateTouchStripStatus` читает `device_touchstrip_setting`; и значение по умолчанию, и значение «выключено» — строка `"off"`. Пока настройка off, `GestureDetectorCompat` не создаётся. Событие с другим source, в том числе сырой `sendevent` без `SOURCE_TOUCHPAD`, этот метод отбрасывает.

`detectLongPressOrProcessEvent` на `ACTION_UP` смотрит флаги долгого нажатия. Если был левый или правый long press, шлёт `LONG_PRESS_END` и снимает флаг. Иначе отдаёт событие детектору.

`processScrollEventToDetectSensitiveFling` (`ev_b450543d3a436d74e62b3d3891c209f115984774a61ea2adb86f23c0ecfd2498`): сдвиг меньше −5 px — `SWIPE_RIGHT`, больше +5 px — `SWIPE_LEFT`, между ними возврат. Смена направления останавливает набор и начинает новый. Та же сторона увеличивает `mCurrentScrollEventConsecutiveOccurrences` и прибавляет модуль сдвига к `mCurrentScrollEventsCumulativeDistance`. `startFlingEventDetection` ставит runnable на главный looper через `TIME_DURATION_TO_COUNT_EVENTS` = 400 мс.

`TouchStrip.AnonymousClass1.run` (`ev_e0127b3cb4bb317419100a8693bfce85fdd0163be8400bde041797a25c612981`) повышает серию до флинга, если текущее событие — `SWIPE_LEFT` или `SWIPE_RIGHT` и счётчик подряд идущих событий больше 8. `SWIPE_LEFT` становится `FLING_LEFT`, `SWIPE_RIGHT` — `FLING_RIGHT`. Затем `stopFlingEventDetection` обнуляет счётчик, сумму и событие. Второе сравнение в том же условии тоже читает счётчик событий, а не накопленную дистанцию: `occurrences > THRESHOLD_CUMULATIVE_DISTANCE_IN_DURATION` (350). Поле дистанции этот runnable не читает, и ветка 350 недостижима, потому что `occurrences > 8` уже истинно раньше.

Константы внешнего класса: минимум скролла 5, максимум 150, скорость флинга 6000, длина полоски 800, середина 400, окно тапа от центра 100, порог левого и правого тапа 100, `IS_ENG_BUILD` и `VERBOSE_LOG` оба false. `Event`: `FLING_RIGHT`, `FLING_LEFT`, `LONG_PRESS_START_LEFT`, `LONG_PRESS_START_RIGHT`, `LONG_PRESS_END`, `TAP_LEFT`, `TAP_RIGHT`, `TAP_CENTER`, `SWIPE_LEFT`, `SWIPE_RIGHT`, `UNKNOWN`.

`AnonymousClass3` (`ev_ea8c43ae23bb19ea6367d98515ae545914535f5c5df695c3b2d4632e8f2e817d`) реализует `onDown`, `onFling`, `onLongPress`, `onScroll`, `onShowPress`, `onSingleTapUp`. Тела жестов сняты REA 0.7.1 с того же `light_camera-dexfixed.apk`.

`onScroll` (`ev_a82620833894bd71cde575535c9600ed6a5532de6af4982257b3d4e6a57682bd`) сначала зовёт `processScrollEventToDetectSensitiveFling`. Затем, если сдвиг по X строго между −150 и −5, шлёт один `SWIPE_RIGHT`. Если строго между +5 и +150, шлёт один `SWIPE_LEFT`. Сдвиг на 150 px и больше свайпом не становится. Один callback детектора даёт не больше одного события на сторону.

`onFling` (`ev_9c22ee2c9a879d44a4fb0e897de58b6a2638eba179d9d8b5994df3e5280a37db`): при нулевом `MotionEvent` возврат false. Скорость по X больше 6000 — `FLING_RIGHT` и `stopFlingEventDetection`. Меньше −6000 — `FLING_LEFT`. Между этими порогами возврат false.

`onSingleTapUp` (`ev_61662f1de3908d6a7157738539141f752f81a7f9b227bad086905a6cde0d5f43`) останавливает набор флинга. X от 300 до 500 — `TAP_CENTER`. X меньше 100 — `TAP_LEFT`. X больше 700 — `TAP_RIGHT`.

`onLongPress` (`ev_6a5dcb1ea7228a163a90050e6961e54acc0f4eb59761b1c43bda761f9a9b05d6`) останавливает набор флинга. X меньше 400 — флаг левого долгого нажатия и `LONG_PRESS_START_LEFT`. Иначе правый флаг и `LONG_PRESS_START_RIGHT`.

Единственный вызов `registerEventListener` — `BasePreviewFragment.onDelayedResume` (`ev_d664692c01bcde851bffed1a6e48f9922778e19f3424ae2d10e39f4fff3d238b`). Слушатель `BasePreviewFragment.AnonymousClass6.onEvent` (`ev_63e72cc1c73f93e6963a8c786319c6ee8bcb3521ab5ffacea76bf939313c1c0a`) пишет имя события в лог. Если камера не в простое, событие отбрасывается. Дальше только две ветки: `FLING_RIGHT` вызывает `setZoomToNextPrimeLevel(true)`, `FLING_LEFT` — `setZoomToNextPrimeLevel(false)`. `SWIPE_*`, `TAP_*` и `LONG_PRESS_*` зум не меняют.

`setZoomToNextPrimeLevel` (`ev_31710373004a0959eb58905d9177e5a90203ab00bd463c952e207dc69ab32995`) возвращается сразу, если идёт замер экспозиции или фокусировка. Иначе показывает колесо зума, берёт следующее или предыдущее простое фокусное через `ZoomManager.calculatePrimeLevel` и, если оно отличается от текущего, вызывает `zoomToNextPrime`.

Поэтому в штатном приложении одиночный свайп зума не даёт. Серия больше 8 свайпов в одну сторону за 400 мс становится одним `FLING_*` и прыгает на следующее простое фокусное. Быстрый жест со скоростью за ±6000 делает тот же прыжок сразу.

## Сравнение с Openlight

Текущий код — `src/openlight/co/touchstrip/TouchStrip.java` и слушатель `light_camera/smali/openlight/co/camera/BasePreviewFragment$6.smali`. Вход, порог скорости, зоны тапа и деление долгого нажатия по X = 400 совпадают со штатным APK. `IS_ENG_BUILD` в штатном коде — константа false; в Openlight это `Build.TYPE` равен `eng`.

Отличия:

- Штатный runnable через 400 мс повышает серию до `FLING_*`. Openlight в этом runnable только вызывает `stopFlingEventDetection`. Проведение пальцем больше не прыгает между простыми фокусными.
- Штатный `onScroll` шлёт один `SWIPE` на callback, и слушатель его игнорирует. Openlight копит дистанцию в `emitScrollSteps`: один `SWIPE` стоит 15 единиц полоски. Настройка `device_touchstrip_speed_setting` делает цену 30 для `slow` и 7,5 для `fast`. За один callback уходит не больше 4 событий. В штатном APK этой настройки нет.
- Слушатель Openlight на `SWIPE_RIGHT` вызывает `ZoomManager.setZoom(+1)`, на `SWIPE_LEFT` — `setZoom(-1)`, затем `performZoom`. Это один зубец колеса.
- `TAP_LEFT` и `TAP_RIGHT` в Openlight идут в тот же `setZoomToNextPrimeLevel`, что и флинг. Штатный слушатель на тап по краю зум не меняет.
- `FLING_*` по-прежнему прыгает на следующее простое фокусное. `LONG_PRESS_*` и `TAP_CENTER` зум не меняют ни там, ни там. Событие по-прежнему отбрасывается, если камера не в простое.

## Колесо и мегапиксели совпадают

Дальше по зуму штатный APK и Openlight совпадают. Расхождение остаётся в полоске и в том, что ветка `150mm` на верхней отметке запрашивает 15 мм.

Прыжок флинга идёт по `CameraInfo.SimulatedPrimeFocalLengths`. Штатный `<clinit>` (`ev_cfa22d59aff84295353f1420024446e27ffc06ffe0eb0533267d80a42ed5c7a4`) задаёт четыре значения: `0x1c`, `0x23`, `0x4b`, `0x96`, то есть 28, 35, 75 и 150 мм экв. Openlight в `CameraInfo.SimulatedPrimeFocalLengths` держит тот же ряд. Коэффициенты относительно 28 мм: 1, 1,25, 75/28 ≈ 2,68 и 150/28 ≈ 5,36. Оптических 70 мм в списке прыжка нет. 35 мм остаётся на объективе 2,8 мм. 75 мм уже выше 2,5×, поэтому запрос там 7,0 мм и небольшой кроп. Старт видео в штатном `resetTempZoomLevel` — 28 мм, старт фото — 35 мм. В Openlight те же режимы помечены `isDefault`.

Второй список, `Constants.ZoomPrimeFocalLengths`, объектив не выбирает. Штатный `<clinit>` (`ev_177551cc5d466dcfa34f19765c818e26ea5fb25f961de64d9191d387a946f1ee`) и Openlight `Constants.java` содержат одни и те же восемь отметок: 28, 35, 50, 70, 85, 105, 135, 150. `ScreenGestureListener` через `ZoomManager.enumContains` удваивает шаг жеста, когда текущее число на колесе совпадает с одной из них.

Надпись колеса считает `ZoomWheel.calculateFinishZoomText`: `floor(коэффициент × минимальное фокусное × 10)`. Это эквивалентные миллиметры, их же `getZoomValue` пишет в `zoom_value`.

`CameraInfo.getFinalCaptureResolution` в штатном APK (`ev_cc330a913fe9696499bb5d0fd43e841f6bd767e9b6d71875f41c6a13701bb40d`) и в Openlight сравнивает `zoom_value / 10` со вторым реальным фокусным, 7 мм. С 70 мм экв. берётся множитель BC: `round(15 × 10 × 15 × 10 × 13) = 292500`. На 150 мм это `292500 / 150² = 13`. Ниже 70 мм берётся множитель AB, `round(7 × 10 × 7 × 10 × 13) = 63700`. Формула не смотрит, какая группа реально идёт в превью. `HudLayout` показывает число, только если оно не больше `0x34` (52). На 28 и 70 мм расчёт больше 52, поэтому на экране остаётся строка высокого разрешения, а не само число.

Шаг `setZoom` тоже общий. `CameraInfo` считает его как `(отношение соседних фокусных − 1) / ((разница мм) × 10)`. Между 2,8 и 7,0 мм это около 0,0357 на зубец, между 7,0 и 15,0 мм около 0,0143. На границе коэффициента 2,5 шаг вверх берётся из второй пары, шаг вниз из первой.

## Видео идёт тем же выбором фокусного

Отдельного модуля для видео нет. `calculateFocalLength` не проверяет режим. `VideoController` своё фокусное не задаёт. Превью и запись берут `ZoomManager.getFocalLength()` и тот же `SCALER_CROP_REGION`: `ModeReqMgr.setZoomForPreviewIntially` пишет их в запрос.

Видео отличается только стартовой отметкой. `calculateZoomLevelFromPreference` и `resetTempZoomLevel` при `CameraMode.isVideo()` подставляют 28 мм, то есть коэффициент 1 и группу 2,8 мм. Верх колеса тот же, `getMaxToMinZoomRatio` = 15 / 2,8 ≈ 5,36.

Поэтому в штатном APK и в Openlight до ветки `150mm` видео на отметке 150 мм экв. запрашивает 7,0 мм и кроп около 2,14× с группы 70 мм. Ниже 2,5× запрос остаётся 2,8 мм. Ветка `150mm` этот пропуск снимает без проверки режима, так что видео на верхней отметке тоже уйдёт на 15 мм и кроп 1×.

Отметка 50 мм экв. — это коэффициент `50 / 28 ≈ 1,79`. Порог 2,5× не пройден, поэтому `calculateFocalLength` оставляет 2,8 мм и в фото, и в видео. Кроп `50 / 28 ≈ 1,79`, поле снова около 50 мм. Демон по фокусному меньше 7 мм ставит широкую маску превью, один бит группы 28 мм. Модули 70 и 150 мм на этой отметке не запрашиваются. Число 50 входит только в `ZoomPrimeFocalLengths`: оно удваивает шаг жеста и группу не меняет. Ветка `150mm` эту середину не трогает.

## Таблицы выдержки и ISO

Разбор 2026-12-25 по текущему Openlight, без правки таблиц. Наносекунды — `src/openlight/co/camera/utils/Constants.java`, поле `exposureTimes` и enum `SensitivityValues` / `ShutterSpeedValues`. Подписи колеса — `light_camera/res/values/arrays.xml`, массивы `shutter_value` и `iso_value`. В запрос значение попадает из smali: `ModeReqMgr.getExposureTime` / `getSensitivity`, `ManualModeReqMgr`, `ShutterPriorityModeReqMgr`, `IsoPriorityModeReqMgr`, ключи в `CaptureRequest$Builder.setIsoPriority` и `setShutterPriority`.

Колесо ходит только по этим спискам. И подпись, и наносекунды, и число в запрос берутся по одному индексу. Индекс хранится в префах `shutter_index` и `iso_index`.

### Выдержка

53 ступени, строго по убыванию, от 15 с до 1/8000 с (125000 нс). Каждая запись `exposureTimes` совпадает с подписью `shutter_value`: индекс 0 — ровно 15,000000 с, индекс 52 — ровно 1/8000. Комментарий в `Constants.java` прямо требует сохранить убывающий порядок и одинаковую длину с enum и со строковым массивом: `Util.shutterSpeedIndex` ищет по массиву двоичным поиском.

Ряд округлённый, не ровная треть ступени. Шаг между соседними значениями прыгает около 0,26, 0,32, 0,36 и 0,42 EV. Рядом стоят 1/150 и 1/160: между ними около 0,09 EV.

Подписи, сверху вниз: 15, 12, 10, 8, 6, 5, 4, 3.2, 2.5, 2, 1.66, 1.25, 1, 0.8, 0.6, 0.5, 0.4, 0.3, затем 1/4, 1/5, 1/6, 1/8, 1/10, 1/12, 1/15, 1/20, 1/24, 1/30, 1/40, 1/50, 1/60, 1/80, 1/100, 1/120, 1/150, 1/160, 1/200, 1/240, 1/320, 1/400, 1/500, 1/640, 1/800, 1/1000, 1/1250, 1/1600, 1/2000, 1/2500, 1/3200, 1/4000, 1/5000, 1/6400, 1/8000.

Имена в `ShutterSpeedValues` в двух парах не совпадают с временем на том же индексе. Константа хранит только индекс. Время читается из `exposureTimes[index]`, подпись — из `shutter_value`. Эти четыре имени больше нигде не используются, колесо из-за них не сдвигается.

| индекс | подпись и наносекунды | имя константы |
| --- | --- | --- |
| 16 | 0,4 с | `SHUTTER_SPEED_0_3` |
| 17 | 0,3 с | `SHUTTER_SPEED_0_4` |
| 47 | 1/2500 | `SHUTTER_SPEED_1_3200` |
| 48 | 1/3200 | `SHUTTER_SPEED_1_2500` |

### ISO

15 ступеней, тоже по убыванию. `SensitivityValues` и `iso_value` совпадают: 3200, 2400, 1600, 1250, 1000, 800, 640, 500, 400, 320, 250, 200, 160, 125, 100.

Снизу шаг около 0,32–0,36 EV. Сверху ряд рваный: 3200→2400 около 0,42 EV, 2400→1600 около 0,58 EV. Ступени 2000 в таблице нет.

### Потолок колеса и диапазон сенсора

`dumpsys media.camera` с этой камеры (`media.camera.txt`, сводка в `hidden-features.md`) отдаёт выдержку от 10449 нс (около 1/95700) до 29981853000 нс (29,982 с) и ISO 100…12800. `maxAnalogSensitivity` = 775: с ISO 800 усиление уже цифровое.

`Util.shutterSpeedIndex` всё, что ≥ 15 с, сажает на индекс 0, всё, что ≤ 1/8000, — на последний. Между ступенями значение прилипает к ближайшей по геометрическому среднему: сравнение `mid × next` с квадратом запрошенного времени. `Util.getCurrentIso` делает то же для ISO: ≥ 3200 → индекс 0, ≤ 100 → последний, между ступенями сравнение `iso²` с произведением соседних значений. Интент с 30 с или ISO 6400 поэтому остаётся на краю таблицы. Так вызывают `TestIntentManager` и `ImagePreviewFragment`.

В ручном режиме и в приоритете выдержки выбранная ступень уходит как точный диапазон: одно и то же число и в min, и в max.

- `SENSOR_SENSITIVITY` и `co.light.iso_range_min` = `co.light.iso_range_max`
- `SENSOR_EXPOSURE_TIME` и `co.light.shutter_range_min` = `co.light.shutter_range_max`

В приоритете ISO выдержка другая. `IsoPriorityModeReqMgr` пишет ISO min = max = выбранная ступень, а выдержку — min 0 и max `exposureTimes[0]`, то есть автомату разрешено до 15 с. Полные 30 с сенсора в этот диапазон не входят.

`getExposureTime` и `getSensitivity` при индексе, который `Util.isIndexOutOfRange` считает плохим, сбрасывают преф на `SHUTTER_SPEED_1_30` и `ISO_100`. Сама проверка — `index > length`, где `length` это `maxIndex()` = длина массива, а не последний допустимый индекс. Индекс, равный длине, и отрицательный индекс проверка пропускает. Следующее чтение `exposureTimes` или `forIndex` выходит за границы.

Превью с автоматической экспозицией диапазон обнуляет: `ModeReqMgr.setIsoExposureRange` пишет ISO 0…0 и выдержку 0…0.

### Если удлинять таблицы

Три копии выдержки должны остаться одной длины и в одном убывающем порядке: `exposureTimes`, индексы `ShutterSpeedValues`, строки `shutter_value`. Для ISO — `SensitivityValues` и `iso_value`. Двоичный поиск завязан на убывание. Полезное расширение — выдержка к ~30 с. ISO выше 800 добавляет шум цифрового усиления; продолжение ряда к потолку сенсора — 4000, 5000, 6400, 8000, 10000, 12800. Примет ли HAL приоритетный диапазон 30 с, по дампу не видно: там заявлен диапазон сенсора, а не проверка этих вендорных ключей. На 2026-12-25 камера по USB не отвечала, так что приём HAL не проверен. Таблицы в этом разборе не менялись.

## Зелёный JPEG при фотозахвате в нативном режиме 150 мм

Замер 2026-12-28 на L16 с LightOS 1.3.5.1, пакет `openlight.co.cpreview`,
`preview.telephoto.native=true`. На отметке 150 мм запрос и результат превью
показывают физическое фокусное 15,0 мм и полную область 4160×3120. После спуска
живое превью продолжило показывать сцену и обе панели.

- `L16_00484.lri` сохранился полностью (97 716 472 байта). Заголовок сообщает
  149 мм экв. и опорный C5. В буфере шесть кадров RAW10 4160×3120 от C1–C6.
  Все шесть кадров удалось извлечь в DNG на Mac. Диагностическое превью из C5
  содержит изображение сцены.
- `L16_00484.jpg` сохранился (25 784 байта, 1440×1080), но весь кадр однородно
  зелёный. Та же картинка видна в миниатюре галереи OpenLight. Разбор пикселей
  на Mac даёт один цвет RGB `(0, 135, 0)`.

Для сравнения, штатные снимки `L16_00479`–`L16_00481` на отметке 150 мм с
физическим запросом 7 мм содержат 11 RAW-кадров B1–B5 и C1–C6, опорный B4.
У такого кадра LibCP печатает `img: 1952 x 1464` и около 0,9 с считает YUV.
Живой видоискатель нативного кадра к зелёному JPEG не относится: это отдельный
поток ISP, и сцена на экране остаётся.

### Почему JPEG зелёный, а LRI нет

Разбор 2026-12-29 по логу кадра 2037 и по `/system/bin/light-service` с
`/system/lib64/libcp.so` (LibCP 0.26.3). Миниатюру пишет не приложение.
OpenLight только сохраняет JPEG, который уже отдал HAL.

`mm-qcamera-daemon` собирает LRI и передаёт его в `light-service` вместе с
буфером YUV 1440×1080 (2 404 352 байта, строка 1472, сканлайн 1088). Сервис
логирует размер опорного кадра (`img: 4160 x 3120` на этом снимке), создаёт
`CIAPI::Image` поверх этого YUV и вызывает `DirectRenderer::render()`. LibCP
пишет `GenerateYUV: ERROR Superres not supported in C-mode!` и выходит, не
заполнив буфер. Буфер на камере — свежий `mmap`, то есть нули. JPEG из Y=0, Cb=0, Cr=0 по
целочисленной BT.601 limited даёт ровно RGB `(0, 135, 0)`:

`G = (298×(0−16) − 100×(0−128) − 208×(0−128) + 128) >> 8 = 135`,

R и B уходят ниже нуля и отсекаются. Это не «почти зелёный кадр», а код нулевого
буфера.

HAL ошибку не видит. `light-service` не проверяет возврат `render()` и
сообщает, что YUV готов. `QCamera3PostProcessor::encodeData` кодирует буфер,
`jpegEvtHandle` для кадра 2037 возвращает `status = 0`. Приложение пишет
`Jpeg File saved onComplete: true` и ставит файл миниатюрой галереи.

Отказ сидит в Superres. Индекс опорного модуля читается из объекта по
смещению `+0x44`. Таблица из 16 слов на `0x533680` сводит его к классу:

| Индекс | Класс | Группа |
|---|---|---|
| 0–4 | 0 | A, пять модулей |
| 5–9 | 1 | B, пять модулей |
| 10–15 | 2 | C, шесть модулей |

Класс 0 и 1 проходят. Класс 2 сразу бросает исключение с текстом про C-mode.
Ветки «выключить Superres и демозаить опорный кадр» в этом месте нет.
Опорный B4 штатного снимка попадает в класс 1. Опорный C5 нативного снимка
попадает в класс 2, поэтому YUV остаётся нулевым.

Починить миниатюру внутри OpenLight нельзя: картинка приходит уже готовой из
системного `light-service`. Цветной JPEG на отметке 150 мм остаётся, пока
захват просит 7 мм и остаётся B+C. Цветную миниатюру группы C можно собрать
отдельно, из уже сохранённого RAW опорного C5. Отказ относится к вызову
`DirectRenderer::render` внутри камерного `light-service`, а не ко всей
библиотеке LibCP.

`enabledSuperRes` в `ProcessRequest.smali` пишет поле `mSupportSuperRes` в
Parcel для IPC `IProcessor`. В smali камеры этот метод никто не вызывает.
Зелёный JPEG идёт другим трактом: `light-service` вызывает
`DirectRenderer::Create(1)`, `ApplyTuning(1)` и `render()` в буфер 1440×1080.
Сервис, который читал бы `ProcessRequest`, в прошивке 1.3.5.1 этот кадр не
обрабатывал.

### Настольный libcp на том же LRI

Строка `Superres not supported in C-mode!` есть и в
`Lumen.app` `libcp.dylib`, и в камерном `libcp.so`. Версия обеих — 0.26.3
(`libcp_v_0_26_1-9-g3c966`). Это не значит, что настольный экспорт падает так же.

Прогон 2026-12-29, без новой съёмки, `L16_00484.lri` через
`lightmotiv` `light libcp --format jpg`:

- профиль 1 (MOBILE): `SUCCESS`, холст 4160×3120, 1,7 с, JPEG 2,9 МБ. Не зелёный:
  в уменьшенной копии сотни разных цветов, центр около RGB `(68, 70, 61)`.
- профиль 3 (DESKTOP): тот же холст 4160×3120, 1,7 с, JPEG 2,9 МБ. Картинка
  близка к профилю 1, байты файлов различаются. Ошибки Superres в логе нет.

Холст совпадает с законом из `lightmotiv` `FUSION.md`: на 149 мм
`4160×3120 × (150/150)` уже равен одному модулю, около 13 Мп, и дальше не
растёт. Успех экспорта показывает, что настольный `writeImage` умеет сделать
цветной кадр из C-only LRI. Те же 13 Мп не исключают слияния нескольких
модулей: оно может уменьшить шум и добавить детали или глубину, не меняя
размер. Этот прогон такого слияния не доказывает и не опровергает.

### Тот же DirectRenderer::render на Mac

Прогон 2026-12-29, `libcp.dylib` из Lumen, тот же git `3c966`. Вызов повторяет
`light-service`: `DirectRenderer::Create(1)`, `setInputDataStream` на
`L16_00484.lri`, `ApplyTuning(1)`, затем `Image::Create(1440, 1080, формат 3,
stride 1472, plane 1601536, буфер)` и `DirectRenderer::render(Image&)`.
Буфер заранее заполнен `0xA5`, не нулями.

После `setInput` размер рендерера `4160×3120`, как строка `img:` в камерном
логе. `ApplyTuning(1)` размер не меняет. `render` бросает ровно
`Superres not supported in C-mode!`. Все 2 404 352 байта остаются `0xA5`:
функция не пишет в выход. То же исключение и тот же нетронутый буфер без
`ApplyTuning` и с `ApplyTuning(0)`. Настройка тюнинга этот отказ не включает.

Контроль на штатном `L16_00479.lri` (B+C, опорный B4), тот же вызов и
`ApplyTuning(1)`: размер рендерера `1952×1464`, `render` возвращается, и буфер
перезаписан (от `0xA5` осталось 3 %). Камерная строка `img: 1952 x 1464` для
такого снимка — это тот же размер.

Отказ локализован в `DirectRenderer::render` на C-only. `ApplyTuning(1)` до
него доходит, но отказ не от него. `writeImage` на том же файле этот вызов не
использует и цветной JPEG собирает.
