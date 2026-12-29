# Keep `Companion` object fields of serializable classes.
# This avoids serializer lookup through `getDeclaredClasses` as done for named companion objects.
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

# Keep `serializer()` on companion objects (both default and named) of serializable classes.
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep `INSTANCE.serializer()` of serializable objects.
-if @kotlinx.serialization.Serializable class ** {
    public static ** INSTANCE;
}
-keepclassmembers class <1> {
    public static <1> INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep org.fossify classes to preserve call stack package checks in getPackageName()
-keep class org.fossify.** { *; }

# Gson models serialized without @SerializedName
-keep class com.callpilot.phone.models.SpeedDial { *; }
-keep class com.callpilot.phone.models.PhoneAccountHandleModel { *; }

# Shizuku remote UserService, built-in PhonexaShellDaemon, and AIDL binder interface
-keep interface com.callpilot.phone.recorder.IShellService { *; }
-keep class com.callpilot.phone.recorder.IShellService$* { *; }
-keep class com.callpilot.phone.recorder.ShellService { *; }
-keep class com.callpilot.phone.recorder.PhonexaShellDaemon** { *; }
-keep class com.callpilot.phone.recorder.ShellAiCallBridge** { *; }

# Wireless ADB pairing & TLS (libadb-android:3.1.1, spake2-android:2.2.1, conscrypt-android:2.5.3, BouncyCastle:1.80)
# Sources:
#   https://github.com/MuntashirAkon/libadb-android
#   https://github.com/MuntashirAkon/spake2-java
#   https://github.com/google/conscrypt/blob/master/android/proguard-rules.pro
-keep class io.github.muntashirakon.adb.** { *; }
-keep class io.github.muntashirakon.crypto.** { *; }
-keep class org.conscrypt.** { *; }
-keep class org.bouncycastle.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn dalvik.system.BlockGuard**
-dontwarn dalvik.system.CloseGuard
-dontwarn com.android.org.conscrypt.**
-dontwarn org.apache.harmony.**

# EventBus events & subscribers
-keepattributes *Annotation*
-keep class com.callpilot.phone.models.Events** { *; }
-keepclassmembers class * {
    @org.greenrobot.eventbus.Subscribe <methods>;
}

# ez-vcard instantiates parameter and property classes via reflection
-keep,includedescriptorclasses class ezvcard.property.** { *; }
-keep enum ezvcard.VCardVersion { *; }
-dontwarn ezvcard.io.json.**
-dontwarn freemarker.**
-keep class ezvcard.parameter.** {
    <init>(...);
}
