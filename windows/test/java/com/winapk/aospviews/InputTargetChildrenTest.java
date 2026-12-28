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
import java.util.List;

/** Synthetic check of terminal ViewGroup children in WINAPK_AOSP_INPUT_TRACE. */
public final class InputTargetChildrenTest {
    private static final long MS = 1_000_000L;
    private static int sFailures;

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

    private static final class RootGroup extends TestGroup { RootGroup() {} }
    private static final class TerminalGroup extends TestGroup { TerminalGroup() {} }

    private static class TestView extends View {
        float ty;
        TestView() { super((Context) null); }
        @Override public float getTranslationY() { return ty; }
    }

    private static final class ChildA extends TestView { ChildA() {} }
    private static final class ChildB extends TestView { ChildB() {} }
    private static final class ChildC extends TestView { ChildC() {} }
    private static final class ChildD extends TestView { ChildD() {} }
    private static final class ChildE extends TestView { ChildE() {} }

    private static final class Receiver extends InputEventReceiver {
        Receiver() { super(new InputChannel(), Looper.myLooper()); }
        @Override public void onInputEvent(InputEvent e) { finishInputEvent(e, true); }
        @Override public void onBatchedInputEventPending(int source) {}
    }

    private static <T> T allocate(Class<T> c, sun.misc.Unsafe u) throws Exception {
        return c.cast(u.allocateInstance(c));
    }

    private static MotionEvent event(int action) {
        long ns = System.nanoTime();
        long ms = ns / MS;
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        p.toolType = MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = 200;
        c.y = 100;
        c.pressure = 1f;
        c.size = 1f;
        MotionEvent e = MotionEvent.obtain(ms, ms, action, 1, new MotionEvent.PointerProperties[] {p},
                new MotionEvent.PointerCoords[] {c}, 0, 0, 1f, 1f, 0, 0,
                InputDevice.SOURCE_TOUCHSCREEN, 0);
        InputSamples.setEventTimeNanos(e, ns);
        return e;
    }

    private static String capture(Receiver receiver, int action) {
        PrintStream oldErr = System.err;
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        try {
            NativeInputEventReceiver.dispatch(receiver, event(action));
        } finally {
            System.setErr(oldErr);
        }
        return err.toString(StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        final boolean enabled = "1".equals(System.getenv("WINAPK_AOSP_INPUT_TRACE"));
        if (Looper.myLooper() == null) Looper.prepare();
        Field unsafe = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        unsafe.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) unsafe.get(null);

        Field targetField = ViewGroup.class.getDeclaredField("mFirstTouchTarget");
        targetField.setAccessible(true);
        Field childField = targetField.getType().getDeclaredField("child");
        childField.setAccessible(true);
        Field childrenField = ViewGroup.class.getDeclaredField("mChildren");
        childrenField.setAccessible(true);
        Field countField = ViewGroup.class.getDeclaredField("mChildrenCount");
        countField.setAccessible(true);
        Field topField = View.class.getDeclaredField("mTop");
        topField.setAccessible(true);
        Field bottomField = View.class.getDeclaredField("mBottom");
        bottomField.setAccessible(true);
        Field flagsField = View.class.getDeclaredField("mViewFlags");
        flagsField.setAccessible(true);
        Field viewsField = WindowManagerGlobal.class.getDeclaredField("mViews");
        viewsField.setAccessible(true);

        RootGroup root = allocate(RootGroup.class, u);
        TerminalGroup terminal = allocate(TerminalGroup.class, u);
        root.config(1080, 1920, 0, 0f);
        terminal.config(1080, 1920, 0, 0f);
        Object rootTarget = u.allocateInstance(targetField.getType());
        childField.set(rootTarget, terminal);
        targetField.set(root, rootTarget);
        targetField.set(terminal, null);

        ChildA a = allocate(ChildA.class, u);
        ChildB b = allocate(ChildB.class, u);
        ChildC c = allocate(ChildC.class, u);
        ChildD d = allocate(ChildD.class, u);
        ChildE e = allocate(ChildE.class, u);
        View[] kids = {a, b, c, d, e};
        int[] tops = {10, 20, 30, 40, 50};
        int[] bottoms = {110, 120, 130, 140, 150};
        int[] flagValues = {0x10, 0x14, 0x18, 0x20, 0x00}; // visibility 0,4,8,0; 5th must be omitted
        for (int i = 0; i < kids.length; i++) {
            topField.setInt(kids[i], tops[i]);
            bottomField.setInt(kids[i], bottoms[i]);
            flagsField.setInt(kids[i], flagValues[i]);
        }
        childrenField.set(terminal, kids);
        countField.setInt(terminal, 5);
        // The non-terminal root's children must not be printed.
        childrenField.set(root, new View[] {terminal});
        countField.setInt(root, 1);

        @SuppressWarnings({"rawtypes", "unchecked"})
        List<View> views = (List<View>) viewsField.get(WindowManagerGlobal.getInstance());
        views.clear();
        views.add(root);
        Receiver receiver = new Receiver();
        String log = capture(receiver, MotionEvent.ACTION_DOWN);

        if (!enabled) {
            check(!log.contains("[aosp-views] input targets"), "no target trace without the variable");
            System.out.println(sFailures == 0 ? "ALL PASSED" : sFailures + " FAILED");
            System.exit(sFailures == 0 ? 0 : 1);
        }

        String line = null;
        for (String l : log.split("\\R")) {
            if (l.startsWith("[aosp-views] input targets ")) {
                line = l;
                break;
            }
        }
        check(line != null, "DOWN produced a target line");
        String kidsPart = "";
        if (line != null) {
            int at = line.indexOf(" children=");
            kidsPart = at >= 0 ? line.substring(at) : "";
        }
        check(line != null && line.contains("RootGroup") && line.contains("TerminalGroup")
                        && line.indexOf("RootGroup") < line.indexOf("TerminalGroup"),
                "root -> terminal chain remains");
        check(kidsPart.startsWith(" children=5["),
                "terminal ViewGroup reports real mChildrenCount=5: " + kidsPart);
        check(kidsPart.contains("ChildA top=10 bottom=110 visibility=0")
                        && kidsPart.contains("ChildB top=20 bottom=120 visibility=4")
                        && kidsPart.contains("ChildC top=30 bottom=130 visibility=8")
                        && kidsPart.contains("ChildD top=40 bottom=140 visibility=0"),
                "first four children have class, top/bottom and visibility");
        check(!kidsPart.contains("ChildE"),
                "only the first four children are printed");
        check(!kidsPart.contains("translationY="),
                "translationY is skipped when RenderNode is absent");
        int childMentions = kidsPart.split("\\$Child", -1).length - 1;
        check(childMentions == 4, "exactly four child entries (" + childMentions + ")");

        System.out.println(sFailures == 0 ? "ALL PASSED" : sFailures + " FAILED");
        System.exit(sFailures == 0 ? 0 : 1);
    }
}
