# xAgent CV R8 rules.
# Both model runtimes call into Java/Kotlin from native code (JNI), so the classes and members
# they look up by name must survive shrinking and obfuscation.

# ---- PyTorch Mobile (org.pytorch:pytorch_android_lite) ----
# The AAR ships no consumer rules. libpytorch_jni_lite.so resolves these classes by name.
-keep class org.pytorch.** { *; }
-keepclasseswithmembers class org.pytorch.** {
    native <methods>;
}

# ---- fbjni (shared by PyTorch Mobile and ExecuTorch) ----
-keep class com.facebook.jni.** { *; }
-keep @com.facebook.jni.annotations.DoNotStrip class * { *; }
-keepclassmembers class * {
    @com.facebook.jni.annotations.DoNotStrip *;
}
-keep class com.facebook.soloader.** { *; }
-dontwarn com.facebook.soloader.**
-dontwarn com.facebook.jni.**

# ---- ExecuTorch (org.pytorch:executorch-android) ----
# The AAR ships consumer rules for org.pytorch.executorch.**; the org.pytorch.** rule above
# already covers them, this keeps the callback interface explicit.
-keep interface org.pytorch.executorch.extension.llm.LlmCallback { *; }
-keep class * implements org.pytorch.executorch.extension.llm.LlmCallback { *; }

# Keep line numbers for readable crash reports.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
