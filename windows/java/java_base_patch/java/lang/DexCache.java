// DexCache.java -- a stand-in for Android's hidden java.lang.DexCache.
//
// ByteDance's libjato Opt (Jato's ART optimizations in TikTok) resolves this class during
// startup and calls GetFieldID on it for the fields it knows from Android's runtime. HotSpot has
// no such class, FindClass returned null with a pending exception, and the next GetFieldID on
// that null class faulted inside jvm.dll. The fields have the Android types and are never read
// by the JVM itself; the optimizations that use them find no ART DexCache instances here.
package java.lang;

public final class DexCache {
    public long resolvedFields;
    public long resolvedMethods;
    public long resolvedTypes;
    public long strings;
    public long resolvedMethodTypes;
    public int numResolvedFields;
    public int numResolvedMethods;
    public int numResolvedTypes;
    public int numStrings;
    public int numResolvedMethodTypes;
    public long resolvedFieldsArray;
    public long resolvedTypesArray;
    public long stringsArray;
    public long resolvedMethodTypesArray;
    public long dexFile;
    public String location;
}
