package light.co.camera.managers.zoom;

import android.graphics.Rect;
import android.hardware.camera2.CaptureRequest;
import java.util.List;
import light.co.camera.CameraInfo;
import light.co.camera.CameraMode;
import light.co.camera.managers.CameraManager;
import light.co.camera.utils.CamPrefsUtils;
import light.co.camera.utils.Constants;
import light.co.camera.view.zoom.ZoomWheel;
import light.co.lib.content.CamPrefsFactory;
import light.co.lib.content.Prefs;
import light.co.lib.utils.LogUtil;

/* JADX INFO: loaded from: /tmp/l16-stock-camera/classes.dex */
public class ZoomManager {
    private static final int LENS_TO_FOCAL_LENGTH_FACTOR = 10;
    private static final String TAG = "ZoomManager";
    private static ZoomManager sInstance;
    private final float mABZoomStepSize;
    private final float mBAFocalLengthRatio;
    private final float mBCZoomStepSize;
    private final Prefs mCamPref;
    private final CameraInfo mCameraInfo;
    private float mFocalLength;
    private final List<Float> mLensRatios;
    private float mPrevFocalLength;
    private float mPrevZoomLevel;
    private float mRelativeToPrimeZoomLevel;
    private Rect mZoomCroppedView;
    private float mZoomLevel;
    private ZoomState mZoomState;
    private ZoomType mZoomType;
    private ZoomUpdateOnUi mZoomUpdateOnUiListener;

    private static final enum ZoomState extends Enum<ZoomState> {
        private static final /* synthetic */ ZoomState[] $VALUES = null;
        public static final ZoomState IDLE = null;
        public static final ZoomState ZOOMING = null;

        /*  JADX ERROR: Failed to decode insn: 0x0021: UNKNOWN(0x0073)
            jadx.core.utils.exceptions.DecodeException: Unknown instruction: '0x0021: UNKNOWN(0x0073)'
            	at jadx.core.dex.instructions.InsnDecoder.decode(InsnDecoder.java:514)
            	at jadx.core.dex.instructions.InsnDecoder.lambda$process$0(InsnDecoder.java:51)
            	at jadx.plugins.input.dex.sections.DexCodeReader.visitInstructions(DexCodeReader.java:86)
            	at jadx.core.dex.instructions.InsnDecoder.process(InsnDecoder.java:46)
            	at jadx.core.dex.nodes.MethodNode.load(MethodNode.java:175)
            	at jadx.core.dex.nodes.ClassNode.load(ClassNode.java:471)
            	at jadx.core.dex.nodes.ClassNode.load(ClassNode.java:477)
            	at jadx.core.ProcessClass.process(ProcessClass.java:78)
            	at jadx.core.ProcessClass.generateCode(ProcessClass.java:127)
            	at jadx.core.dex.nodes.ClassNode.generateClassCode(ClassNode.java:414)
            	at jadx.core.dex.nodes.ClassNode.decompile(ClassNode.java:402)
            	at jadx.core.dex.nodes.ClassNode.decompile(ClassNode.java:320)
            	at jadx.cli.SingleClassMode.process(SingleClassMode.java:61)
            	at jadx.cli.JadxCLI.runSave(JadxCLI.java:81)
            	at jadx.cli.JadxCLI.execute(JadxCLI.java:53)
            	at jadx.cli.JadxCLI.execute(JadxCLI.java:38)
            */
        static {
            // Blocks not ready for simple mode, using fallback
                light.co.camera.managers.zoom.ZoomManager$ZoomState r0 = new light.co.camera.managers.zoom.ZoomManager$ZoomState
                java.lang.String r1 = "ZOOMING"
                r2 = 0
                r0.<init>(r1, r2)
                light.co.camera.managers.zoom.ZoomManager.ZoomState.ZOOMING = r0
                light.co.camera.managers.zoom.ZoomManager$ZoomState r0 = new light.co.camera.managers.zoom.ZoomManager$ZoomState
                java.lang.String r1 = "IDLE"
                r3 = 1
                r0.<init>(r1, r3)
                light.co.camera.managers.zoom.ZoomManager.ZoomState.IDLE = r0
                r0 = 2
                light.co.camera.managers.zoom.ZoomManager$ZoomState[] r0 = new light.co.camera.managers.zoom.ZoomManager.ZoomState[r0]
                light.co.camera.managers.zoom.ZoomManager$ZoomState r1 = light.co.camera.managers.zoom.ZoomManager.ZoomState.ZOOMING
                r0[r2] = r1
                light.co.camera.managers.zoom.ZoomManager$ZoomState r1 = light.co.camera.managers.zoom.ZoomManager.ZoomState.IDLE
                r0[r3] = r1
                light.co.camera.managers.zoom.ZoomManager.ZoomState.$VALUES = r0
                // decode failed: Unknown instruction: '0x0021: UNKNOWN(0x0073)'
        }

        private ZoomState(String r1, int r2) {
            super(r1, r2);
        }

        public static ZoomState valueOf(String r1) {
            return (ZoomState) Enum.valueOf(ZoomState.class, r1);
        }

        public static ZoomState[] values() {
            return (ZoomState[]) $VALUES.clone();
        }
    }

    public static final enum ZoomType extends Enum<ZoomType> {
        private static final /* synthetic */ ZoomType[] $VALUES = null;
        public static final ZoomType FLING = null;
        public static final ZoomType PINCH = null;
        public static final ZoomType SCROLL = null;

        /*  JADX ERROR: Failed to decode insn: 0x002F: UNKNOWN(0x0073)
            jadx.core.utils.exceptions.DecodeException: Unknown instruction: '0x002F: UNKNOWN(0x0073)'
            	at jadx.core.dex.instructions.InsnDecoder.decode(InsnDecoder.java:514)
            	at jadx.core.dex.instructions.InsnDecoder.lambda$process$0(InsnDecoder.java:51)
            	at jadx.plugins.input.dex.sections.DexCodeReader.visitInstructions(DexCodeReader.java:86)
            	at jadx.core.dex.instructions.InsnDecoder.process(InsnDecoder.java:46)
            	at jadx.core.dex.nodes.MethodNode.load(MethodNode.java:175)
            	at jadx.core.dex.nodes.ClassNode.load(ClassNode.java:471)
            	at jadx.core.dex.nodes.ClassNode.load(ClassNode.java:477)
            	at jadx.core.ProcessClass.process(ProcessClass.java:78)
            	at jadx.core.ProcessClass.generateCode(ProcessClass.java:127)
            	at jadx.core.dex.nodes.ClassNode.generateClassCode(ClassNode.java:414)
            	at jadx.core.dex.nodes.ClassNode.decompile(ClassNode.java:402)
            	at jadx.core.dex.nodes.ClassNode.decompile(ClassNode.java:320)
            	at jadx.cli.SingleClassMode.process(SingleClassMode.java:61)
            	at jadx.cli.JadxCLI.runSave(JadxCLI.java:81)
            	at jadx.cli.JadxCLI.execute(JadxCLI.java:53)
            	at jadx.cli.JadxCLI.execute(JadxCLI.java:38)
            */
        static {
            // Blocks not ready for simple mode, using fallback
                light.co.camera.managers.zoom.ZoomManager$ZoomType r0 = new light.co.camera.managers.zoom.ZoomManager$ZoomType
                java.lang.String r1 = "SCROLL"
                r2 = 0
                r0.<init>(r1, r2)
                light.co.camera.managers.zoom.ZoomManager.ZoomType.SCROLL = r0
                light.co.camera.managers.zoom.ZoomManager$ZoomType r0 = new light.co.camera.managers.zoom.ZoomManager$ZoomType
                java.lang.String r1 = "PINCH"
                r3 = 1
                r0.<init>(r1, r3)
                light.co.camera.managers.zoom.ZoomManager.ZoomType.PINCH = r0
                light.co.camera.managers.zoom.ZoomManager$ZoomType r0 = new light.co.camera.managers.zoom.ZoomManager$ZoomType
                java.lang.String r1 = "FLING"
                r4 = 2
                r0.<init>(r1, r4)
                light.co.camera.managers.zoom.ZoomManager.ZoomType.FLING = r0
                r0 = 3
                light.co.camera.managers.zoom.ZoomManager$ZoomType[] r0 = new light.co.camera.managers.zoom.ZoomManager.ZoomType[r0]
                light.co.camera.managers.zoom.ZoomManager$ZoomType r1 = light.co.camera.managers.zoom.ZoomManager.ZoomType.SCROLL
                r0[r2] = r1
                light.co.camera.managers.zoom.ZoomManager$ZoomType r1 = light.co.camera.managers.zoom.ZoomManager.ZoomType.PINCH
                r0[r3] = r1
                light.co.camera.managers.zoom.ZoomManager$ZoomType r1 = light.co.camera.managers.zoom.ZoomManager.ZoomType.FLING
                r0[r4] = r1
                light.co.camera.managers.zoom.ZoomManager.ZoomType.$VALUES = r0
                // decode failed: Unknown instruction: '0x002F: UNKNOWN(0x0073)'
        }

        private ZoomType(String r1, int r2) {
            super(r1, r2);
        }

        public static ZoomType valueOf(String r1) {
            return (ZoomType) Enum.valueOf(ZoomType.class, r1);
        }

        public static ZoomType[] values() {
            return (ZoomType[]) $VALUES.clone();
        }
    }

    public interface ZoomUpdateOnUi {
        void removePendingPostZoomCallbacks();

        void triggerFocusPostZoom();

        void updateZoomWheelLayout(int r1);
    }

    /*  JADX ERROR: Failed to decode insn: 0x0000: UNKNOWN(0x0073)
        jadx.core.utils.exceptions.DecodeException: Unknown instruction: '0x0000: UNKNOWN(0x0073)'
        	at jadx.core.dex.instructions.InsnDecoder.decode(InsnDecoder.java:514)
        	at jadx.core.dex.instructions.InsnDecoder.lambda$process$0(InsnDecoder.java:51)
        	at jadx.plugins.input.dex.sections.DexCodeReader.visitInstructions(DexCodeReader.java:86)
        	at jadx.core.dex.instructions.InsnDecoder.process(InsnDecoder.java:46)
        	at jadx.core.dex.nodes.MethodNode.load(MethodNode.java:175)
        	at jadx.core.dex.nodes.ClassNode.load(ClassNode.java:471)
        	at jadx.core.ProcessClass.process(ProcessClass.java:78)
        	at jadx.core.ProcessClass.generateCode(ProcessClass.java:127)
        	at jadx.core.dex.nodes.ClassNode.generateClassCode(ClassNode.java:414)
        	at jadx.core.dex.nodes.ClassNode.decompile(ClassNode.java:402)
        	at jadx.core.dex.nodes.ClassNode.decompile(ClassNode.java:320)
        	at jadx.cli.SingleClassMode.process(SingleClassMode.java:61)
        	at jadx.cli.JadxCLI.runSave(JadxCLI.java:81)
        	at jadx.cli.JadxCLI.execute(JadxCLI.java:53)
        	at jadx.cli.JadxCLI.execute(JadxCLI.java:38)
        */
    static {
        // Blocks not ready for simple mode, using fallback
            // decode failed: Unknown instruction: '0x0000: UNKNOWN(0x0073)'
    }

    public static synchronized ZoomManager get() {
        monitor-enter(ZoomManager.class);
    L10:
        th = move-exception;
        throw th;
    L5:
        if (sInstance != null) goto L7;
        sInstance = new ZoomManager();     // Catch: Throwable -> L10
    L7:
        ZoomManager r1 = sInstance;     // Catch: Throwable -> L10
        monitor-exit(ZoomManager.class);
        return r1;
    }

    public void startZoom() {
        this.mZoomState = ZoomState.ZOOMING;
    }

    public void resetZoom() {
        this.mZoomState = ZoomState.IDLE;
        this.mZoomType = ZoomType.SCROLL;
    }

    public void setZoom(float r5) {
        float r0 = this.mCameraInfo.getMaxToMinZoomRatio();
        if (r5 <= 0.0f) goto L5;
        int r6 = 1;
    L7:
        if (this.mZoomLevel <= this.mBAFocalLengthRatio) goto L10;
        float r1 = this.mBCZoomStepSize;
    L15:
        this.mZoomLevel += r1 * r6;
        if (this.mZoomLevel >= 1.0f) goto L19;
        this.mZoomLevel = 1.0f;
    L19:
        if (this.mZoomLevel <= r0) goto L22;
        this.mZoomLevel = r0;
        return;
    L22:
        return;
    L10:
        if (this.mZoomLevel != this.mBAFocalLengthRatio) goto L14;
        if (r6 != 1) goto L13;
        r1 = this.mBCZoomStepSize;
        goto L15
    L13:
        r1 = this.mABZoomStepSize;
        goto L15
    L14:
        r1 = this.mABZoomStepSize;
        goto L15
    L5:
        r6 = -1;
        goto L7
    }

    public void performZoom(ZoomWheel r5) {
        CameraManager r0 = CameraManager.get();
        this.mZoomUpdateOnUiListener.removePendingPostZoomCallbacks();
        if (this.mPrevZoomLevel == this.mZoomLevel) goto L12;
        LogUtil.d(TAG, "[ZOOM] Previous zoom level: " + this.mPrevZoomLevel + " current zoom level " + this.mZoomLevel);
        if (r5 == null) goto L10;
        this.mFocalLength = calculateFocalLength();
        LogUtil.d(TAG, "[ZOOM] Previous focal length: " + this.mPrevFocalLength + " current focal length " + this.mFocalLength);
        if (this.mPrevFocalLength == this.mFocalLength) goto L9;
        this.mZoomUpdateOnUiListener.triggerFocusPostZoom();
    L9:
        calculateDigitalLevelBasedOnZoomLevel();
        r5.setZoomLevel();
        this.mZoomCroppedView = getZoomRect(this.mRelativeToPrimeZoomLevel);
        CaptureRequest.Builder r1 = r0.getPreviewRequestBuilder();
        r1.set(CaptureRequest.LENS_FOCAL_LENGTH, Float.valueOf(this.mFocalLength));
        r1.set(CaptureRequest.SCALER_CROP_REGION, this.mZoomCroppedView);
        light.co.lightsdk.camera2.CaptureRequest.Builder.get(r1).setZoomFactor(this.mZoomLevel);
        storeZoomValue(r5);
    L10:
        this.mPrevFocalLength = this.mFocalLength;
        r0.startRepeatingRequestInPreview();
        this.mPrevZoomLevel = this.mZoomLevel;
        return;
    }

    public float calculatePrimeLevel(boolean r6) {
        int r0 = this.mLensRatios.size() - 1;
        float r1 = getPrevZoomLevel();
        float r2 = 1.0f;
        if (r6 == false) goto L10;
        int r3 = 0;
    L5:
        if (r3 > r0) goto L15;
        r2 = this.mLensRatios.get(r3).floatValue();
        if (r2 > r1) goto L15;
        r3 = r3 + 1;
    L15:
        LogUtil.d(TAG, "[ZOOM] prevZoomLevel " + this.mPrevZoomLevel + "  calculatedLevel: " + r2 + " isIncreased: " + r6);
        return r2;
    L10:
        if (r0 < 0) goto L15;
        r2 = this.mLensRatios.get(r0).floatValue();
        if (r2 < r1) goto L15;
        r0 = r0 - 1;
        goto L10
    }

    public void zoomToNextPrime(float r1, ZoomWheel r2) {
        this.mZoomLevel = r1;
        this.mZoomType = ZoomType.FLING;
        performZoom(r2);
    }

    public void initZoomValue(ZoomWheel r3) {
        this.mZoomUpdateOnUiListener.updateZoomWheelLayout(8);
        if (this.mZoomLevel != (-1.0f)) goto L6;
        calculateZoomLevelFromPreference();
        r3.setZoomLevel();
        return;
    }

    public boolean enumContains(float r5) {
        Constants.ZoomPrimeFocalLengths[] r4 = Constants.ZoomPrimeFocalLengths.values();
        int r0 = r4.length;
        int r2 = 0;
    L3:
        if (r2 >= r0) goto L9;
        if (r4[r2].getFocalLength() == r5) goto L6;
        r2 = r2 + 1;
        goto L3
    L6:
        return true;
    L9:
        return false;
    }

    public void setPinchZoomType() {
        this.mZoomType = ZoomType.PINCH;
    }

    public void setZoomUpdateOnUi(ZoomUpdateOnUi r1) {
        this.mZoomUpdateOnUiListener = r1;
    }

    public float getZoomLevel() {
        return this.mZoomLevel;
    }

    public float getTempZoomLevel() {
        return this.mRelativeToPrimeZoomLevel;
    }

    public float getFocalLength() {
        return this.mFocalLength;
    }

    public ZoomType getZoomType() {
        return this.mZoomType;
    }

    public Rect getZoomCroppedView() {
        if (this.mZoomCroppedView != null) goto L6;
        this.mZoomCroppedView = getZoomRect(this.mRelativeToPrimeZoomLevel);
    L6:
        return this.mZoomCroppedView;
    }

    public boolean isCurrentlyZooming() {
        return this.mZoomState.equals(ZoomState.ZOOMING);
    }

    public void resetZoomAtStart() {
        this.mCamPref.putValue(CamPrefsUtils.CAM_ZOOM_VALUE, CameraInfo.SimulatedPrimeFocalLengths.getDefaultFocalLength(CameraMode.getMode(CamPrefsFactory.get().getStringValue(CamPrefsUtils.CAM_MODE))));
    }

    public void resetTempZoomLevel() {
        if (CameraMode.getMode(CamPrefsFactory.get().getStringValue(CamPrefsUtils.CAM_MODE)).isVideo() == false) goto L5;
        float r0 = 28.0f;
    L6:
        this.mRelativeToPrimeZoomLevel = r0 / 28.0f;
        this.mZoomLevel = this.mRelativeToPrimeZoomLevel;
        this.mZoomCroppedView = null;
        return;
    L5:
        r0 = 35.0f;
        goto L6
    }

    public void setZoomForTest(float r1) {
        this.mZoomLevel = r1;
    }

    public void calculateZoomLevelFromPreference() {
        if (CameraMode.getMode(CamPrefsFactory.get().getStringValue(CamPrefsUtils.CAM_MODE)).isVideo() == false) goto L5;
        float r0 = 28.0f;
    L6:
        this.mZoomLevel = r0 / (this.mCameraInfo.getMinFocalLengthLens() * 10.0f);
        calculateDigitalLevelBasedOnZoomLevel();
        return;
    L5:
        r0 = this.mCamPref.getFloatValue(CamPrefsUtils.CAM_ZOOM_VALUE);
        goto L6
    }

    public void setZoomToDefault() {
        resetZoomAtStart();
        this.mFocalLength = this.mCameraInfo.getMinFocalLengthLens();
        calculateZoomLevelFromPreference();
    }

    public boolean isInBCFocalLength() {
        if (this.mZoomLevel <= this.mBAFocalLengthRatio) goto L5;
        return true;
    L5:
        return false;
    }

    private Rect getZoomRect(float r6) {
        Rect r5 = CameraInfo.get().getSensorActiveArraySize();
        int r0 = r5.centerX();
        int r1 = r5.centerY();
        int r2 = (int) ((r5.width() * 0.5f) / r6);
        int r7 = (int) ((r5.height() * 0.5f) / r6);
        return new Rect(r0 - r2, r1 - r7, r0 + r2, r1 + r7);
    }

    private void calculateDigitalLevelBasedOnZoomLevel() {
        if (this.mCameraInfo.isOpticalZoomCapable() == true) goto L5;
        this.mRelativeToPrimeZoomLevel = this.mZoomLevel;
    L5:
        float[] r0 = this.mCameraInfo.getLensesFocalLengths();
        int r1 = this.mCameraInfo.getNumberOfLenses();
        LogUtil.d(TAG, "[ZOOM] calculated zoom level for lens with focal length: " + r0.length);
        int r3 = 0;
    L7:
        if (r3 >= (r1 - 1)) goto L13;
        float r4 = r0[r3] / r0[0];
        if (this.mZoomLevel < r4) goto L11;
        float r5 = this.mZoomLevel / r4;
    L12:
        this.mRelativeToPrimeZoomLevel = r5;
        r3 = r3 + 1;
        goto L7
    L11:
        r5 = this.mZoomLevel;
        goto L12
    L13:
        LogUtil.v(TAG, "[ZOOM] calculated zoom level for lens with focal length latest: " + this.mFocalLength + " is: " + this.mRelativeToPrimeZoomLevel + " Absolute zoom level " + this.mZoomLevel);
    }

    private float calculateFocalLength() {
        float[] r0 = this.mCameraInfo.getLensesFocalLengths();
        int r1 = this.mCameraInfo.getNumberOfLenses();
        float r3 = r0[0];
        if (this.mCameraInfo.isOpticalZoomCapable() == false) goto L13;
        float r4 = r3;
        int r5 = 0;
    L5:
        int r6 = r1 - 1;
        if (r5 > r6) goto L12;
        if (this.mZoomLevel < (r0[r5] / r0[0])) goto L11;
        if (r5 >= r6) goto L11;
        r4 = r0[r5];
    L11:
        r5 = r5 + 1;
        goto L5
    L12:
        r3 = r4;
    L13:
        LogUtil.v(TAG, "[ZOOM] calculated focal Length at zoom level " + this.mZoomLevel + " is: " + r3);
        return r3;
    }

    private void storeZoomValue(ZoomWheel r3) {
        this.mCamPref.putValue(CamPrefsUtils.CAM_ZOOM_VALUE, r3.getZoomValue());
        this.mCamPref.putValue(CamPrefsUtils.CAM_FOCAL_LENGTH, this.mFocalLength);
    }

    private float getPrevZoomLevel() {
        return this.mPrevZoomLevel;
    }

    private ZoomManager() {
        this.mCameraInfo = CameraInfo.get();
        this.mCamPref = CamPrefsFactory.get();
        this.mZoomLevel = -1.0f;
        this.mPrevZoomLevel = 0.0f;
        this.mRelativeToPrimeZoomLevel = 1.0f;
        this.mZoomCroppedView = null;
        this.mZoomState = ZoomState.IDLE;
        this.mZoomType = ZoomType.SCROLL;
        this.mLensRatios = CameraInfo.get().getSimulatedPrimeFocalLengthRatios();
        this.mFocalLength = this.mCameraInfo.getMinFocalLengthLens();
        this.mPrevFocalLength = this.mFocalLength;
        this.mABZoomStepSize = this.mCameraInfo.getABZoomStepSize();
        this.mBCZoomStepSize = this.mCameraInfo.getBCZoomStepSize();
        this.mBAFocalLengthRatio = this.mCameraInfo.getBACamerasFocalLengthRatio();
        resetZoomAtStart();
    }
}
