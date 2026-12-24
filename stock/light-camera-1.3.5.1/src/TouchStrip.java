package light.co.touchstrip;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.support.v4.view.GestureDetectorCompat;
import android.util.Log;
import android.view.GestureDetector;
import android.view.MotionEvent;
import java.util.ArrayList;
import java.util.Iterator;

/* JADX INFO: loaded from: /tmp/l16-stock-camera/classes.dex */
public class TouchStrip {
    private static final boolean IS_ENG_BUILD = false;
    public static final String SHARED_PREF_TOUCHSTRIP_SETTING = "device_touchstrip_setting";
    public static final String SHARED_PREF_TOUCHSTRIP_SETTING_DEFAULT = "off";
    public static final String SHARED_PREF_TOUCHSTRIP_SETTING_OFF = "off";
    private static final String TAG = "TouchStrip";
    private static final int TAP_CENTER_OFFSET_RANGE = 100;
    private static final long THRESHOLD_CUMULATIVE_DISTANCE_IN_DURATION = 350;
    private static final int THRESHOLD_FLING_VELOCITY = 6000;
    private static final long THRESHOLD_NUMBER_OF_EVENTS_IN_DURATION = 8;
    private static final int THRESHOLD_OFFSET_FROM_CENTER_FOR_TAP_LR = 100;
    private static final int THRESHOLD_SCROLL_MAX_DISTANCE = 150;
    private static final int THRESHOLD_SCROLL_MIN_DISTANCE = 5;
    private static final long TIME_DURATION_TO_COUNT_EVENTS = 400;
    private static final int TOUCH_STRIP_LENGTH = 800;
    private static final int TOUCH_STRIP_MIDPOINT_EVENT_X = 400;
    private static final boolean VERBOSE_LOG = false;
    private static TouchStrip sInstance;
    private Application mApplication;
    private SharedPreferences mCameraSettingsSharedPreferences;
    private volatile Event mCurrentEventForTimeDurationMatching;
    private volatile int mCurrentScrollEventConsecutiveOccurrences;
    private volatile int mCurrentScrollEventsCumulativeDistance;
    private GestureDetectorCompat mDetector;
    private final Runnable mFlingGeneratorRunnable;
    private final Handler mFlingProcessingHandler;
    private boolean mIsTouchStripDisabled;
    private final ArrayList<OnTouchStripEventListener> mOnTouchStripEventListeners;
    private final SharedPreferences.OnSharedPreferenceChangeListener mOnTouchStripPreferenceChangeListener;
    private boolean mTouchStripCurrentlyLongPressedLeft;
    private boolean mTouchStripCurrentlyLongPressedRight;

    public static final enum Event extends Enum<Event> {
        private static final /* synthetic */ Event[] $VALUES = null;
        public static final Event FLING_LEFT = null;
        public static final Event FLING_RIGHT = null;
        public static final Event LONG_PRESS_END = null;
        public static final Event LONG_PRESS_START_LEFT = null;
        public static final Event LONG_PRESS_START_RIGHT = null;
        public static final Event SWIPE_LEFT = null;
        public static final Event SWIPE_RIGHT = null;
        public static final Event TAP_CENTER = null;
        public static final Event TAP_LEFT = null;
        public static final Event TAP_RIGHT = null;
        public static final Event UNKNOWN = null;

        /*  JADX ERROR: Failed to decode insn: 0x00A3: UNKNOWN(0x0073)
            jadx.core.utils.exceptions.DecodeException: Unknown instruction: '0x00A3: UNKNOWN(0x0073)'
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
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "FLING_RIGHT"
                r2 = 0
                r0.<init>(r1, r2)
                light.co.touchstrip.TouchStrip.Event.FLING_RIGHT = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "FLING_LEFT"
                r3 = 1
                r0.<init>(r1, r3)
                light.co.touchstrip.TouchStrip.Event.FLING_LEFT = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "LONG_PRESS_START_LEFT"
                r4 = 2
                r0.<init>(r1, r4)
                light.co.touchstrip.TouchStrip.Event.LONG_PRESS_START_LEFT = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "LONG_PRESS_START_RIGHT"
                r5 = 3
                r0.<init>(r1, r5)
                light.co.touchstrip.TouchStrip.Event.LONG_PRESS_START_RIGHT = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "LONG_PRESS_END"
                r6 = 4
                r0.<init>(r1, r6)
                light.co.touchstrip.TouchStrip.Event.LONG_PRESS_END = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "TAP_LEFT"
                r7 = 5
                r0.<init>(r1, r7)
                light.co.touchstrip.TouchStrip.Event.TAP_LEFT = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "TAP_RIGHT"
                r8 = 6
                r0.<init>(r1, r8)
                light.co.touchstrip.TouchStrip.Event.TAP_RIGHT = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "TAP_CENTER"
                r9 = 7
                r0.<init>(r1, r9)
                light.co.touchstrip.TouchStrip.Event.TAP_CENTER = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "SWIPE_LEFT"
                r10 = 8
                r0.<init>(r1, r10)
                light.co.touchstrip.TouchStrip.Event.SWIPE_LEFT = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "SWIPE_RIGHT"
                r11 = 9
                r0.<init>(r1, r11)
                light.co.touchstrip.TouchStrip.Event.SWIPE_RIGHT = r0
                light.co.touchstrip.TouchStrip$Event r0 = new light.co.touchstrip.TouchStrip$Event
                java.lang.String r1 = "UNKNOWN"
                r12 = 10
                r0.<init>(r1, r12)
                light.co.touchstrip.TouchStrip.Event.UNKNOWN = r0
                r0 = 11
                light.co.touchstrip.TouchStrip$Event[] r0 = new light.co.touchstrip.TouchStrip.Event[r0]
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.FLING_RIGHT
                r0[r2] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.FLING_LEFT
                r0[r3] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.LONG_PRESS_START_LEFT
                r0[r4] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.LONG_PRESS_START_RIGHT
                r0[r5] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.LONG_PRESS_END
                r0[r6] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.TAP_LEFT
                r0[r7] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.TAP_RIGHT
                r0[r8] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.TAP_CENTER
                r0[r9] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.SWIPE_LEFT
                r0[r10] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.SWIPE_RIGHT
                r0[r11] = r1
                light.co.touchstrip.TouchStrip$Event r1 = light.co.touchstrip.TouchStrip.Event.UNKNOWN
                r0[r12] = r1
                light.co.touchstrip.TouchStrip.Event.$VALUES = r0
                // decode failed: Unknown instruction: '0x00A3: UNKNOWN(0x0073)'
        }

        private Event(String r1, int r2) {
            super(r1, r2);
        }

        public static Event valueOf(String r1) {
            return (Event) Enum.valueOf(Event.class, r1);
        }

        public static Event[] values() {
            return (Event[]) $VALUES.clone();
        }
    }

    public static abstract class OnTouchStripEventListener {
        public abstract void onEvent(Event r1);

        public OnTouchStripEventListener() {
        }
    }

    /*  JADX ERROR: Method load error
        jadx.core.utils.exceptions.DecodeException: Load method exception: JadxRuntimeException: Failed to decode insn: 0x000A: UNKNOWN(0x0073) in method: light.co.touchstrip.TouchStrip.<clinit>():void, file: /tmp/l16-stock-camera/classes.dex
        	at jadx.core.dex.nodes.MethodNode.load(MethodNode.java:186)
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
        Caused by: jadx.core.utils.exceptions.JadxRuntimeException: Failed to decode insn: 0x000A: UNKNOWN(0x0073)
        	at jadx.core.dex.instructions.InsnDecoder.lambda$process$0(InsnDecoder.java:57)
        	at jadx.plugins.input.dex.sections.DexCodeReader.visitInstructions(DexCodeReader.java:86)
        	at jadx.core.dex.instructions.InsnDecoder.process(InsnDecoder.java:46)
        	at jadx.core.dex.nodes.MethodNode.load(MethodNode.java:175)
        	... 10 more
        Caused by: jadx.core.utils.exceptions.DecodeException: Unknown instruction: '0x000A: UNKNOWN(0x0073)'
        	at jadx.core.dex.instructions.InsnDecoder.decode(InsnDecoder.java:514)
        	at jadx.core.dex.instructions.InsnDecoder.lambda$process$0(InsnDecoder.java:51)
        	... 13 more
        */
    static {
        // Blocks not ready for simple mode, using fallback
        // Can't load method instructions.
    }

    static /* synthetic */ Event access$000(TouchStrip r0) {
        return r0.mCurrentEventForTimeDurationMatching;
    }

    static /* synthetic */ int access$100(TouchStrip r0) {
        return r0.mCurrentScrollEventConsecutiveOccurrences;
    }

    static /* synthetic */ boolean access$1002(TouchStrip r0, boolean r1) {
        r0.mTouchStripCurrentlyLongPressedRight = r1;
        return r1;
    }

    static /* synthetic */ void access$200(TouchStrip r0, Event r1) {
        r0.notifyEventListeners(r1);
    }

    static /* synthetic */ void access$300(TouchStrip r0) {
        r0.stopFlingEventDetection();
    }

    static /* synthetic */ Application access$400(TouchStrip r0) {
        return r0.mApplication;
    }

    static /* synthetic */ void access$500(TouchStrip r0, Application r1) {
        r0.updateTouchStripStatus(r1);
    }

    static /* synthetic */ String access$600() {
        return TAG;
    }

    static /* synthetic */ void access$700(TouchStrip r0, String r1, String r2) {
        r0.logIt(r1, r2);
    }

    static /* synthetic */ void access$800(TouchStrip r0, float r1) {
        r0.processScrollEventToDetectSensitiveFling(r1);
    }

    static /* synthetic */ boolean access$902(TouchStrip r0, boolean r1) {
        r0.mTouchStripCurrentlyLongPressedLeft = r1;
        return r1;
    }

    private TouchStrip() {
        this.mIsTouchStripDisabled = true;
        this.mFlingProcessingHandler = new Handler(Looper.getMainLooper());
        this.mOnTouchStripEventListeners = new ArrayList();
        this.mFlingGeneratorRunnable = new AnonymousClass1(this);
        this.mOnTouchStripPreferenceChangeListener = new AnonymousClass2(this);
        this.mCurrentEventForTimeDurationMatching = Event.UNKNOWN;
        this.mCurrentScrollEventConsecutiveOccurrences = 0;
        this.mCurrentScrollEventsCumulativeDistance = 0;
        this.mTouchStripCurrentlyLongPressedLeft = false;
        this.mTouchStripCurrentlyLongPressedRight = false;
    }

    public static synchronized TouchStrip get(Application r2) {
        monitor-enter(TouchStrip.class);
    L10:
        th = move-exception;
        throw th;
    L5:
        if (sInstance != null) goto L7;
        sInstance = new TouchStrip();     // Catch: Throwable -> L10
    L7:
        sInstance.updateTouchStripStatus(r2);     // Catch: Throwable -> L10
        sInstance.mApplication = r2;     // Catch: Throwable -> L10
        TouchStrip r3 = sInstance;     // Catch: Throwable -> L10
        monitor-exit(TouchStrip.class);
        return r3;
    }

    private void updateTouchStripStatus(Application r3) {
        this.mIsTouchStripDisabled = "off".equals(getSharedPreferences(r3).getString("device_touchstrip_setting", "off"));
        Log.i(TAG, "TouchStrip Disabled: " + this.mIsTouchStripDisabled);
        if (this.mIsTouchStripDisabled == true) goto L6;
        this.mDetector = initTouchDetector();
        return;
    }

    private GestureDetectorCompat initTouchDetector() {
        GestureDetector.OnGestureListener r0 = new AnonymousClass3(this);
        return new GestureDetectorCompat(this.mApplication, r0);
    }

    public boolean processEvent(MotionEvent r3) {
        if (this.mIsTouchStripDisabled == false) goto L5;
        return false;
    L5:
        if (r3.getSource() != 1048584) goto L10;
        r3.setSource(2);
        return detectLongPressOrProcessEvent(r3);
    L10:
        return false;
    }

    private boolean detectLongPressOrProcessEvent(MotionEvent r6) {
        if (r6.getAction() != 1) goto L13;
        if (this.mTouchStripCurrentlyLongPressedLeft == false) goto L9;
        logIt(TAG, "onLeftLongPressEnd " + r6.toString());
        this.mTouchStripCurrentlyLongPressedLeft = false;
        notifyEventListeners(Event.LONG_PRESS_END);
        return true;
    L9:
        if (this.mTouchStripCurrentlyLongPressedRight == false) goto L13;
        this.mTouchStripCurrentlyLongPressedRight = false;
        logIt(TAG, "onRightLongPressEnd " + r6.toString());
        notifyEventListeners(Event.LONG_PRESS_END);
        return true;
    L13:
        return this.mDetector.onTouchEvent(r6);
    }

    public void registerEventListener(OnTouchStripEventListener r1) {
        this.mOnTouchStripEventListeners.add(r1);
    }

    public void unregisterEventListener(OnTouchStripEventListener r1) {
        this.mOnTouchStripEventListeners.remove(r1);
    }

    private void notifyEventListeners(Event r5) {
        Iterator r0 = new ArrayList(this.mOnTouchStripEventListeners).iterator();
    L4:
        if (r0.hasNext() == false) goto L10;
        ((OnTouchStripEventListener) r0.next()).onEvent(r5);     // Catch: Exception -> L8
    L8:
        e = move-exception;
        logIt(TAG, "Exception in one of the listeners, ignoring", e);
        goto L4
    }

    private void processScrollEventToDetectSensitiveFling(float r4) {
        if (r4 >= (-5.0f)) goto L6;
        Event r0 = Event.SWIPE_RIGHT;
    L9:
        if (this.mCurrentEventForTimeDurationMatching != Event.UNKNOWN) goto L11;
    L12:
        stopFlingEventDetection();
        startFlingEventDetection(r0);
    L14:
        if (this.mCurrentEventForTimeDurationMatching != r0) goto L18;
        this.mCurrentScrollEventConsecutiveOccurrences++;
        this.mCurrentScrollEventsCumulativeDistance = (int) (this.mCurrentScrollEventsCumulativeDistance + Math.abs(r4));
        return;
    L18:
        return;
    L11:
        if (this.mCurrentEventForTimeDurationMatching == r0) goto L14;
    L6:
        if (r4 <= 5.0f) goto L17;
        r0 = Event.SWIPE_LEFT;
        goto L9
    }

    private void stopFlingEventDetection() {
        this.mCurrentScrollEventConsecutiveOccurrences = 0;
        this.mCurrentScrollEventsCumulativeDistance = 0;
        this.mCurrentEventForTimeDurationMatching = Event.UNKNOWN;
        this.mFlingProcessingHandler.removeCallbacks(this.mFlingGeneratorRunnable);
    }

    private void startFlingEventDetection(Event r3) {
        this.mCurrentEventForTimeDurationMatching = r3;
        this.mFlingProcessingHandler.postDelayed(this.mFlingGeneratorRunnable, TIME_DURATION_TO_COUNT_EVENTS);
    }

    private void logIt(String r1, String r2) {
        if (IS_ENG_BUILD == false) goto L6;
        Log.d(r1, r2);
        return;
    }

    private void logIt(String r1, String r2, Exception r3) {
        if (IS_ENG_BUILD == false) goto L6;
        Log.e(r1, r2, r3);
        return;
    }

    private SharedPreferences getSharedPreferences(Context r3) {
        if (this.mCameraSettingsSharedPreferences != null) goto L6;
        this.mCameraSettingsSharedPreferences = r3.getSharedPreferences(r3.getString(R.string.camera_mode_preference_key), 0);
        this.mCameraSettingsSharedPreferences.registerOnSharedPreferenceChangeListener(this.mOnTouchStripPreferenceChangeListener);
    L6:
        return this.mCameraSettingsSharedPreferences;
    }
}
