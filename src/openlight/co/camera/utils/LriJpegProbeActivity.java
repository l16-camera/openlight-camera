package openlight.co.camera.utils;

import android.app.Activity;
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
        column.addView(mButton);
        column.addView(mText);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(column);
        setContentView(scroll);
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
