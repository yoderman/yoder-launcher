# The map engine's native code looks up its Java classes by name, so none of them may be removed.
-keep class org.maplibre.** { *; }

# Keeps crash reports readable, at little cost in size.
-dontobfuscate
