# Stock Light camera 1.3.5.1

Pulled from L16 `LFCLHMB7C0700105` on 2026-12-24. Package `light.co.lightcamera`, versionName `1.3.5.1_0118_00025263`, versionCode 10. The APK has no `classes.dex`. The code is the oat-embedded dex in `light_camera.odex`.

| File | SHA-256 |
|---|---|
| `light_camera.apk` | `199b99ac0c38dede3195428ccd1f6a84bef526b10532e27e68fa4312b685be8d` |
| `light_camera.odex` | `e6620d3eaaff7cf142af69647895b58b21f41741a94157cdd16850f5d910e517` |

`classes.dex` is the single `dex\n035` image at odex offset 20644, length 4699120. The header checksum is `0x5fcb06ec`. The Adler32 of the stored bytes is `0x386ea6da`, because ART rewrote the dex inside the oat. jadx 1.5.7 loads it with `-Pdex-input.verify-checksum=no`. Empty methods fail on opcode `0x73` (ART quickened return). `src/ZoomManager.java` and `src/TouchStrip.java` are that decompilation.

`media.camera.txt` is `dumpsys media.camera` from the same device. Advertised focal lengths, both `android.lens.info.availableFocalLengths` and `co.light.light_raw.focal_length`:

`2.8`, `7.0`, `15.0` mm.

`ZoomManager` multiplies by 10, so those are 28, 70 and 150 mm equivalent. Stock `calculateFocalLength` never selects the last entry, so a request at 5.36× still sends 7.0 mm and a 2.14× crop of the 70 mm group. Openlight's `ZoomManager.smali` now selects 15.0 mm at that zoom and sets the crop ratio to 1. The stock app therefore never asks for the 15.0 mm tele preview. Video uses the same focal-length function: it starts at 28 mm and, in the stock app, still sends 7.0 mm with a 2.14× crop at 5.36×. At 50 mm equivalent the request stays 2.8 mm with about a 1.79× crop of the wide group. `TouchStrip` is real gesture code. A drag emits swipes that the stock listener ignores until more than eight in 400 ms become one fling and jump to the next prime focal length. Openlight steps the wheel by distance instead, and keeps the prime jump for a fast fling and an edge tap. The fling stops are 28, 35, 75 and 150 mm equivalent in both apps. The eight named primes used to double a pinch step are the same too, and so is the megapixel formula, which switches at 70 mm equivalent and prints 13 at 150. The pref `device_touchstrip_setting` defaults to `off`, and `processEvent` accepts only `SOURCE_TOUCHPAD` (`1048584`). The shutter wheel is 53 descending steps from 15 s to 1/8000 s, and ISO is 15 steps from 3200 down to 100. Both stop short of the sensor range (about 1/95700…30 s and ISO 100…12800; analog gain ends near ISO 775). Manual and shutter-priority requests send the chosen step as both the min and the max of `co.light.shutter_range_*` and `co.light.iso_range_*`. ISO priority allows the shutter from 0 to 15 s. Details, vendor keys, and the REA evidence are in `notes.md`.
