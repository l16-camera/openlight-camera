package openlight.co.camera.utils;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;

/**
 * Explicit UI for the ARM Renderer probe. This activity runs in :lrijpeg,
 * so CameraApp.onCreate returns before ACTION_CAMERA_APP_STARTED.
 */
public final class LriJpegProbeActivity extends Activity {
    private static final String C_ONLY = "/storage/emulated/0/DCIM/Camera/L16_00484.lri";
    private static final String BC = "/storage/emulated/0/DCIM/Camera/L16_00479.lri";
    private static final String REPORT = "/storage/emulated/0/Download/l16-lrijpeg-probe.txt";
    private static final String WRITE_PREFIX = "/storage/emulated/0/Download/l16-writeimage";

    private TextView mText;
    private Button mButton;
    private final Handler mHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        mButton = new Button(this);
        mButton.setText("Проба Renderer");
        mText = new TextView(this);
        mText.setText("Процесс :lrijpeg. Спуск камеры эту кнопку не вызывает.\n" + REPORT);
        mButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mButton.setEnabled(false);
                mText.setText("Идёт проба…");
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String report;
                        try {
                            report = LriJpegProbe.nativeProbe(C_ONLY, BC, REPORT);
                        } catch (Throwable t) {
                            show("probe threw " + t);
                            return;
                        }
                        show(report);
                    }
                }).start();
            }
        });
        Button write = new Button(this);
        write.setText("Замер writeImage");
        write.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mButton.setEnabled(false);
                v.setEnabled(false);
                mText.setText("Идёт writeImage…");
                final View button = v;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final String report;
                        try {
                            report = LriJpegProbe.nativeWriteImage(C_ONLY, WRITE_PREFIX);
                        } catch (Throwable t) {
                            show("writeImage threw " + t);
                            return;
                        }
                        show(report + pixelReport());
                        mHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                button.setEnabled(true);
                            }
                        });
                    }
                }).start();
            }
        });
        column.addView(mButton);
        column.addView(write);
        column.addView(mText);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        setContentView(scroll);
    }

    private static String pixelReport() {
        StringBuilder out = new StringBuilder();
        for (int i = 1; i <= 3; i++) {
            File file = new File(WRITE_PREFIX + "-" + i + ".jpg");
            if (!file.isFile()) continue;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = 16;
            Bitmap bitmap = BitmapFactory.decodeFile(file.getPath(), options);
            if (bitmap == null) {
                out.append("\ndecode ").append(file.getName()).append(" failed");
                continue;
            }
            int cx = bitmap.getWidth() / 2;
            int cy = bitmap.getHeight() / 2;
            int center = bitmap.getPixel(cx, cy);
            int corner = bitmap.getPixel(0, 0);
            out.append("\n").append(file.getName())
                    .append(" ").append(bitmap.getWidth()).append("x").append(bitmap.getHeight())
                    .append(" center=").append(Integer.toHexString(center))
                    .append(" corner=").append(Integer.toHexString(corner))
                    .append(" bytes=").append(file.length());
            bitmap.recycle();
        }
        return out.toString();
    }

    private void show(final String text) {
        mHandler.post(new Runnable() {
            @Override
            public void run() {
                mText.setText(text == null ? "(null)" : text);
                mButton.setEnabled(true);
                File report = new File(REPORT);
                if (report.isFile() && text != null && !text.contains(REPORT)) {
                    mText.append("\n\n" + REPORT + " " + report.length() + " bytes");
                }
            }
        });
    }
}
