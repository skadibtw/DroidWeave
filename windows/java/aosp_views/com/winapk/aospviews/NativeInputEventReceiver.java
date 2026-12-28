// The natives of AOSP's android.view.InputEventReceiver (android_view_InputEventReceiver.cpp on
// Android: events read off the window's InputChannel, handed to dispatchInputEvent on the
// receiver's looper). Here the "channel" is the InputChannel object the window session handed out
// at addToDisplay: each receiver is recorded by its channel, and InputRouter delivers the host's
// events to the window's receiver on the main looper, as the native side does with an event it
// read (docs/research/aosp-views.md, step V2), through the receiver's InputConsumer: a move waits
// for the frame it is drawn in. Finishing an event has nothing to tell a dispatcher.
package com.winapk.aospviews;

import android.os.MessageQueue;
import android.view.InputChannel;
import android.view.InputEvent;
import android.view.InputEventReceiver;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManagerGlobal;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

public final class NativeInputEventReceiver {
    private NativeInputEventReceiver() {}

    private static final ConcurrentHashMap<Long, WeakReference<InputEventReceiver>> sReceivers =
            new ConcurrentHashMap<>();
    private static final Map<InputChannel, WeakReference<InputEventReceiver>> sByChannel =
            java.util.Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<InputEventReceiver, InputConsumer> sConsumers =
            java.util.Collections.synchronizedMap(new WeakHashMap<>());
    private static final AtomicLong sNext = new AtomicLong(1);
    private static final AtomicInteger sSeq = new AtomicInteger(1);
    private static volatile Method sDispatch;
    /** WINAPK_AOSP_INPUT_TRACE=1: the dispatched DOWN, MOVE, UP, CANCEL and SCROLL events,
     *  their delay from eventTime, whether the receiver finished them as handled, and a
     *  changed DOWN/MOVE touch-target chain. */
    private static final boolean TRACE = "1".equals(System.getenv("WINAPK_AOSP_INPUT_TRACE"));
    private static final java.util.Set<Integer> sTraced = TRACE ? ConcurrentHashMap.newKeySet() : null;
    private static final int TARGET_MAX_WINDOWS = 8;
    private static final int TARGET_MAX_DEPTH = 32;
    private static final int TARGET_MAX_CHARS = 4096;
    private static final int TARGET_MAX_LOGS = 256;
    private static String sLastTargets;
    private static int sTargetLogs;
    private static int sDisallowMask, sVisibilityMask = 0xC;
    private static boolean sTargetFieldsTried, sTargetsDisabled, sTargetLimitLogged, sTargetErrorLogged;
    private static Field sFirstTouchTarget, sTouchChild, sGroupFlags, sDisallowBoolean;
    private static Field sChildren, sChildrenCount, sTop, sBottom, sViewFlags, sRenderNode;

    public static long nativeInit(WeakReference<InputEventReceiver> receiver, InputChannel channel,
            MessageQueue queue) {
        long id = sNext.getAndIncrement();
        sReceivers.put(id, receiver);
        if (channel != null) sByChannel.put(channel, receiver);
        return id;
    }

    public static void nativeDispose(long receiverPtr) { sReceivers.remove(receiverPtr); }

    public static void nativeFinishInputEvent(long receiverPtr, int seq, boolean handled) {
        if (TRACE && sTraced.remove(seq)) {
            System.err.println(AospWindows.TAG + "input finish seq=" + seq + " handled=" + handled);
        }
    }

    public static void nativeReportTimeline(long receiverPtr, int inputEventId, long gpuCompletedTime,
            long presentTime) {}

    public static boolean nativeConsumeBatchedInputEvents(long receiverPtr, long frameTimeNanos) {
        WeakReference<InputEventReceiver> ref = sReceivers.get(receiverPtr);
        InputEventReceiver receiver = ref != null ? ref.get() : null;
        InputConsumer c = receiver != null ? sConsumers.get(receiver) : null;
        return c != null && c.consumeBatched(receiver, frameTimeNanos);
    }

    public static String nativeDump(long receiverPtr, String prefix) { return prefix + "(Win.apk: in-process channel)"; }

    /** The receiver reading the window's channel, or null (none made yet, or disposed). */
    static InputEventReceiver receiverFor(InputChannel channel) {
        if (channel == null) return null;
        WeakReference<InputEventReceiver> r = sByChannel.get(channel);
        return r != null ? r.get() : null;
    }

    /** An event for the window, as if read off its channel. The receiver's looper. */
    static void read(InputEventReceiver receiver, InputEvent event) {
        sConsumers.computeIfAbsent(receiver, r -> new InputConsumer()).read(receiver, event);
    }

    private static void traceDispatch(int seq, MotionEvent e) {
        final int action = e.getActionMasked();
        if (action != MotionEvent.ACTION_DOWN && action != MotionEvent.ACTION_MOVE
                && action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL
                && action != MotionEvent.ACTION_SCROLL) return;
        if (sTraced.size() >= 1024) sTraced.clear();
        sTraced.add(seq);
        final long delayUs = (System.nanoTime() - e.getEventTimeNanos()) / 1000L;
        System.err.println(AospWindows.TAG + "input dispatch seq=" + seq + " "
                + MotionEvent.actionToString(e.getAction()) + " historySize=" + e.getHistorySize()
                + " delayUs=" + delayUs + " x=" + e.getX() + " y=" + e.getY()
                + " device=" + e.getDeviceId() + " tool=" + e.getToolType(0)
                + " pointers=" + e.getPointerCount()
                + (action == MotionEvent.ACTION_SCROLL
                        ? " vscroll=" + e.getAxisValue(MotionEvent.AXIS_VSCROLL)
                                + " hscroll=" + e.getAxisValue(MotionEvent.AXIS_HSCROLL)
                        : ""));
    }

    private static void resolveTargetFields() throws ReflectiveOperationException {
        if (sTargetFieldsTried) return;
        synchronized (NativeInputEventReceiver.class) {
            if (sTargetFieldsTried) return;
            Field first = ViewGroup.class.getDeclaredField("mFirstTouchTarget");
            first.setAccessible(true);
            Field child = first.getType().getDeclaredField("child");
            child.setAccessible(true);
            sFirstTouchTarget = first;
            sTouchChild = child;
            Field children = ViewGroup.class.getDeclaredField("mChildren");
            children.setAccessible(true);
            Field count = ViewGroup.class.getDeclaredField("mChildrenCount");
            count.setAccessible(true);
            Field top = View.class.getDeclaredField("mTop");
            top.setAccessible(true);
            Field bottom = View.class.getDeclaredField("mBottom");
            bottom.setAccessible(true);
            Field viewFlags = View.class.getDeclaredField("mViewFlags");
            viewFlags.setAccessible(true);
            sChildren = children;
            sChildrenCount = count;
            sTop = top;
            sBottom = bottom;
            sViewFlags = viewFlags;
            try {
                Field visibility = View.class.getDeclaredField("VISIBILITY_MASK");
                visibility.setAccessible(true);
                sVisibilityMask = visibility.getInt(null);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // AOSP's VISIBILITY_MASK is 0xC.
            }
            try {
                Field renderNode = View.class.getDeclaredField("mRenderNode");
                renderNode.setAccessible(true);
                sRenderNode = renderNode;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Child translationY is optional.
            }
            try {
                Field flags = ViewGroup.class.getDeclaredField("mGroupFlags");
                flags.setAccessible(true);
                Field mask = ViewGroup.class.getDeclaredField("FLAG_DISALLOW_INTERCEPT");
                mask.setAccessible(true);
                int value = mask.getInt(null);
                if (value != 0) {
                    sGroupFlags = flags;
                    sDisallowMask = value;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                try {
                    Field disallow = ViewGroup.class.getDeclaredField("disallowIntercept");
                    disallow.setAccessible(true);
                    sDisallowBoolean = disallow;
                } catch (ReflectiveOperationException | RuntimeException ignoredToo) {
                    // The optional flag is left out.
                }
            }
            sTargetFieldsTried = true;
        }
    }

    private static Boolean disallowIntercept(ViewGroup group) {
        if (sGroupFlags != null) {
            try {
                return (sGroupFlags.getInt(group) & sDisallowMask) != 0;
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall through to the boolean field, if any.
            }
        }
        if (sDisallowBoolean != null) {
            try {
                return sDisallowBoolean.getBoolean(group);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Unknown.
            }
        }
        return null;
    }

    private static Float childTranslationY(View child) {
        if (sRenderNode == null) return null;
        try {
            Object node = sRenderNode.get(child);
            if (node instanceof android.graphics.RenderNode renderNode) {
                return renderNode.getTranslationY();
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // At risk of an unavailable native RenderNode, leave translationY out.
        }
        return null;
    }

    private static void appendGroupChildren(StringBuilder sb, ViewGroup group) throws ReflectiveOperationException {
        int count = sChildrenCount.getInt(group);
        sb.append(" children=").append(count);
        View[] children = (View[]) sChildren.get(group);
        if (children == null || count <= 0) return;
        int limit = Math.min(Math.min(count, children.length), 4);
        if (limit <= 0) return;
        sb.append('[');
        for (int i = 0; i < limit; i++) {
            if (i > 0) sb.append("; ");
            View child = children[i];
            if (child == null) {
                sb.append("null");
                continue;
            }
            sb.append(child.getClass().getName())
                    .append(" top=").append(sTop.getInt(child))
                    .append(" bottom=").append(sBottom.getInt(child));
            Float translationY = childTranslationY(child);
            if (translationY != null) sb.append(" translationY=").append(translationY);
            sb.append(" visibility=").append(sViewFlags.getInt(child) & sVisibilityMask);
            if (sb.length() > TARGET_MAX_CHARS) return;
        }
        if (sb.length() <= TARGET_MAX_CHARS) sb.append(']');
    }

    private static boolean appendTargetNode(StringBuilder sb, View view, boolean terminalGroup)
            throws ReflectiveOperationException {
        sb.append(view.getClass().getName()).append('(')
                .append(view.getWidth()).append('x').append(view.getHeight())
                .append(" scrollY=").append(view.getScrollY())
                .append(" translationY=").append(view.getTranslationY());
        if (view instanceof ViewGroup group) {
            Boolean disallow = disallowIntercept(group);
            if (disallow != null) sb.append(" disallowIntercept=").append(disallow);
            if (terminalGroup) appendGroupChildren(sb, group);
        }
        sb.append(')');
        if (sb.length() > TARGET_MAX_CHARS) {
            sb.setLength(TARGET_MAX_CHARS);
            sb.append("...");
            return false;
        }
        return true;
    }

    private static View targetChild(ViewGroup group) throws ReflectiveOperationException {
        Object target = sFirstTouchTarget.get(group);
        if (target == null) return null;
        Object child = sTouchChild.get(target);
        return child instanceof View view ? view : null;
    }

    private static String targetsSnapshot() throws ReflectiveOperationException {
        List<View> roots = WindowManagerGlobal.getInstance().getWindowViews();
        if (roots == null || roots.isEmpty()) return null;
        StringBuilder sb = new StringBuilder(256);
        int shown = 0;
        for (View root : roots) {
            if (root == null) continue;
            if (shown >= TARGET_MAX_WINDOWS) break;
            if (shown > 0) sb.append("; ");
            sb.append("w[").append(shown).append("]=");
            View view = root;
            java.util.IdentityHashMap<View, Boolean> seen = new java.util.IdentityHashMap<>();
            for (int depth = 0; ; depth++) {
                if (seen.put(view, Boolean.TRUE) != null) {
                    sb.append("...");
                    break;
                }
                View next = null;
                if (view instanceof ViewGroup group) {
                    next = targetChild(group);
                    if (next == view) next = null;
                }
                if (!appendTargetNode(sb, view, next == null)) break;
                if (next == null) break;
                if (depth >= TARGET_MAX_DEPTH) {
                    sb.append(" > ...");
                    break;
                }
                sb.append(" > ");
                view = next;
            }
            shown++;
            if (sb.length() > TARGET_MAX_CHARS) break;
        }
        int total = 0;
        for (View root : roots) if (root != null) total++;
        if (total > shown) sb.append("; ...(+").append(total - shown).append(" windows)");
        return sb.toString();
    }

    private static void traceTargets(int seq, int action) {
        if (sTargetsDisabled) return;
        try {
            resolveTargetFields();
            String snapshot = targetsSnapshot();
            if (snapshot == null) {
                sLastTargets = null;
                return;
            }
            if (snapshot.equals(sLastTargets)) return;
            if (sTargetLogs >= TARGET_MAX_LOGS) {
                if (!sTargetLimitLogged) {
                    sTargetLimitLogged = true;
                    System.err.println(AospWindows.TAG + "input targets: log limit reached");
                }
                sTargetsDisabled = true;
                return;
            }
            sTargetLogs++;
            sLastTargets = snapshot;
            System.err.println(AospWindows.TAG + "input targets seq=" + seq + " "
                    + MotionEvent.actionToString(action) + " " + snapshot);
        } catch (Throwable t) {
            sTargetsDisabled = true;
            if (!sTargetErrorLogged) {
                sTargetErrorLogged = true;
                System.err.println(AospWindows.TAG + "input targets error: " + t.getClass().getName());
            }
        }
    }

    /** The native side's call: the receiver's dispatchInputEvent(seq, event), on its looper. */
    static void dispatch(InputEventReceiver receiver, InputEvent event) {
        final int seq = sSeq.getAndIncrement();
        int targetAction = -1;
        if (TRACE && event instanceof MotionEvent me) {
            traceDispatch(seq, me);
            final int action = me.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                // Captured before dispatch: the receiver may recycle the event.
                targetAction = action;
            }
        }
        try {
            Method m = sDispatch;
            if (m == null) {
                m = InputEventReceiver.class.getDeclaredMethod("dispatchInputEvent", int.class, InputEvent.class);
                m.setAccessible(true);
                sDispatch = m;
            }
            m.invoke(receiver, seq, event);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable t = e.getCause();
            if (t instanceof RuntimeException re) throw re;
            if (t instanceof Error er) throw er;
            throw new RuntimeException(t);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("InputEventReceiver.dispatchInputEvent", e);
        }
        if (targetAction != -1) traceTargets(seq, targetAction);
    }
}
