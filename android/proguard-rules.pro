# Debug logging is a user-facing setting, so Log calls must survive R8.
# Never add -assumenosideeffects for android.util.Log here.
-keep class com.drdisagree.teledrive.core.common.SafeLog { *; }
-keep class android.util.Log { *; }

# TDLib is reached through JNI, so its classes and native callbacks must stay.
-keep class org.drinkless.tdlib.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Room entities are constructed reflectively by generated code.
-keep class com.drdisagree.teledrive.data.local.entity.** { *; }
-keep class com.drdisagree.teledrive.data.local.dao.** { *; }

# kotlinx.serialization keeps generated serializers on the classes themselves.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.drdisagree.teledrive.data.remote.telegram.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.drdisagree.teledrive.data.remote.telegram.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Apache Commons Compress references these optional codecs. TeleDrive does not bundle
# their runtime libraries, so keep the archive support while suppressing only these
# optional class-presence warnings during R8 shrinking.
-dontwarn com.github.luben.zstd.ZstdInputStream
-dontwarn org.brotli.dec.BrotliInputStream

# vc235 item 3: NextLib extension renderers are reached reflectively
# (package moved between releases) and through JNI.
-keep class io.github.anilbeesetti.** { *; }
-dontwarn io.github.anilbeesetti.**

# vc284: Rust lane threads call Progress by name (onAcked /
# onResumeState / onWait); a minified build must not rename
# them or progress dies silently while bytes move.
-keep class com.drdisagree.teledrive.core.fastupload.FastUploadNative { *; }
-keep interface com.drdisagree.teledrive.core.fastupload.FastUploadNative$Progress { *; }
-keepclassmembers class * implements com.drdisagree.teledrive.core.fastupload.FastUploadNative$Progress {
    void onAcked(long, long, int, int);
    void onResumeState(java.lang.String);
    void onWait(long, boolean);
}
