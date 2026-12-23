package co.openlight.moduleprobe;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.util.Size;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Constructor;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ProbeActivity extends Activity {
    private static final String TAG = "L16ModuleProbe";
    private Handler worker;
    private HandlerThread thread;
    private TextView status;
    private CameraDevice camera;
    private CameraCaptureSession session;
    private final ImageReader[] readers = new ImageReader[3];
    private final long[] counts = new long[3];
    private final String[] frameInfo = {"Waiting", "Waiting", "Waiting"};
    private String metadata = "";
    private int consecutiveFailures;
    private File rawFile;
    private int generation;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        for (String mode : new String[]{"Two YUV outputs", "Single RAW10 + JPEG"}) {
            Button button = new Button(this);
            button.setText(mode);
            button.setOnClickListener(v -> requestProbe(mode.equals("Single RAW10 + JPEG")));
            layout.addView(button);
        }
        status = new TextView(this);
        layout.addView(status);
        setContentView(layout);
    }

    @Override protected void onResume() {
        super.onResume();
        thread = new HandlerThread("module-probe");
        thread.start();
        worker = new Handler(thread.getLooper());
        if (getIntent().hasExtra("raw")) requestProbe(getIntent().getBooleanExtra("raw", false));
    }

    @Override protected void onPause() {
        worker.post(this::closeProbe);
        thread.quitSafely();
        super.onPause();
    }

    private void requestProbe(boolean raw) {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
            show("Grant camera permission, then select an output mode.");
            return;
        }
        worker.post(() -> openProbe(raw));
    }

    private void show(String message) {
        Log.i(TAG, message);
        runOnUiThread(() -> status.setText(message));
    }

    private void closeProbe() {
        generation++;
        if (session != null) session.close();
        if (camera != null) camera.close();
        session = null;
        camera = null;
        for (int i = 0; i < readers.length; i++) {
            if (readers[i] != null) readers[i].close();
            readers[i] = null;
        }
    }

    private void openProbe(boolean raw) {
        closeProbe();
        Arrays.fill(counts, 0);
        consecutiveFailures = 0;
        Arrays.fill(frameInfo, "Waiting");
        metadata = "";
        rawFile = null;
        int run = generation;
        try {
            CameraManager manager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            String[] ids = manager.getCameraIdList();
            if (ids.length == 0) throw new IllegalStateException("No camera IDs");
            CameraCharacteristics info = manager.getCameraCharacteristics(ids[0]);
            StreamConfigurationMap streams = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
            if (streams == null) throw new IllegalStateException("Missing stream configuration");
            readers[0] = makeReader(0, streams, ImageFormat.YUV_420_888, 640, run);
            readers[1] = makeReader(1, streams, raw ? ImageFormat.RAW10 : ImageFormat.YUV_420_888,
                    raw ? Integer.MAX_VALUE : 1280, run);
            if (raw) readers[2] = makeReader(2, streams, ImageFormat.JPEG, 3840, run);
            show("Camera IDs " + Arrays.toString(ids) + "\nConfiguring " + (raw ? "Single RAW10 + JPEG" : "two YUV outputs"));
            manager.openCamera(ids[0], new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice device) {
                    if (run != generation) { device.close(); return; }
                    camera = device;
                    configure(device, run, raw);
                }
                @Override public void onDisconnected(CameraDevice device) {
                    device.close();
                    if (run == generation) fail("Camera disconnected");
                }
                @Override public void onError(CameraDevice device, int error) {
                    device.close();
                    if (run == generation) fail("Camera error " + error);
                }
            }, worker);
        } catch (Exception e) {
            fail(e.toString());
        }
    }

    private ImageReader makeReader(int index, StreamConfigurationMap map, int format, int width, int run) {
        Size[] sizes = map.getOutputSizes(format);
        if (sizes == null || sizes.length == 0) throw new IllegalStateException("Unsupported format " + format);
        Size size = sizes[0];
        for (Size option : sizes) {
            if (Math.abs(option.getWidth() - width) < Math.abs(size.getWidth() - width)) size = option;
        }
        ImageReader reader = ImageReader.newInstance(size.getWidth(), size.getHeight(), format, 2);
        reader.setOnImageAvailableListener(source -> {
            if (run != generation) return;
            try (Image image = source.acquireNextImage()) {
                if (image == null) return;
                counts[index]++;
                if (index == 1 && format == ImageFormat.RAW10) saveRaw(image);
                frameInfo[index] = image.getWidth() + "×" + image.getHeight() + " format "
                        + image.getFormat() + " t=" + image.getTimestamp();
                if (counts[index] == 1 || counts[index] % 30 == 0) report();
            }
        }, worker);
        return reader;
    }

    private void configure(CameraDevice device, int run, boolean raw) {
        List<android.view.Surface> targets = new ArrayList<>();
        for (ImageReader reader : readers) {
            if (reader != null) targets.add(reader.getSurface());
        }
        try {
            device.createCaptureSession(targets, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession configured) {
                    if (run != generation) { configured.close(); return; }
                    session = configured;
                    try {
                        CaptureRequest.Builder request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        request.addTarget(targets.get(0));
                        if (raw) setTelephoto(request);
                        else request.addTarget(targets.get(1));
                        CameraCaptureSession.CaptureCallback callback = new CameraCaptureSession.CaptureCallback() {
                            @Override public void onCaptureCompleted(CameraCaptureSession s, CaptureRequest r, TotalCaptureResult result) {
                                if (run != generation) return;
                                consecutiveFailures = 0;
                                if (raw && !"still".equals(r.getTag())) return;
                                metadata = "Result t=" + result.get(CaptureResult.SENSOR_TIMESTAMP)
                                        + " focal " + result.get(CaptureResult.LENS_FOCAL_LENGTH);
                                for (CaptureResult.Key<?> key : result.getKeys()) {
                                    if (!key.getName().startsWith("co.light.light_raw.")) continue;
                                    Object value = result.get(key);
                                    metadata += "\n" + key.getName() + " = "
                                            + (value instanceof int[] ? Arrays.toString((int[]) value) : value);
                                }
                                if (raw || result.getFrameNumber() % 30 == 0) report();
                            }

                            @Override public void onCaptureFailed(CameraCaptureSession s, CaptureRequest r, CaptureFailure failure) {
                                if (run == generation && ("still".equals(r.getTag()) || ++consecutiveFailures >= 10)) {
                                    fail("HAL repeatedly failed capture: " + failure.getReason());
                                }
                            }
                        };
                        configured.setRepeatingRequest(request.build(), callback, worker);
                        if (raw) worker.postDelayed(() -> captureRaw(device, configured, callback, run), 1500);
                    } catch (Exception e) {
                        fail(e.toString());
                    }
                }
                @Override public void onConfigureFailed(CameraCaptureSession configured) {
                    if (run == generation) fail("HAL rejected this output combination");
                }
            }, worker);
        } catch (CameraAccessException e) {
            fail(e.toString());
        }
    }

    private void captureRaw(CameraDevice device, CameraCaptureSession configured,
                            CameraCaptureSession.CaptureCallback callback, int run) {
        if (run != generation) return;
        try {
            CaptureRequest.Builder request = device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE);
            request.addTarget(readers[1].getSurface());
            request.addTarget(readers[2].getSurface());
            setTelephoto(request);
            setVendorKey(request, "co.light.stacked_capture_state", Byte.TYPE, (byte) 1);
            request.setTag("still");
            configured.capture(request.build(), callback, worker);
            Log.i(TAG, "Single telephoto RAW10 + JPEG request submitted");
        } catch (Exception e) {
            fail(e.toString());
        }
    }

    private void setTelephoto(CaptureRequest.Builder request) {
        request.set(CaptureRequest.LENS_FOCAL_LENGTH, 7.0f);
        setVendorKey(request, "co.light.zoom_factor", Float.TYPE, 150f / 28f);
    }

    @SuppressWarnings("unchecked")
    private <T> void setVendorKey(CaptureRequest.Builder request, String name, Class<T> type, T value) {
        try {
            Constructor<?> constructor = CaptureRequest.Key.class.getDeclaredConstructor(String.class, Class.class);
            constructor.setAccessible(true);
            CaptureRequest.Key<T> key = (CaptureRequest.Key<T>) constructor.newInstance(name, type);
            request.set(key, value);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG, "Vendor key unavailable: " + name, e);
        }
    }

    private void saveRaw(Image image) {
        ByteBuffer buffer = image.getPlanes()[0].getBuffer();
        buffer.position(0);
        File destination = new File(getExternalFilesDir(null), "raw-" + image.getTimestamp() + ".lri");
        int size = buffer.remaining();
        try (FileOutputStream output = new FileOutputStream(destination)) {
            while (buffer.hasRemaining()) output.getChannel().write(buffer);
            rawFile = destination;
            Log.i(TAG, "Saved " + size + " bytes to " + destination);
        } catch (java.io.IOException e) {
            Log.e(TAG, "Could not save RAW10", e);
        }
    }

    private void report() {
        show("Output 1: " + counts[0] + " | " + frameInfo[0] + "\nOutput 2: " + counts[1]
                + " | " + frameInfo[1] + "\n" + metadata
                + (rawFile == null ? "" : "\nSaved " + rawFile.getName()));
    }

    private void fail(String reason) {
        closeProbe();
        show(reason);
    }
}
