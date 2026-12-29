package openlight.co.camera.utils;

import java.io.FileInputStream;

/** True in the private :lrijpeg process. API 23 has no Application.getProcessName. */
public final class LriJpegProcess {
    private LriJpegProcess() {}

    public static boolean isProbeProcess() {
        byte[] buf = new byte[128];
        int n;
        try (FileInputStream in = new FileInputStream("/proc/self/cmdline")) {
            n = in.read(buf);
        } catch (Exception e) {
            return false;
        }
        if (n <= 0) return false;
        int end = 0;
        while (end < n && buf[end] != 0) end++;
        String name = new String(buf, 0, end);
        return name.endsWith(":lrijpeg");
    }
}
