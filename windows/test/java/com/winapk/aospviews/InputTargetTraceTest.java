package com.winapk.aospviews;

import android.content.Context;
import android.os.Looper;
import android.view.InputChannel;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManagerGlobal;

import com.macapk.loader.InputSamples;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Synthetic check of the WINAPK_AOSP_INPUT_TRACE target-chain diagnostics. */
public final class InputTargetTraceTest {
    private static final long MS = 1_000_000L;
    private static int sFailures;
    private static sun.misc.Unsafe sUnsafe;
    private static Field sTargetField, sChildField, sGroupFlags, sViews;
    private static int sDisallowMask;

    private static void check(boolean ok, String what) {
        System.out.println("  [" + (ok ? "PASS" : "FAIL") + "] " + what);
        if (!ok) sFailures++;
    }

    private static class TestGroup extends ViewGroup {
        float ty;
        TestGroup() { super((Context) null); }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {}
        @Override public float getTranslationY() { return ty; }
        void config(int w, int h, int sy, float ty) {
            mLeft = 0; mTop = 0; mRight = w; mBottom = h; mScrollY = sy; this.ty = ty;
        }
    }

    private static final class RootGroup extends TestGroup {
        RootGroup() {}
    }

    private static final class MidGroup extends TestGroup {
        MidGroup() {}
    }

    private static final class TestView extends View {
        float ty;
        TestView() { super((Context) null); }
        @Override public float getTranslationY() { return ty; }
        void config(int w, int h, int sy, float ty) {
            mLeft = 0; mTop = 0; mRight = w; mBottom = h; mScrollY = sy; this.ty = ty;
        }
    }

    private static final class Receiver extends InputEventReceiver {
        Receiver() { super(new InputChannel(), Looper.myLooper()); }
        @Override public void onInputEvent(InputEvent e) { finishInputEvent(e, true); }
        @Override public void onBatchedInputEventPending(int source) {}
    }

    private static <T> T allocate(Class<T> c) throws Exception {
        return c.cast(sUnsafe.allocateInstance(c));
    }

    private static Object allocateTargetClass(Class<?> c) throws Exception {
        return sUnsafe.allocateInstance(c);
    }

    private static void setTarget(ViewGroup group, View child) throws Exception {
        if (child == null) {
            sTargetField.set(group, null);
            return;
        }
        Object target = allocateTargetClass(sTargetField.getType());
        sChildField.set(target, child);
        sTargetField.set(group, target);
    }

    private static void setDisallow(ViewGroup group, boolean value) throws Exception {
        int flags = sGroupFlags.getInt(group);
        sGroupFlags.setInt(group, value ? (flags | sDisallowMask) : (flags & ~sDisallowMask));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static List<View> windowViews() throws Exception {
        return (List<View>) sViews.get(WindowManagerGlobal.getInstance());
    }

    private static MotionEvent event(int action, long timeNs) {
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        p.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = 200;
        c.y = 100;
        c.pressure = 1f;
        c.size = 1f;
        long ms = timeNs / MS;
        MotionEvent e = MotionEvent.obtain(ms, ms, action, 1, new MotionEvent.PointerProperties[] {p},
                new MotionEvent.PointerCoords[] {c}, 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
        InputSamples.setEventTimeNanos(e, timeNs);
        return e;
    }

    private static String capture(Receiver receiver, int action) {
        PrintStream oldErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        try {
            NativeInputEventReceiver.dispatch(receiver, event(action, System.nanoTime()));
        } finally {
            System.setErr(oldErr);
        }
        return err.toString(StandardCharsets.UTF_8);
    }

    private static String targetLines(String log) {
        StringBuilder sb = new StringBuilder();
        for (String line : log.split("\\R")) {
            if (line.contains("[aosp-views] input targets")) sb.append(line).append('\n');
        }
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        final boolean enabled = "1".equals(System.getenv("WINAPK_AOSP_INPUT_TRACE"));
        if (Looper.myLooper() == null) Looper.prepare();
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        sUnsafe = (sun.misc.Unsafe) unsafe.get(null);
        sTargetField = ViewGroup.class.getDeclaredField("mFirstTouchTarget");
        sTargetField.setAccessible(true);
        sChildField = sTargetField.getType().getDeclaredField("child");
        sChildField.setAccessible(true);
        sGroupFlags = ViewGroup.class.getDeclaredField("mGroupFlags");
        sGroupFlags.setAccessible(true);
        Field mask = ViewGroup.class.getDeclaredField("FLAG_DISALLOW_INTERCEPT");
        mask.setAccessible(true);
        sDisallowMask = mask.getInt(null);
        sViews = WindowManagerGlobal.class.getDeclaredField("mViews");
        sViews.setAccessible(true);

        TestGroup root = allocate(RootGroup.class);
        TestGroup middle = allocate(MidGroup.class);
        TestView leaf = allocate(TestView.class);
        root.config(1080, 1920, 10, 2.5f);
        middle.config(900, 800, 20, 3.5f);
        leaf.config(300, 200, 30, 4.5f);
        setDisallow(root, true);
        setDisallow(middle, false);
        setTarget(root, middle);
        setTarget(middle, leaf);
        List<View> views = windowViews();
        views.clear();
        views.add(root);
        Receiver r = new Receiver();

        String downLog = capture(r, MotionEvent.ACTION_DOWN);
        String target = targetLines(downLog);
        if (!enabled) {
            check(target.isEmpty(), "no target trace without WINAPK_AOSP_INPUT_TRACE=1");
            check(!downLog.contains("[aosp-views] input dispatch"), "no input trace without the variable");
            System.out.println(sFailures == 0 ? "ALL PASSED" : sFailures + " FAILED");
            System.exit(sFailures == 0 ? 0 : 1);
        }
        check(downLog.contains("[aosp-views] input dispatch seq="), "existing dispatch trace still present");
        check(downLog.contains("[aosp-views] input finish seq="), "existing finish trace still present");
        check(target.startsWith("[aosp-views] input targets seq="), "DOWN produced one target line: " + target.trim());
        check(target.contains(root.getClass().getName()) && target.contains(middle.getClass().getName())
                        && target.contains(leaf.getClass().getName()),
                "chain lists root, middle and leaf class names");
        check(target.contains("(" + 1080 + "x" + 1920 + " scrollY=10 translationY=2.5 disallowIntercept=true)")
                        && target.contains("(" + 900 + "x" + 800 + " scrollY=20 translationY=3.5 disallowIntercept=false)")
                        && target.contains("(" + 300 + "x" + 200 + " scrollY=30 translationY=4.5)"),
                "chain has size, scrollY, translationY and disallowIntercept");
        check(target.indexOf(root.getClass().getName()) < target.indexOf(middle.getClass().getName())
                        && target.indexOf(middle.getClass().getName()) < target.indexOf(leaf.getClass().getName())
                        && target.contains(" > "),
                "chain follows mFirstTouchTarget.child from the root");

        check(targetLines(capture(r, MotionEvent.ACTION_MOVE)).isEmpty(),
                "unchanged MOVE produces no target line");
        middle.config(900, 800, 25, 3.5f);
        String moved = targetLines(capture(r, MotionEvent.ACTION_MOVE));
        check(moved.contains("scrollY=25") && moved.contains("ACTION_MOVE"),
                "changed scrollY on MOVE produces the new chain: " + moved.trim());
        check(targetLines(capture(r, MotionEvent.ACTION_MOVE)).isEmpty(),
                "the new chain is not repeated");

        setDisallow(middle, true);
        String flagged = targetLines(capture(r, MotionEvent.ACTION_MOVE));
        check(flagged.contains("ACTION_MOVE")
                        && flagged.contains("scrollY=25 translationY=3.5 disallowIntercept=true"),
                "changed disallowIntercept is reported");

        leaf.config(300, 200, 31, 6.5f);
        check(targetLines(capture(r, MotionEvent.ACTION_UP)).isEmpty(),
                "UP does not snapshot the target chain");

        setTarget(middle, root); // a cycle is stopped by the depth guard / identity check
        String cycle = targetLines(capture(r, MotionEvent.ACTION_MOVE));
        check(cycle.contains(root.getClass().getName()) && cycle.contains("...")
                        && cycle.length() < 1500,
                "chain change is reported and a cycle cannot loop: " + cycle.trim());

        // Restore a valid tree, then check that one reflection/bad-root error is bounded and harmless.
        setTarget(middle, leaf);
        views.clear();
        views.add(root);
        @SuppressWarnings({"rawtypes", "unchecked"})
        List raw = views;
        raw.add("not-a-view");
        String bad = capture(r, MotionEvent.ACTION_MOVE);
        check(bad.contains("[aosp-views] input targets error: java.lang.ClassCastException"),
                "bad root reports a single reflection/traversal error");
        String after = capture(r, MotionEvent.ACTION_MOVE);
        check(targetLines(after).isEmpty(), "diagnostics stop after the bounded error");

        System.out.println(sFailures == 0 ? "ALL PASSED" : sFailures + " FAILED");
        System.exit(sFailures == 0 ? 0 : 1);
    }
}
