package com.winapk.aospviews;

import android.os.Handler;
import android.os.Looper;
import android.view.InputDevice;
import android.view.MotionEvent;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/** Synthetic check of AospInput.touchAt's MotionEvent fields and DOWN/MOVE/UP sequence. */
public final class AospInputTouchTest {

    private static Looper privateLooper() throws Exception {
        java.lang.reflect.Constructor<Looper> c = Looper.class.getDeclaredConstructor(boolean.class);
        c.setAccessible(true);
        return c.newInstance(false);
    }

    private static final class Capture extends Handler {
        final List<Runnable> posted = new ArrayList<>();
        Capture() throws Exception { super(privateLooper()); }
        @Override public boolean post(Runnable r) { posted.add(r); return true; }
    }

    private static MotionEvent eventOf(Runnable r) throws Exception {
        for (Class<?> c = r.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (MotionEvent.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return (MotionEvent) f.get(r);
                }
            }
        }
        for (Class<?> c = r.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Runnable.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Object v = f.get(r);
                    if (v != null && v != r) return eventOf((Runnable) v);
                }
            }
        }
        throw new IllegalStateException("no MotionEvent in " + r.getClass());
    }

    private static int failures = 0;

    private static void check(boolean ok, String what) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    private static void checkEq(Object actual, Object expected, String what) {
        check(expected.equals(actual), what + " (expected " + expected + ", got " + actual + ")");
    }

    private static void checkF(float actual, float expected, String what) {
        check(Float.compare(actual, expected) == 0, what + " (expected " + expected + ", got " + actual + ")");
    }

    public static void main(String[] args) throws Exception {
        Capture capture = new Capture();
        Field sMain = AospWindows.class.getDeclaredField("sMain");
        sMain.setAccessible(true);
        sMain.set(null, capture);

        AospInput input = new AospInput();
        input.touchAt(MotionEvent.ACTION_DOWN, 10f, 20f);
        Thread.sleep(3);
        input.touchAt(MotionEvent.ACTION_MOVE, 12.5f, 16.25f);
        Thread.sleep(3);
        input.touchAt(MotionEvent.ACTION_UP, 14f, 11f);

        checkEq(capture.posted.size(), 3, "posted event count");
        int[] expectedActions = {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP};
        float[] ex = {10f, 12.5f, 14f};
        float[] ey = {20f, 16.25f, 11f};
        long downTime = -1;
        long prevEventTime = -1;
        for (int i = 0; i < capture.posted.size() && i < 3; i++) {
            MotionEvent ev = eventOf(capture.posted.get(i));
            String tag = "event[" + i + "] " + MotionEvent.actionToString(ev.getAction());
            System.out.println("  " + tag + " toolType=" + ev.getToolType(0) + " pressure=" + ev.getPressure(0)
                    + " size=" + ev.getSize(0) + " source=0x" + Integer.toHexString(ev.getSource())
                    + " buttons=" + ev.getButtonState() + " meta=" + ev.getMetaState()
                    + " flags=" + ev.getFlags() + " x=" + ev.getX() + " y=" + ev.getY()
                    + " down=" + ev.getDownTime() + " time=" + ev.getEventTime());
            checkEq(ev.getActionMasked(), expectedActions[i], tag + " action");
            checkEq(ev.getPointerCount(), 1, tag + " pointerCount");
            checkEq(ev.getPointerId(0), 0, tag + " pointerId");
            checkEq(ev.getToolType(0), MotionEvent.TOOL_TYPE_FINGER, tag + " toolType");
            MotionEvent.PointerProperties pp = new MotionEvent.PointerProperties();
            ev.getPointerProperties(0, pp);
            checkEq(pp.id, 0, tag + " PointerProperties.id");
            checkEq(pp.toolType, MotionEvent.TOOL_TYPE_FINGER, tag + " PointerProperties.toolType");
            checkF(ev.getX(), ex[i], tag + " x");
            checkF(ev.getY(), ey[i], tag + " y");
            checkF(ev.getRawX(), ex[i], tag + " rawX");
            checkF(ev.getRawY(), ey[i], tag + " rawY");
            checkF(ev.getPressure(0), 1f, tag + " pressure");
            checkF(ev.getSize(0), 1f, tag + " size");
            checkEq(ev.getSource(), InputDevice.SOURCE_TOUCHSCREEN, tag + " source");
            checkEq(ev.getButtonState(), 0, tag + " buttonState");
            checkEq(ev.getMetaState(), 0, tag + " metaState");
            checkEq(ev.getFlags(), 0, tag + " flags");
            if (i == 0) downTime = ev.getDownTime();
            checkEq(ev.getDownTime(), downTime, tag + " downTime held from DOWN");
            check(ev.getEventTime() >= downTime && ev.getEventTime() >= prevEventTime,
                    tag + " eventTime monotonic from downTime");
            prevEventTime = ev.getEventTime();
            ev.recycle();
        }
        if (failures > 0) {
            System.out.println("FAILED: " + failures);
            System.exit(1);
        }
        System.out.println("ALL PASSED");
    }
}
