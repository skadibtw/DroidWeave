// SurfaceOwnershipTest -- the layer/owner/native-window ownership rules of Surface,
// SurfaceControl and SurfaceView, exercised on a plain JVM over the framework jars:
//
//   MACAPK_LOG_LEVEL=5 java -cp "<compiled Surface/SurfaceControl/SurfaceView>;<runtime/lib/*>;<test classes>" \
//       android.view.SurfaceOwnershipTest
//
// Checks: stable layer identity across SurfaceControl.copyFrom reuse; A->B->A owner
// changes; detach/null and release clearing the SurfaceView owner; transferFrom and
// copyFrom owner transfer/revocation; reparent of a container notifying its subtree;
// final-tree owner resolution and listener order in one transaction; stale tree
// versions ignored; Z-on-top layer answer; a TextureView-like Surface not stealing
// the owner; and concurrent native-window claims keeping Java/native owner and
// consumer in step. Prints PASS/FAIL and ALL PASSED, exits 1 on a failure.
package android.view;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

public class SurfaceOwnershipTest {
    static int failures;
    static Object unsafe;
    static Method allocateInstance;

    static void check(String what, boolean ok) {
        System.out.println((ok ? "ok   " : "FAIL ") + what);
        if (!ok) failures++;
    }

    static Field field(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    static SurfaceView newView(boolean onTop) throws Exception {
        if (unsafe == null) {
            Class<?> uc = Class.forName("sun.misc.Unsafe");
            Field f = uc.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            unsafe = f.get(null);
            allocateInstance = uc.getMethod("allocateInstance", Class.class);
        }
        SurfaceView v = (SurfaceView) allocateInstance.invoke(unsafe, SurfaceView.class);
        if (onTop) field(SurfaceView.class, "mZOrderOnTop").setBoolean(v, true);
        return v;
    }

    @SuppressWarnings("unchecked")
    static SurfaceView globalOwner() throws Exception {
        Field f = field(SurfaceView.class, "sNativeWindowOwner");
        WeakReference<SurfaceView> ref = (WeakReference<SurfaceView>) f.get(null);
        return ref != null ? ref.get() : null;
    }

    @SuppressWarnings("unchecked")
    static Surface currentConsumer() throws Exception {
        Field f = field(Surface.class, "sNativeConsumer");
        WeakReference<Surface> ref = (WeakReference<Surface>) f.get(null);
        return ref != null ? ref.get() : null;
    }

    static long longField(Class<?> c, String name) throws Exception {
        return field(c, name).getLong(null);
    }

    static Object surfaceLayer(Surface s) throws Exception {
        return field(Surface.class, "mControlLayer").get(s);
    }

    @SuppressWarnings("unchecked")
    static int layerSurfaceCount(Object layerToken, Surface s) throws Exception {
        Field f = layerToken.getClass().getDeclaredField("surfaces");
        f.setAccessible(true);
        List<WeakReference<Surface>> list = (List<WeakReference<Surface>>) f.get(layerToken);
        if (list == null) return 0;
        int n = 0;
        for (WeakReference<Surface> ref : list) if (ref.get() == s) n++;
        return n;
    }

    static SurfaceControl ownerControl(String name, SurfaceView owner) {
        return new SurfaceControl.Builder().setName(name).setBufferSize(16, 16)
                .setLocalOwnerView(owner).build();
    }

    static SurfaceControl layerControl(String name) {
        return new SurfaceControl.Builder().setName(name).setBufferSize(16, 16).build();
    }

    static void applyReparent(SurfaceControl sc, SurfaceControl parent) {
        new SurfaceControl.Transaction().reparent(sc, parent).apply();
    }

    static void aToBToAByConsumers() throws Exception {
        System.out.println("A -> B -> A native consumers");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        Surface sA = new Surface(cA), sB = new Surface(cB);
        sA.macapkNoteNativeWindowConsumer();
        check("first owner is A", globalOwner() == vA && sA.macapkGetOwnerSurfaceView() == vA);
        sB.macapkNoteNativeWindowConsumer();
        check("second owner is B", globalOwner() == vB && sB.macapkGetOwnerSurfaceView() == vB);
        sA.macapkNoteNativeWindowConsumer();
        check("A again wins over B (no stale local cache)", globalOwner() == vA);
        check("Java consumer is A", currentConsumer() == sA);
        sA.release();
        check("releasing the consumer clears the owner", globalOwner() == null);
        check("released Surface has no owner", sA.macapkGetOwnerSurfaceView() == null);
        sB.release();
        check("releasing a non-consumer leaves the owner clear", globalOwner() == null);
    }

    static void detachAndRelease() throws Exception {
        System.out.println("detach/null and release");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        SurfaceControl layer = layerControl("moving");
        Surface s = new Surface(layer);
        s.macapkNoteNativeWindowConsumer();
        check("a layer with no owner leaves no SurfaceView owner", globalOwner() == null);
        applyReparent(layer, cA);
        check("reparent under A sets A", s.macapkGetOwnerSurfaceView() == vA && globalOwner() == vA);
        applyReparent(layer, null);
        check("detach to null clears the local owner", s.macapkGetOwnerSurfaceView() == null);
        check("detach to null revokes the SurfaceView owner", globalOwner() == null);
        applyReparent(layer, cA);
        check("re-attaching restores A", globalOwner() == vA);
        s.release();
        check("release revokes the SurfaceView owner", globalOwner() == null);
        applyReparent(layer, cB);
        check("a released Surface ignores later reparents",
                s.macapkGetOwnerSurfaceView() == null && globalOwner() == null);

        Surface sConsumer = new Surface(cA), sOther = new Surface(cB);
        sConsumer.macapkNoteNativeWindowConsumer();
        check("consumer owner A", globalOwner() == vA);
        sOther.release();
        check("releasing a non-consumer does not revoke the owner", globalOwner() == vA);
        sConsumer.release();
        check("consumer release clears A", globalOwner() == null);
    }

    static void stableLayerIdentityAcrossHandleCopy() throws Exception {
        System.out.println("stable layer identity across SurfaceControl.copyFrom");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        SurfaceControl handle = layerControl("reused");
        Surface s = new Surface(handle);
        Object oldLayer = handle.macapkLayerToken();
        s.macapkNoteNativeWindowConsumer();
        SurfaceControl keep = new SurfaceControl(handle, "keep");
        handle.copyFrom(cB, "reused");
        check("handle now names B's layer", handle.isSameSurface(cB) && !handle.isSameSurface(keep));
        applyReparent(keep, cA);
        check("Surface follows the stable layer, not the reused handle",
                s.macapkGetOwnerSurfaceView() == vA && globalOwner() == vA);
        check("old layer still lists the Surface", layerSurfaceCount(oldLayer, s) == 1);
        s.copyFrom(cB);
        check("copyFrom to B moves the owner", s.macapkGetOwnerSurfaceView() == vB && globalOwner() == vB);
        check("copyFrom removes the Surface from the old layer", layerSurfaceCount(oldLayer, s) == 0);
        Object newLayer = cB.macapkLayerToken();
        s.release();
        check("release clears the owner", globalOwner() == null);
        check("release removes the Surface from the new layer", layerSurfaceCount(newLayer, s) == 0);
        keep.release();
        handle.release();
    }

    static void transferFrom() throws Exception {
        System.out.println("transferFrom");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        Surface s1 = new Surface(cA);
        s1.macapkNoteNativeWindowConsumer();
        long consumerVersion = longField(Surface.class, "sNativeConsumerVersion");
        Surface s2 = new Surface();
        s2.transferFrom(s1);
        check("other becomes released", !s1.isValid() && s2.isValid());
        check("this takes the layer and owner", s2.macapkGetOwnerSurfaceView() == vA
                && surfaceLayer(s2) == cA.macapkLayerToken() && globalOwner() == vA);
        check("native consumer moves to this", currentConsumer() == s2);
        check("consumer version advances", longField(Surface.class, "sNativeConsumerVersion") > consumerVersion);

        Surface s3 = new Surface(cB), s4 = new Surface();
        s4.transferFrom(s3);
        check("transfer of a non-consumer leaves the consumer alone", currentConsumer() == s2 && globalOwner() == vA);
        check("transferred non-consumer has its layer owner", s4.macapkGetOwnerSurfaceView() == vB);
        s2.release();
        check("releasing the transferred consumer clears the owner", globalOwner() == null);
        s4.release();
    }

    static void copyFromOwnerChanges() throws Exception {
        System.out.println("copyFrom owner changes");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        SurfaceControl noOwner = layerControl("no-owner");
        Surface s = new Surface();
        s.macapkNoteNativeWindowConsumer();
        s.copyFrom(cA);
        check("copyFrom to A sets owner", s.macapkGetOwnerSurfaceView() == vA && globalOwner() == vA);
        s.copyFrom(cB);
        check("copyFrom to B changes owner", s.macapkGetOwnerSurfaceView() == vB && globalOwner() == vB);
        s.copyFrom(noOwner);
        check("copyFrom to an ownerless layer clears and revokes",
                s.macapkGetOwnerSurfaceView() == null && globalOwner() == null);
        s.release();
    }

    static void reparentSubtreeAndTransactionOrder() throws Exception {
        System.out.println("reparent subtree and transaction order");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        SurfaceControl container = layerControl("container");
        SurfaceControl child = layerControl("child");
        Surface sChild = new Surface(child);
        Surface sContainer = new Surface(container);
        sChild.macapkNoteNativeWindowConsumer();
        List<String> events = new ArrayList<>();
        List<SurfaceView> childSeen = new ArrayList<>();
        child.addOnReparentListener((tx, parent) -> {
            events.add("child-1");
            childSeen.add(sChild.macapkGetOwnerSurfaceView());
        });
        child.addOnReparentListener((tx, parent) -> events.add("child-2"));
        List<SurfaceControl> containerParents = new ArrayList<>();
        container.addOnReparentListener((tx, parent) -> {
            events.add("container");
            containerParents.add(parent);
        });
        SurfaceControl.Transaction t = new SurfaceControl.Transaction();
        t.reparent(child, container);
        t.reparent(container, cA);
        t.apply();
        check("child resolves the final tree owner A", sChild.macapkGetOwnerSurfaceView() == vA);
        check("child surface publishes owner A", globalOwner() == vA);
        check("listeners run in transaction order: " + events,
                events.equals(java.util.Arrays.asList("child-1", "child-2", "container")));
        check("listener sees the owner already updated", childSeen.size() == 1 && childSeen.get(0) == vA);
        check("listener gets the new parent handle", containerParents.size() == 1 && containerParents.get(0) == cA);

        applyReparent(container, cB);
        check("moving a container updates its descendant Surface",
                sChild.macapkGetOwnerSurfaceView() == vB && globalOwner() == vB);
        applyReparent(container, null);
        check("detaching a container clears its descendant Surface",
                sChild.macapkGetOwnerSurfaceView() == null && globalOwner() == null);
        sContainer.release();
        sChild.release();
    }

    static void layerPostSurvivesParentHandleWalk() throws Exception {
        System.out.println("layer post and parent walk");
        SurfaceControl parent = layerControl("parent");
        SurfaceControl other = layerControl("other");
        Surface.MacapkLayerPost layerPost = (surface, frame) -> { };
        parent.macapkSetLayerPost(layerPost);
        SurfaceControl child = new SurfaceControl.Builder().setName("child")
                .setBufferSize(16, 16).setParent(parent).build();
        SurfaceControl walked = child.macapkParent();
        check("macapkParent returns a valid handle to the parent layer",
                walked != null && walked.isValid() && walked.macapkLayerPost() == layerPost);
        parent.copyFrom(other, "reused-parent");
        SurfaceControl walkedAgain = child.macapkParent();
        check("reusing the parent handle does not move the child's parent",
                walkedAgain != null && walkedAgain.macapkLayerPost() == layerPost);
        SurfaceControl child2 = new SurfaceControl.Builder().setName("child2")
                .setBufferSize(16, 16).setParent(parent).build();
        check("a child built after reuse follows the handle's new layer",
                child2.macapkParent() != null && child2.macapkParent().macapkLayerPost() == null);
        parent.release();
        other.release();
        child.release();
        child2.release();
    }

    static void staleTreeVersionIgnored() throws Exception {
        System.out.println("stale tree version");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        SurfaceControl layer = layerControl("versioned");
        Surface s = new Surface(layer);
        s.macapkNoteNativeWindowConsumer();
        applyReparent(layer, cA);
        long t1 = SurfaceControl.macapkTreeVersion();
        check("first reparent sets A", globalOwner() == vA);
        applyReparent(layer, cB);
        long t2 = SurfaceControl.macapkTreeVersion();
        check("second reparent sets B at a newer version", t2 > t1 && globalOwner() == vB);
        s.macapkNoteLayerOwner(layer.macapkLayerToken(), vA, t1);
        check("an older tree notification is ignored",
                s.macapkGetOwnerSurfaceView() == vB && globalOwner() == vB);
        s.release();
    }

    static void zOrderOnTop() throws Exception {
        System.out.println("Z-on-top");
        SurfaceView vTop = newView(true), vNormal = newView(false);
        SurfaceControl cTop = ownerControl("ctlTop", vTop), cNormal = ownerControl("ctlNormal", vNormal);
        SurfaceControl layer = layerControl("z");
        Surface s = new Surface(layer);
        s.macapkNoteNativeWindowConsumer();
        applyReparent(layer, cTop);
        check("top owner reports layer z 2", globalOwner() == vTop && SurfaceView.macapkNativeWindowLayerZ() == 2);
        applyReparent(layer, cNormal);
        check("normal owner reports layer z 1", globalOwner() == vNormal && SurfaceView.macapkNativeWindowLayerZ() == 1);
        applyReparent(layer, null);
        check("revoked owner keeps the below-window sticky answer", globalOwner() == null
                && SurfaceView.macapkNativeWindowLayerZ() == 1);
        s.release();
    }

    static void textureLikeSurface() throws Exception {
        System.out.println("TextureView-like Surface");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        Surface sView = new Surface(cA);
        sView.macapkNoteNativeWindowConsumer();
        check("SurfaceView consumer owns A", globalOwner() == vA);
        Surface sTexture = new Surface();
        android.graphics.SurfaceTexture st = (android.graphics.SurfaceTexture)
                allocateInstance.invoke(unsafe, android.graphics.SurfaceTexture.class);
        field(Surface.class, "mSurfaceTexture").set(sTexture, st);
        check("SurfaceTexture is visible through the accessor", sTexture.macapkGetSurfaceTexture() == st);
        sTexture.copyFrom(cB);
        check("a non-consumer texture Surface does not steal the owner", globalOwner() == vA);
        sTexture.release();
        check("releasing it leaves the real owner", globalOwner() == vA);
        sView.release();
        check("releasing the SurfaceView consumer clears A", globalOwner() == null);
    }

    static void concurrentClaims() throws Exception {
        System.out.println("concurrent native-window claims");
        SurfaceView vA = newView(false), vB = newView(false);
        SurfaceControl cA = ownerControl("ctlA", vA), cB = ownerControl("ctlB", vB);
        final Surface sA = new Surface(cA), sB = new Surface(cB);
        sA.macapkNoteNativeWindowConsumer();
        final int threads = 4, loops = 150;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1), done = new CountDownLatch(threads);
        for (int t = 0; t < threads; t++) {
            final int id = t;
            pool.execute(() -> {
                try {
                    start.await();
                    for (int i = 0; i < loops; i++) {
                        if (((id + i) & 1) == 0) sA.macapkNoteNativeWindowConsumer();
                        else sB.macapkNoteNativeWindowConsumer();
                    }
                } catch (Throwable e) {
                    e.printStackTrace(System.out);
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        check("worker threads finish", done.await(30, TimeUnit.SECONDS));
        pool.shutdownNow();
        Surface cur = currentConsumer();
        SurfaceView expected = cur != null ? cur.macapkGetOwnerSurfaceView() : null;
        check("global owner matches the final consumer (" + expected + ")", globalOwner() == expected);
        check("consumer is one of the two surfaces", cur == sA || cur == sB);
        sA.release();
        sB.release();
        check("all released leaves no owner", globalOwner() == null && currentConsumer() == null);
    }

    public static void main(String[] args) throws Exception {
        aToBToAByConsumers();
        detachAndRelease();
        stableLayerIdentityAcrossHandleCopy();
        transferFrom();
        copyFromOwnerChanges();
        reparentSubtreeAndTransactionOrder();
        layerPostSurvivesParentHandleWalk();
        staleTreeVersionIgnored();
        zOrderOnTop();
        textureLikeSurface();
        concurrentClaims();
        System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED");
        if (failures != 0) System.exit(1);
    }
}
