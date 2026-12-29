package openlight.co.camera.utils;

/** Loads liblrijpegprobe only in the process that calls it. The shutter never does. */
public final class LriJpegProbe {
    static {
        System.loadLibrary("lrijpegprobe");
    }

    private LriJpegProbe() {}

    public static native String nativeProbe(String cOnlyPath, String bcPath, String reportPath);
}
