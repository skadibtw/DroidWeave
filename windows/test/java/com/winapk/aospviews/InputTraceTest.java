package com.winapk.aospviews;

import android.os.Looper;
import android.view.InputChannel;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.MotionEvent;

import com.macapk.loader.InputSamples;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Synthetic check of the optional WINAPK_AOSP_INPUT_TRACE diagnostics. */
public final class InputTraceTest {
    private static final long MS = 1_000_000L;
    private static final int DEVICE_ID = 7;
    private static int sFailures;

    private static void check(boolean ok, String what) {
        System.out.println("  [" + (ok ? "PASS" : "FAIL") + "] " + what);
        if (!ok) sFailures++;
    }

    private static final class Receiver extends InputEventReceiver {
        final List<MotionEvent> got = new ArrayList<>();
        int pending;
        Receiver() { super(new InputChannel(), Looper.myLooper()); }
        @Override public void onInputEvent(InputEvent e) {
            MotionEvent m = (MotionEvent) e;
            got.add(MotionEvent.obtain(m));
            finishInputEvent(e, m.getActionMasked() != MotionEvent.ACTION_UP);
        }
        @Override public void onBatchedInputEventPending(int source) { pending++; }
    }

    private static MotionEvent event(int action, long timeNs, float rawX, float rawY, int tool,
            int source, float vscroll, float hscroll) {
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        p.toolType = tool;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = rawX;
        c.y = rawY;
        c.pressure = 1f;
        c.size = 1f;
        if (action == MotionEvent.ACTION_SCROLL) {
            c.setAxisValue(MotionEvent.AXIS_VSCROLL, vscroll);
            c.setAxisValue(MotionEvent.AXIS_HSCROLL, hscroll);
        }
        long ms = timeNs / MS;
        MotionEvent e = MotionEvent.obtain(ms, ms, action, 1, new MotionEvent.PointerProperties[] {p},
                new MotionEvent.PointerCoords[] {c}, 0, 0, 1f, 1f, DEVICE_ID, 0, source, 0);
        InputSamples.setEventTimeNanos(e, timeNs);
        return e;
    }

    private static MotionEvent touch(int action, long timeNs, float x, float y) {
        return event(action, timeNs, x, y, MotionEvent.TOOL_TYPE_FINGER,
                InputDevice.SOURCE_TOUCHSCREEN, 0f, 0f);
    }

    private static List<MotionEvent> run() {
        Receiver r = new Receiver();
        long t0 = System.nanoTime();
        NativeInputEventReceiver.read(r, touch(MotionEvent.ACTION_DOWN, t0 - 30 * MS, 200, 100));
        NativeInputEventReceiver.read(r, touch(MotionEvent.ACTION_MOVE, t0 - 20 * MS, 210, 105));
        NativeInputEventReceiver.read(r, touch(MotionEvent.ACTION_MOVE, t0 - 16 * MS, 220, 110));
        check(r.consumeBatchedInputEvents(t0), "the frame consumed the batched moves");
        NativeInputEventReceiver.read(r, touch(MotionEvent.ACTION_UP, t0 - 10 * MS, 230, 115));
        NativeInputEventReceiver.read(r, touch(MotionEvent.ACTION_CANCEL, t0 - 5 * MS, 240, 120));
        NativeInputEventReceiver.read(r, event(MotionEvent.ACTION_SCROLL, t0 - 1 * MS, 250, 125,
                MotionEvent.TOOL_TYPE_MOUSE, InputDevice.SOURCE_MOUSE, -2.5f, 1.25f));
        return r.got;
    }

    private static final class Dispatch {
        int seq, historySize, device, tool, pointers;
        long delayUs;
        String action, tail;
    }

    public static void main(String[] args) throws Exception {
        final boolean enabled = "1".equals(System.getenv("WINAPK_AOSP_INPUT_TRACE"));
        if (Looper.myLooper() == null) Looper.prepare();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream oldErr = System.err;
        System.setErr(new PrintStream(err, true, StandardCharsets.UTF_8));
        List<MotionEvent> got;
        try {
            got = run();
        } finally {
            System.setErr(oldErr);
        }
        String log = err.toString(StandardCharsets.UTF_8);

        check(got.size() == 5, "five events dispatched (" + got.size() + ")");
        int[] expected = {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_SCROLL};
        for (int i = 0; i < Math.min(got.size(), expected.length); i++) {
            check(got.get(i).getActionMasked() == expected[i], "event[" + i + "] action "
                    + MotionEvent.actionToString(expected[i]));
        }
        MotionEvent move = got.size() > 1 ? got.get(1) : null;
        check(move != null && move.getHistorySize() >= 1,
                "batched MOVE has history (" + (move != null ? move.getHistorySize() : -1) + ")");
        MotionEvent scroll = got.size() > 4 ? got.get(4) : null;
        check(scroll != null && scroll.getAxisValue(MotionEvent.AXIS_VSCROLL) == -2.5f
                        && scroll.getAxisValue(MotionEvent.AXIS_HSCROLL) == 1.25f,
                "SCROLL kept its axes");

        if (!enabled) {
            check(!log.contains("[aosp-views] input dispatch") && !log.contains("[aosp-views] input finish"),
                    "no input trace lines without WINAPK_AOSP_INPUT_TRACE=1");
            System.out.println(sFailures == 0 ? "ALL PASSED" : sFailures + " FAILED");
            System.exit(sFailures == 0 ? 0 : 1);
        }

        System.out.println("captured trace:");
        System.out.print(log);
        Pattern dispatch = Pattern.compile(
                "^\\[aosp-views\\] input dispatch seq=(\\d+) (ACTION_[A-Z_]+) historySize=(\\d+)"
                        + " delayUs=(-?\\d+) x=([-0-9.eE]+) y=([-0-9.eE]+) device=(\\d+)"
                        + " tool=(\\d+) pointers=(\\d+)(.*)$");
        Pattern finish = Pattern.compile(
                "^\\[aosp-views\\] input finish seq=(\\d+) handled=(true|false)$");
        List<Dispatch> dispatches = new ArrayList<>();
        List<Integer> finishSeq = new ArrayList<>();
        List<Boolean> finishHandled = new ArrayList<>();
        for (String line : log.split("\\R")) {
            if (line.isEmpty()) continue;
            Matcher m = dispatch.matcher(line);
            if (m.matches()) {
                Dispatch d = new Dispatch();
                d.seq = Integer.parseInt(m.group(1));
                d.action = m.group(2);
                d.historySize = Integer.parseInt(m.group(3));
                d.delayUs = Long.parseLong(m.group(4));
                d.device = Integer.parseInt(m.group(7));
                d.tool = Integer.parseInt(m.group(8));
                d.pointers = Integer.parseInt(m.group(9));
                d.tail = m.group(10);
                dispatches.add(d);
                continue;
            }
            m = finish.matcher(line);
            if (m.matches()) {
                finishSeq.add(Integer.parseInt(m.group(1)));
                finishHandled.add(Boolean.parseBoolean(m.group(2)));
                continue;
            }
            check(false, "unexpected trace line: " + line);
        }
        check(dispatches.size() == 5, "five dispatch trace lines (" + dispatches.size() + ")");
        check(finishSeq.size() == 5, "five finish trace lines (" + finishSeq.size() + ")");
        String[] actions = {"ACTION_DOWN", "ACTION_MOVE", "ACTION_UP", "ACTION_CANCEL", "ACTION_SCROLL"};
        for (int i = 0; i < Math.min(dispatches.size(), actions.length); i++) {
            Dispatch d = dispatches.get(i);
            check(d.action.equals(actions[i]), "trace[" + i + "] " + actions[i] + " (got " + d.action + ")");
            check(d.device == DEVICE_ID, "trace[" + i + "] device=" + DEVICE_ID + " (got " + d.device + ")");
            check(d.pointers == 1, "trace[" + i + "] pointers=1");
            check(d.delayUs >= 0, "trace[" + i + "] delayUs is non-negative (" + d.delayUs + ")");
            if (i == 0 || i == 3) check(d.tool == MotionEvent.TOOL_TYPE_FINGER, "trace[" + i + "] tool=finger");
            if (i == 4) {
                check(d.tool == MotionEvent.TOOL_TYPE_MOUSE, "trace[" + i + "] tool=mouse");
                check(d.tail.contains("vscroll=-2.5") && d.tail.contains("hscroll=1.25"),
                        "trace[" + i + "] scroll axes (" + d.tail.trim() + ")");
            }
            if (i == 1) {
                check(move != null && d.historySize == move.getHistorySize(),
                        "trace[1] historySize matches the event (" + d.historySize + ")");
            }
            if (i < finishSeq.size()) {
                check(finishSeq.get(i) == d.seq, "trace[" + i + "] finish has dispatch seq " + d.seq);
                boolean expectedHandled = i != 2;
                check(finishHandled.get(i) == expectedHandled,
                        "trace[" + i + "] actual finish handled=" + expectedHandled
                                + " (got " + finishHandled.get(i) + ")");
            }
        }
        System.out.println(sFailures == 0 ? "ALL PASSED" : sFailures + " FAILED");
        System.exit(sFailures == 0 ? 0 : 1);
    }
}
